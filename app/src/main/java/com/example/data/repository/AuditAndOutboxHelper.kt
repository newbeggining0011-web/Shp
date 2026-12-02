package com.example.data.repository

import com.example.core.security.CryptoManager
import com.example.data.local.ShopDatabase
import com.example.data.local.entity.AuditLogEntity
import com.example.data.local.entity.SyncOutboxEntity
import com.example.domain.AccountingEngine
import java.util.UUID

/**
 * Must be called inside an active Room database transaction.
 */
class AuditAndOutboxHelper(
    private val db: ShopDatabase,
    private val cryptoManager: CryptoManager
) {
    suspend fun recordAudit(
        userId: String,
        eventType: String,
        entityType: String,
        entityId: String,
        eventData: String,
        nowUtc: Long = System.currentTimeMillis()
    ) {
        val latest = db.auditDao().getLatestLogOnce()
        val seq = (latest?.sequenceNumber ?: 0L) + 1L
        val prevHash = latest?.currentHash ?: "GENESIS"
        val canonical = AccountingEngine.canonicalizeAuditRecord(
            sequenceNumber = seq,
            userId = userId,
            eventType = eventType,
            entityType = entityType,
            entityId = entityId,
            eventData = eventData,
            createdAt = nowUtc
        )
        val currentHash = cryptoManager.computeAuditHash(prevHash, canonical)
        db.auditDao().insert(
            AuditLogEntity(
                id = UUID.randomUUID().toString(),
                sequenceNumber = seq,
                userId = userId,
                eventType = eventType,
                entityType = entityType,
                entityId = entityId,
                eventData = eventData,
                previousHash = prevHash,
                currentHash = currentHash,
                createdAt = nowUtc
            )
        )
    }

    suspend fun enqueueCustomerSyncIfShared(
        customerId: String,
        entityId: String,
        eventType: String,
        nowUtc: Long = System.currentTimeMillis()
    ) {
        val share = db.syncDao().getShareByCustomerId(customerId) ?: return
        if (share.sharingStatus != "ENABLED") return
        db.syncDao().insertOutboxItem(
            SyncOutboxEntity(
                id = UUID.randomUUID().toString(),
                eventUuid = UUID.randomUUID().toString(),
                customerId = customerId,
                entityId = entityId,
                eventType = eventType,
                payloadVersion = 1,
                syncStatus = "PENDING",
                retryCount = 0,
                nextRetryAt = 0L,
                lastError = null,
                createdAt = nowUtc,
                updatedAt = nowUtc
            )
        )
    }
}
