package com.example.data.integration

import androidx.room.withTransaction
import com.example.core.security.CryptoManager
import com.example.core.security.SessionManager
import com.example.core.util.DateTimeUtils
import com.example.core.util.InputValidator
import com.example.core.util.MoneyUtils
import com.example.data.local.ShopDatabase
import com.example.data.local.dao.CustomerShareWithCustomerRow
import com.example.data.local.entity.CustomerShareEntity
import com.example.data.local.entity.SyncHistoryEntity
import com.example.data.local.entity.SyncOutboxEntity
import com.example.data.repository.AuditAndOutboxHelper
import com.example.domain.AccountingEngine
import kotlinx.coroutines.flow.Flow
import java.util.UUID
import kotlin.random.Random

/**
 * Manages customer-specific private Google Sheets publishing, Drive reader-only sharing,
 * idempotent reconciliation, and outbox processing.
 * Local SQLite remains authoritative at all times.
 */
class CustomerSheetSyncService(
    private val db: ShopDatabase,
    private val sheetsApi: GoogleSheetsApi,
    private val driveApi: GoogleDriveApi,
    private val authManager: GoogleAuthManager,
    private val cryptoManager: CryptoManager,
    private val sessionManager: SessionManager,
    private val auditHelper: AuditAndOutboxHelper,
    private val networkObserver: NetworkConnectivityObserver
) {
    val customerSharesFlow: Flow<List<CustomerShareWithCustomerRow>> = db.syncDao().observeCustomerShares()
    val outboxFlow: Flow<List<SyncOutboxEntity>> = db.syncDao().observeOutbox()
    val syncHistoryFlow: Flow<List<SyncHistoryEntity>> = db.syncDao().observeSyncHistory()
    val pendingCountFlow: Flow<Int> = db.syncDao().observePendingCount()
    val errorCountFlow: Flow<Int> = db.syncDao().observeErrorCount()

    suspend fun enableSharingForCustomer(customerId: String, customerGoogleEmail: String): CustomerShareEntity {
        val session = sessionManager.requireOwner()
        val validEmail = InputValidator.validateOptionalEmail(customerGoogleEmail)
            ?: throw IllegalArgumentException("A valid Google account email is required for private read-only sharing")
        require(networkObserver.isCurrentlyOnline()) {
            "Internet connection required to create Google Sheet and assign Viewer access. Use offline PDF/Excel export meanwhile."
        }
        val token = authManager.getValidAccessTokenOrNull()
            ?: throw IllegalStateException("Please connect your Google account first")
        val bearer = "Bearer $token"

        val customer = db.customerDao().getById(customerId)
            ?: throw IllegalArgumentException("Customer not found")

        val existing = db.syncDao().getShareByCustomerId(customerId)
        val now = System.currentTimeMillis()

        val (sheetId, sheetUrl) = if (existing != null && existing.spreadsheetId.isNotBlank()) {
            existing.spreadsheetId to existing.spreadsheetUrl
        } else {
            val createReq = CreateSpreadsheetRequest(
                properties = SpreadsheetProperties(title = "${customer.name} - Customer Ledger"),
                sheets = listOf(SheetDefinition(SheetProperties(title = "Ledger")))
            )
            val createResp = sheetsApi.createSpreadsheet(bearer, createReq)
            if (!createResp.isSuccessful || createResp.body() == null) {
                throw IllegalStateException("Google Sheets creation failed (HTTP ${createResp.code()})")
            }
            val created = createResp.body()!!
            created.spreadsheetId to created.spreadsheetUrl
        }

        // Grant strictly "reader" (Viewer) permission — never "writer"/"editor", never public!
        val permResp = driveApi.createPermission(
            bearerToken = bearer,
            fileId = sheetId,
            sendNotificationEmail = true,
            body = DrivePermissionRequest(
                role = "reader",
                type = "user",
                emailAddress = validEmail
            )
        )
        if (!permResp.isSuccessful) {
            throw IllegalStateException("Failed to grant customer Viewer permission (HTTP ${permResp.code()})")
        }

        val share = CustomerShareEntity(
            id = existing?.id ?: UUID.randomUUID().toString(),
            customerId = customerId,
            googleAccountEmail = validEmail,
            spreadsheetId = sheetId,
            spreadsheetUrl = sheetUrl,
            sharingStatus = "ENABLED",
            permissionStatus = "READER_GRANTED",
            lastSyncedHash = existing?.lastSyncedHash ?: "",
            lastError = null,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
            lastSuccessfulSyncAt = existing?.lastSuccessfulSyncAt
        )

        db.withTransaction {
            db.syncDao().upsertShare(share)
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "CUSTOMER_SHARING_ENABLED",
                entityType = "CUSTOMER_SHARE",
                entityId = share.id,
                eventData = "Enabled private Viewer sheet for ${customer.name} ($validEmail)",
                nowUtc = now
            )
            auditHelper.enqueueCustomerSyncIfShared(customerId, customerId, "INITIAL_STATEMENT_SYNC", now)
        }

        // Perform initial upload immediately
        syncSingleCustomer(customerId, bearer)
        return db.syncDao().getShareByCustomerId(customerId) ?: share
    }

    suspend fun revokeCustomerAccess(customerId: String) {
        val session = sessionManager.requireOwner()
        val share = db.syncDao().getShareByCustomerId(customerId)
            ?: throw IllegalArgumentException("Sharing not configured for this customer")
        val now = System.currentTimeMillis()
        var remoteRevoked = false

        if (networkObserver.isCurrentlyOnline()) {
            val token = authManager.getValidAccessTokenOrNull()
            if (token != null) {
                val bearer = "Bearer $token"
                val listResp = driveApi.listPermissions(bearer, share.spreadsheetId)
                val targetPerm = listResp.body()?.permissions?.firstOrNull {
                    it.emailAddress.equals(share.googleAccountEmail, ignoreCase = true) &&
                        it.role != "owner"
                }
                if (targetPerm != null) {
                    val delResp = driveApi.deletePermission(bearer, share.spreadsheetId, targetPerm.id)
                    remoteRevoked = delResp.isSuccessful
                } else {
                    remoteRevoked = true
                }
            }
        }

        db.withTransaction {
            db.syncDao().upsertShare(
                share.copy(
                    sharingStatus = "REVOKED",
                    permissionStatus = if (remoteRevoked) "REVOKED" else "REVOKE_PENDING_ONLINE",
                    updatedAt = now
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "CUSTOMER_SHARING_REVOKED",
                entityType = "CUSTOMER_SHARE",
                entityId = share.id,
                eventData = "Revoked sheet access for ${share.googleAccountEmail} (remoteRevoked=$remoteRevoked)",
                nowUtc = now
            )
        }
    }

    suspend fun retryAllFailed() {
        db.syncDao().retryAllFailed(System.currentTimeMillis())
    }

    /**
     * Processes eligible outbox items sequentially by customer so every customer sheet is rebuilt
     * deterministically from the authoritative local SQLite ledger (idempotent, no duplicates).
     */
    suspend fun processPendingOutbox(): Int {
        if (!networkObserver.isCurrentlyOnline()) return 0
        val token = authManager.getValidAccessTokenOrNull() ?: return 0
        val bearer = "Bearer $token"

        val now = System.currentTimeMillis()
        val pending = db.syncDao().getEligibleOutboxItems(now)
        if (pending.isEmpty()) return 0

        val byCustomer = pending.groupBy { it.customerId }
        var syncedCount = 0

        for ((customerId, items) in byCustomer) {
            val startedAt = System.currentTimeMillis()
            items.forEach { item ->
                db.syncDao().updateOutboxItem(item.copy(syncStatus = "IN_PROGRESS", updatedAt = startedAt))
            }
            try {
                syncSingleCustomer(customerId, bearer)
                val completedAt = System.currentTimeMillis()
                items.forEach { item ->
                    db.syncDao().updateOutboxItem(
                        item.copy(syncStatus = "COMPLETED", lastError = null, updatedAt = completedAt)
                    )
                    db.syncDao().insertSyncHistory(
                        SyncHistoryEntity(
                            id = UUID.randomUUID().toString(),
                            customerId = customerId,
                            eventId = item.eventUuid,
                            operation = item.eventType,
                            status = "SUCCESS",
                            startedAt = startedAt,
                            completedAt = completedAt
                        )
                    )
                }
                syncedCount += items.size
            } catch (e: HttpSyncException) {
                val failedAt = System.currentTimeMillis()
                val isPermanent = e.httpCode in setOf(401, 403, 404)
                val status = if (isPermanent) "FAILED_PERMANENT" else "FAILED_TRANSIENT"
                items.forEach { item ->
                    val nextRetry = if (isPermanent) Long.MAX_VALUE else computeBackoffWithJitter(failedAt, item.retryCount + 1)
                    db.syncDao().updateOutboxItem(
                        item.copy(
                            syncStatus = status,
                            retryCount = item.retryCount + 1,
                            nextRetryAt = nextRetry,
                            lastError = e.message,
                            updatedAt = failedAt
                        )
                    )
                    db.syncDao().insertSyncHistory(
                        SyncHistoryEntity(
                            id = UUID.randomUUID().toString(),
                            customerId = customerId,
                            eventId = item.eventUuid,
                            operation = item.eventType,
                            status = "FAILED",
                            errorCode = "HTTP_${e.httpCode}",
                            errorMessage = e.message,
                            startedAt = startedAt,
                            completedAt = failedAt
                        )
                    )
                }
                val share = db.syncDao().getShareByCustomerId(customerId)
                if (share != null) {
                    db.syncDao().upsertShare(share.copy(lastError = e.message, updatedAt = failedAt))
                }
            } catch (e: Exception) {
                val failedAt = System.currentTimeMillis()
                val msg = e.localizedMessage ?: "Network synchronization error"
                items.forEach { item ->
                    db.syncDao().updateOutboxItem(
                        item.copy(
                            syncStatus = "FAILED_TRANSIENT",
                            retryCount = item.retryCount + 1,
                            nextRetryAt = computeBackoffWithJitter(failedAt, item.retryCount + 1),
                            lastError = msg,
                            updatedAt = failedAt
                        )
                    )
                    db.syncDao().insertSyncHistory(
                        SyncHistoryEntity(
                            id = UUID.randomUUID().toString(),
                            customerId = customerId,
                            eventId = item.eventUuid,
                            operation = item.eventType,
                            status = "FAILED",
                            errorCode = "NETWORK",
                            errorMessage = msg,
                            startedAt = startedAt,
                            completedAt = failedAt
                        )
                    )
                }
            }
        }
        return syncedCount
    }

    suspend fun syncSingleCustomer(customerId: String, bearer: String) {
        val share = db.syncDao().getShareByCustomerId(customerId) ?: return
        if (share.sharingStatus != "ENABLED") return

        val customer = db.customerDao().getById(customerId) ?: return
        val settings = db.settingsDao().getSettingsOnce()
        val tz = settings?.timezone ?: DateTimeUtils.DEFAULT_TIMEZONE
        val ledger = db.customerTransactionDao().getCustomerLedgerOnce(customerId)
        val runningRows = AccountingEngine.computeRunningBalances(customer.openingBalancePaise, ledger)
        val closingBalance = runningRows.lastOrNull()?.runningBalancePaise ?: customer.openingBalancePaise
        val now = System.currentTimeMillis()

        // Reconcile remote sheet Transaction IDs if previously synced
        if (share.lastSyncedHash.isNotBlank()) {
            val remoteCheck = sheetsApi.getValues(bearer, share.spreadsheetId, "Ledger!C8:C")
            if (remoteCheck.code() == 404) {
                throw HttpSyncException(404, "Customer spreadsheet was deleted remotely. Re-enable sharing to recreate.")
            }
            if (remoteCheck.isSuccessful) {
                val remoteIds = remoteCheck.body()?.values?.mapNotNull { it.firstOrNull()?.trim() }.orEmpty()
                val expectedIds = ledger.map { it.id }
                if (remoteIds.isNotEmpty() && remoteIds != expectedIds) {
                    // External alteration detected — log warning and deterministically repair from local SQLite
                    db.syncDao().insertSyncHistory(
                        SyncHistoryEntity(
                            id = UUID.randomUUID().toString(),
                            customerId = customerId,
                            eventId = UUID.randomUUID().toString(),
                            operation = "RECONCILIATION_REPAIR",
                            status = "INTEGRITY_WARNING",
                            errorCode = "REMOTE_DRIFT",
                            errorMessage = "Remote rows differed from local ledger; rebuilding from authoritative SQLite",
                            startedAt = now,
                            completedAt = System.currentTimeMillis()
                        )
                    )
                }
            }
        }

        val rows = mutableListOf<List<String>>()
        rows.add(listOf("Shop Name", settings?.shopName ?: "Shop Manager", "Currency", "INR (₹)"))
        rows.add(listOf("Customer", customer.name, "Phone", customer.phone))
        rows.add(listOf("Current Outstanding", MoneyUtils.formatInr(closingBalance), "Last Updated", DateTimeUtils.formatDateTime(now, tz)))
        rows.add(listOf("Opening Balance", MoneyUtils.formatInr(customer.openingBalancePaise), "Note", "Read-only customer statement"))
        rows.add(emptyList())
        rows.add(listOf("Date", "Time", "Transaction ID", "Description", "Transaction Type", "Debit", "Credit", "Balance", "Reference"))
        rows.add(listOf(DateTimeUtils.formatDate(customer.createdAt, tz), "-", "OPENING", "Opening Balance", "OPENING_BALANCE", "-", "-", MoneyUtils.formatPlainDecimal(customer.openingBalancePaise), "-"))

        for (entry in runningRows) {
            val tx = entry.transaction
            rows.add(
                listOf(
                    DateTimeUtils.formatDate(tx.transactionDate, tz),
                    DateTimeUtils.formatTime(tx.transactionDate, tz),
                    tx.id,
                    tx.description,
                    tx.transactionType,
                    if (tx.debitPaise > 0L) MoneyUtils.formatPlainDecimal(tx.debitPaise) else "0.00",
                    if (tx.creditPaise > 0L) MoneyUtils.formatPlainDecimal(tx.creditPaise) else "0.00",
                    MoneyUtils.formatPlainDecimal(entry.runningBalancePaise),
                    tx.referenceNumber ?: tx.referenceId ?: "-"
                )
            )
        }

        val clearResp = sheetsApi.clearValues(bearer, share.spreadsheetId, "Ledger!A1:I")
        if (!clearResp.isSuccessful) {
            throw HttpSyncException(clearResp.code(), "Failed to prepare sheet update (HTTP ${clearResp.code()})")
        }

        val updateResp = sheetsApi.updateValues(
            bearerToken = bearer,
            spreadsheetId = share.spreadsheetId,
            range = "Ledger!A1",
            body = ValueRangeBody(range = "Ledger!A1", values = rows)
        )
        if (!updateResp.isSuccessful || (updateResp.body()?.updatedRows ?: 0) <= 0) {
            throw HttpSyncException(updateResp.code(), "Sheet update unverified (HTTP ${updateResp.code()})")
        }

        val ledgerDigest = cryptoManager.sha256Hex(rows.joinToString("\n") { it.joinToString("|") })
        db.syncDao().upsertShare(
            share.copy(
                lastSyncedHash = ledgerDigest,
                lastError = null,
                lastSuccessfulSyncAt = System.currentTimeMillis(),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private fun computeBackoffWithJitter(nowUtc: Long, retryCount: Int): Long {
        val baseMs = (30_000L shl retryCount.coerceAtMost(6)).coerceAtMost(3_600_000L)
        val jitter = Random.nextLong(0L, 15_000L)
        return nowUtc + baseMs + jitter
    }

    class HttpSyncException(val httpCode: Int, override val message: String) : Exception(message)
}
