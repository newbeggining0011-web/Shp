package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.security.SessionManager
import com.example.core.util.InputValidator
import com.example.core.util.MoneyUtils
import com.example.data.local.ShopDatabase
import com.example.data.local.dao.CustomerBalanceRow
import com.example.data.local.entity.CustomerEntity
import com.example.data.local.entity.CustomerTransactionEntity
import com.example.data.local.entity.PaymentEntity
import com.example.domain.AccountingEngine
import com.example.domain.model.CustomerTxType
import com.example.domain.model.OverpaymentPolicy
import com.example.domain.model.PaymentMethod
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class CustomerAndLedgerRepository(
    private val db: ShopDatabase,
    private val sessionManager: SessionManager,
    private val auditHelper: AuditAndOutboxHelper
) {
    val customersFlow: Flow<List<CustomerBalanceRow>> = db.customerDao().observeCustomersWithBalance()

    fun observeCustomer(customerId: String): Flow<CustomerBalanceRow?> =
        db.customerDao().observeCustomerWithBalance(customerId)

    fun observeCustomerLedger(customerId: String): Flow<List<CustomerTransactionEntity>> =
        db.customerTransactionDao().observeCustomerLedger(customerId)

    suspend fun findDuplicatePhoneMatches(phone: String): List<CustomerEntity> {
        val targetDigits = InputValidator.normalizePhoneDigits(phone)
        if (targetDigits.isEmpty()) return emptyList()
        return db.customerDao().getAllCustomersOnce().filter {
            InputValidator.normalizePhoneDigits(it.phone) == targetDigits
        }
    }

    suspend fun addCustomer(
        name: String,
        phone: String,
        email: String?,
        address: String?,
        notes: String?,
        openingBalancePaise: Long
    ): String {
        val session = sessionManager.requireUnlocked()
        if (session.role.name == "EMPLOYEE") {
            require(session.permissions.canAddCustomers) { "Permission denied: cannot add customers" }
        }
        val validName = InputValidator.requireNonBlank(name, "Customer name")
        val validPhone = InputValidator.validatePhone(phone, required = true)
        val validEmail = InputValidator.validateOptionalEmail(email)
        val now = System.currentTimeMillis()
        val customerId = UUID.randomUUID().toString()

        db.withTransaction {
            db.customerDao().insert(
                CustomerEntity(
                    id = customerId,
                    name = validName,
                    phone = validPhone,
                    email = validEmail,
                    address = address?.trim()?.takeIf { it.isNotEmpty() },
                    notes = notes?.trim()?.takeIf { it.isNotEmpty() },
                    openingBalancePaise = openingBalancePaise,
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "CUSTOMER_CREATED",
                entityType = "CUSTOMER",
                entityId = customerId,
                eventData = "Created customer $validName ($validPhone), opening=${MoneyUtils.formatInr(openingBalancePaise)}",
                nowUtc = now
            )
        }
        return customerId
    }

    suspend fun updateCustomer(
        customerId: String,
        name: String,
        phone: String,
        email: String?,
        address: String?,
        notes: String?
    ) {
        val session = sessionManager.requireOwner()
        val validName = InputValidator.requireNonBlank(name, "Customer name")
        val validPhone = InputValidator.validatePhone(phone, required = true)
        val validEmail = InputValidator.validateOptionalEmail(email)
        val now = System.currentTimeMillis()

        db.withTransaction {
            val existing = db.customerDao().getById(customerId)
                ?: throw IllegalArgumentException("Customer not found")
            db.customerDao().update(
                existing.copy(
                    name = validName,
                    phone = validPhone,
                    email = validEmail,
                    address = address?.trim()?.takeIf { it.isNotEmpty() },
                    notes = notes?.trim()?.takeIf { it.isNotEmpty() },
                    updatedAt = now
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "CUSTOMER_UPDATED",
                entityType = "CUSTOMER",
                entityId = customerId,
                eventData = "Updated customer profile: $validName ($validPhone)",
                nowUtc = now
            )
            auditHelper.enqueueCustomerSyncIfShared(customerId, customerId, "CUSTOMER_PROFILE_UPDATED", now)
        }
    }

    suspend fun setCustomerActiveStatus(customerId: String, active: Boolean) {
        val session = sessionManager.requireOwner()
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = db.customerDao().getById(customerId)
                ?: throw IllegalArgumentException("Customer not found")
            val newStatus = if (active) "ACTIVE" else "INACTIVE"
            db.customerDao().update(existing.copy(status = newStatus, updatedAt = now))
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = if (active) "CUSTOMER_ACTIVATED" else "CUSTOMER_DEACTIVATED",
                entityType = "CUSTOMER",
                entityId = customerId,
                eventData = "Customer ${existing.name} set to $newStatus (history preserved)",
                nowUtc = now
            )
        }
    }

    /**
     * Explicit owner-approved customer merge: moves opening balance & transactions to target account
     * while marking source MERGED and creating a full audit trail.
     */
    suspend fun mergeCustomers(sourceCustomerId: String, targetCustomerId: String) {
        val session = sessionManager.requireOwner()
        require(sourceCustomerId != targetCustomerId) { "Cannot merge customer into self" }
        val now = System.currentTimeMillis()

        db.withTransaction {
            val source = db.customerDao().getById(sourceCustomerId)
                ?: throw IllegalArgumentException("Source customer not found")
            val target = db.customerDao().getById(targetCustomerId)
                ?: throw IllegalArgumentException("Target customer not found")

            val sourceTxs = db.customerTransactionDao().getCustomerLedgerOnce(sourceCustomerId)
            for (tx in sourceTxs) {
                db.customerTransactionDao().update(tx.copy(customerId = targetCustomerId))
            }
            if (source.openingBalancePaise != 0L) {
                db.customerTransactionDao().insert(
                    CustomerTransactionEntity(
                        id = UUID.randomUUID().toString(),
                        customerId = targetCustomerId,
                        transactionType = CustomerTxType.DEBIT_ADJUSTMENT.name,
                        debitPaise = if (source.openingBalancePaise > 0) source.openingBalancePaise else 0L,
                        creditPaise = if (source.openingBalancePaise < 0) -source.openingBalancePaise else 0L,
                        description = "Merged opening balance from ${source.name}",
                        referenceType = "CUSTOMER_MERGE",
                        referenceId = sourceCustomerId,
                        transactionDate = now,
                        createdAt = now,
                        createdBy = session.userId
                    )
                )
            }
            db.customerDao().update(
                source.copy(
                    status = "MERGED",
                    mergedIntoCustomerId = targetCustomerId,
                    updatedAt = now
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "CUSTOMER_MERGED",
                entityType = "CUSTOMER",
                entityId = targetCustomerId,
                eventData = "Merged ${source.name} ($sourceCustomerId) into ${target.name} ($targetCustomerId), moved ${sourceTxs.size} ledger entries",
                nowUtc = now
            )
            auditHelper.enqueueCustomerSyncIfShared(targetCustomerId, targetCustomerId, "CUSTOMER_MERGED", now)
        }
    }

    suspend fun addManualUdhaar(
        customerId: String,
        amountPaise: Long,
        description: String,
        transactionDateUtc: Long = System.currentTimeMillis(),
        notes: String = ""
    ): String {
        val session = sessionManager.requireUnlocked()
        InputValidator.validatePositivePaise(amountPaise, "Udhaar amount")
        val validDesc = InputValidator.requireNonBlank(description, "Description")
        val now = System.currentTimeMillis()
        val txId = UUID.randomUUID().toString()
        val fullDesc = if (notes.isNotBlank()) "$validDesc (${notes.trim()})" else validDesc

        db.withTransaction {
            val customer = db.customerDao().getById(customerId)
                ?: throw IllegalArgumentException("Customer not found")
            require(customer.status == "ACTIVE") { "Cannot post to inactive customer" }

            db.customerTransactionDao().insert(
                CustomerTransactionEntity(
                    id = txId,
                    customerId = customerId,
                    transactionType = CustomerTxType.MANUAL_UDHAAR.name,
                    debitPaise = amountPaise,
                    creditPaise = 0L,
                    description = fullDesc,
                    paymentMethod = PaymentMethod.CREDIT.name,
                    referenceType = "MANUAL_UDHAAR",
                    referenceId = txId,
                    transactionDate = transactionDateUtc,
                    createdAt = now,
                    createdBy = session.userId
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "UDHAAR_ADDED",
                entityType = "CUSTOMER_TRANSACTION",
                entityId = txId,
                eventData = "Added Udhaar ${MoneyUtils.formatInr(amountPaise)} for ${customer.name}: $validDesc" +
                    if (transactionDateUtc < now - 86_400_000L) " [BACKDATED]" else "",
                nowUtc = now
            )
            auditHelper.enqueueCustomerSyncIfShared(customerId, txId, "UDHAAR_ADDED", now)
        }
        return txId
    }

    suspend fun receivePayment(
        customerId: String,
        amountPaise: Long,
        paymentMethod: PaymentMethod,
        paymentDateUtc: Long = System.currentTimeMillis(),
        referenceNumber: String = "",
        notes: String = "",
        overpaymentPolicy: OverpaymentPolicy = OverpaymentPolicy.CREDIT_ADVANCE
    ): String {
        val session = sessionManager.requireUnlocked()
        if (session.role.name == "EMPLOYEE") {
            require(session.permissions.canRecordPayments) { "Permission denied: cannot record payments" }
        }
        InputValidator.validatePositivePaise(amountPaise, "Payment amount")
        require(paymentMethod != PaymentMethod.CREDIT) { "Choose Cash, UPI, Bank Transfer, or Other for payments" }

        val now = System.currentTimeMillis()
        val paymentId = UUID.randomUUID().toString()
        val txId = UUID.randomUUID().toString()

        db.withTransaction {
            val customer = db.customerDao().getById(customerId)
                ?: throw IllegalArgumentException("Customer not found")
            val existingLedger = db.customerTransactionDao().getCustomerLedgerOnce(customerId)
            val currentBalance = AccountingEngine.computeCustomerBalance(customer.openingBalancePaise, existingLedger)
            val remaining = AccountingEngine.evaluatePayment(currentBalance, amountPaise, overpaymentPolicy)

            val txType = when {
                currentBalance > 0L && remaining == 0L -> CustomerTxType.FULL_PAYMENT
                currentBalance > 0L && remaining > 0L -> CustomerTxType.PARTIAL_PAYMENT
                else -> CustomerTxType.PAYMENT_RECEIVED
            }

            db.paymentDao().insert(
                PaymentEntity(
                    id = paymentId,
                    customerId = customerId,
                    amountPaise = amountPaise,
                    paymentMethod = paymentMethod.name,
                    referenceNumber = referenceNumber.trim(),
                    paymentDate = paymentDateUtc,
                    notes = notes.trim(),
                    status = "COMPLETED",
                    createdAt = now
                )
            )
            val desc = buildString {
                append("Payment received (${paymentMethod.label})")
                if (referenceNumber.isNotBlank()) append(" Ref: ${referenceNumber.trim()}")
                if (notes.isNotBlank()) append(" - ${notes.trim()}")
                if (remaining < 0L) append(" [Advance credit: ${MoneyUtils.formatInr(-remaining)}]")
            }
            db.customerTransactionDao().insert(
                CustomerTransactionEntity(
                    id = txId,
                    customerId = customerId,
                    transactionType = txType.name,
                    debitPaise = 0L,
                    creditPaise = amountPaise,
                    description = desc,
                    paymentMethod = paymentMethod.name,
                    referenceType = "PAYMENT",
                    referenceId = paymentId,
                    referenceNumber = referenceNumber.trim().takeIf { it.isNotEmpty() },
                    transactionDate = paymentDateUtc,
                    createdAt = now,
                    createdBy = session.userId
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "PAYMENT_RECEIVED",
                entityType = "PAYMENT",
                entityId = paymentId,
                eventData = "Received ${MoneyUtils.formatInr(amountPaise)} via ${paymentMethod.label} from ${customer.name}. New balance: ${MoneyUtils.formatInr(remaining)}",
                nowUtc = now
            )
            auditHelper.enqueueCustomerSyncIfShared(customerId, txId, "PAYMENT_RECEIVED", now)
        }
        return paymentId
    }

    /**
     * Reverses an existing customer ledger entry by inserting a compensating entry while preserving
     * the original transaction. Optionally posts a replacement corrected entry in the same atomic tx.
     */
    suspend fun reverseAndOptionallyCorrectTransaction(
        originalTxId: String,
        reason: String,
        replacementDebitPaise: Long? = null,
        replacementCreditPaise: Long? = null,
        replacementDescription: String? = null
    ) {
        val session = sessionManager.requireOwner()
        val validReason = InputValidator.requireNonBlank(reason, "Correction/reversal reason")
        val now = System.currentTimeMillis()

        db.withTransaction {
            val original = db.customerTransactionDao().getById(originalTxId)
                ?: throw IllegalArgumentException("Transaction not found")
            require(original.status != "REVERSED") { "Transaction has already been reversed" }

            // Mark original status REVERSED (preserving amounts & history) and add compensating row
            db.customerTransactionDao().update(original.copy(status = "REVERSED"))

            val reversalId = UUID.randomUUID().toString()
            db.customerTransactionDao().insert(
                CustomerTransactionEntity(
                    id = reversalId,
                    customerId = original.customerId,
                    transactionType = CustomerTxType.PAYMENT_REVERSAL.name,
                    debitPaise = original.creditPaise,
                    creditPaise = original.debitPaise,
                    description = "Reversal of [${original.description}]: $validReason",
                    paymentMethod = original.paymentMethod,
                    referenceType = "REVERSAL",
                    referenceId = original.id,
                    reversalOfTransactionId = original.id,
                    transactionDate = now,
                    createdAt = now,
                    createdBy = session.userId,
                    status = "POSTED"
                )
            )

            if (replacementDebitPaise != null || replacementCreditPaise != null) {
                val newDebit = replacementDebitPaise ?: 0L
                val newCredit = replacementCreditPaise ?: 0L
                require(newDebit >= 0L && newCredit >= 0L && (newDebit > 0L || newCredit > 0L)) {
                    "Corrected amount must be positive"
                }
                val corrId = UUID.randomUUID().toString()
                val corrDesc = replacementDescription?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "Corrected entry: ${original.description}"
                db.customerTransactionDao().insert(
                    CustomerTransactionEntity(
                        id = corrId,
                        customerId = original.customerId,
                        transactionType = CustomerTxType.TRANSACTION_CORRECTION.name,
                        debitPaise = newDebit,
                        creditPaise = newCredit,
                        description = "$corrDesc (Reason: $validReason)",
                        paymentMethod = original.paymentMethod,
                        referenceType = "CORRECTION",
                        referenceId = original.id,
                        reversalOfTransactionId = original.id,
                        transactionDate = original.transactionDate,
                        createdAt = now,
                        createdBy = session.userId,
                        status = "POSTED"
                    )
                )
            }

            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "TRANSACTION_REVERSED",
                entityType = "CUSTOMER_TRANSACTION",
                entityId = original.id,
                eventData = "Reversed tx ${original.id} (debit=${original.debitPaise}, credit=${original.creditPaise}). Reason: $validReason",
                nowUtc = now
            )
            auditHelper.enqueueCustomerSyncIfShared(original.customerId, reversalId, "TRANSACTION_REVERSED", now)
        }
    }
}
