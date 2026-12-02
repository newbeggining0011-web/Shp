package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.security.SessionManager
import com.example.core.util.InputValidator
import com.example.core.util.MoneyUtils
import com.example.data.local.ShopDatabase
import com.example.data.local.dao.PurchaseWithSupplierRow
import com.example.data.local.dao.SupplierBalanceRow
import com.example.data.local.entity.ExpenseEntity
import com.example.data.local.entity.PurchaseEntity
import com.example.data.local.entity.PurchaseItemEntity
import com.example.data.local.entity.StockMovementEntity
import com.example.data.local.entity.SupplierEntity
import com.example.data.local.entity.SupplierTransactionEntity
import com.example.domain.AccountingEngine
import com.example.domain.model.ExpenseCategory
import com.example.domain.model.PaymentMethod
import com.example.domain.model.StockMovementType
import kotlinx.coroutines.flow.Flow
import java.util.UUID

data class PurchaseLineInput(
    val productId: String,
    val productName: String,
    val quantityMillis: Long,
    val purchasePricePaise: Long,
    val discountPaise: Long = 0L,
    val taxPaise: Long = 0L
)

class BusinessOperationsRepository(
    private val db: ShopDatabase,
    private val sessionManager: SessionManager,
    private val auditHelper: AuditAndOutboxHelper
) {
    val suppliersFlow: Flow<List<SupplierBalanceRow>> = db.supplierDao().observeSuppliersWithBalance()
    val purchasesFlow: Flow<List<PurchaseWithSupplierRow>> = db.purchaseDao().observePurchases()
    val expensesFlow: Flow<List<ExpenseEntity>> = db.expenseDao().observeExpenses()

    fun observeSupplierLedger(supplierId: String): Flow<List<SupplierTransactionEntity>> =
        db.supplierDao().observeSupplierLedger(supplierId)

    suspend fun addSupplier(
        name: String,
        phone: String,
        email: String,
        address: String,
        openingPayablePaise: Long,
        notes: String
    ): String {
        val session = sessionManager.requireOwner()
        val validName = InputValidator.requireNonBlank(name, "Supplier name")
        val validPhone = InputValidator.validatePhone(phone, required = false)
        val validEmail = InputValidator.validateOptionalEmail(email).orEmpty()
        InputValidator.validateNonNegativePaise(openingPayablePaise, "Opening payable")
        val now = System.currentTimeMillis()
        val supplierId = UUID.randomUUID().toString()

        db.withTransaction {
            db.supplierDao().insert(
                SupplierEntity(
                    id = supplierId,
                    name = validName,
                    phone = validPhone,
                    email = validEmail,
                    address = address.trim(),
                    openingPayablePaise = openingPayablePaise,
                    notes = notes.trim(),
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "SUPPLIER_CREATED",
                entityType = "SUPPLIER",
                entityId = supplierId,
                eventData = "Added supplier $validName",
                nowUtc = now
            )
        }
        return supplierId
    }

    suspend fun recordPurchase(
        supplierId: String,
        invoiceNumber: String,
        lines: List<PurchaseLineInput>,
        amountPaidPaise: Long,
        paymentMethod: PaymentMethod,
        notes: String = "",
        purchaseDateUtc: Long = System.currentTimeMillis()
    ): String {
        val session = sessionManager.requireOwner()
        require(lines.isNotEmpty()) { "Purchase must include at least one item" }
        val validInvoice = InputValidator.requireNonBlank(invoiceNumber, "Supplier invoice number")
        InputValidator.validateNonNegativePaise(amountPaidPaise, "Amount paid")

        var subtotal = 0L
        var discountTotal = 0L
        var taxTotal = 0L
        for (line in lines) {
            require(line.quantityMillis > 0L) { "Quantity must be positive" }
            InputValidator.validateNonNegativePaise(line.purchasePricePaise, "Purchase price")
            val gross = MoneyUtils.calculateLineAmount(line.quantityMillis, line.purchasePricePaise)
            subtotal += gross
            discountTotal += line.discountPaise
            taxTotal += line.taxPaise
        }
        val total = subtotal - discountTotal + taxTotal
        require(amountPaidPaise <= total) { "Amount paid cannot exceed purchase total" }

        val now = System.currentTimeMillis()
        val purchaseId = UUID.randomUUID().toString()

        db.withTransaction {
            val supplier = db.supplierDao().getById(supplierId)
                ?: throw IllegalArgumentException("Supplier not found")

            db.purchaseDao().insertPurchase(
                PurchaseEntity(
                    id = purchaseId,
                    supplierId = supplierId,
                    invoiceNumber = validInvoice,
                    subtotalPaise = subtotal,
                    discountPaise = discountTotal,
                    taxPaise = taxTotal,
                    totalPaise = total,
                    amountPaidPaise = amountPaidPaise,
                    paymentMethod = paymentMethod.name,
                    notes = notes.trim(),
                    purchaseDate = purchaseDateUtc,
                    status = "COMPLETED",
                    createdAt = now
                )
            )

            val purchaseItems = mutableListOf<PurchaseItemEntity>()
            for (line in lines) {
                val product = db.productDao().getById(line.productId)
                    ?: throw IllegalArgumentException("Product ${line.productName} not found")
                val existingStock = db.productDao().getCurrentStockMillis(product.id)
                val newWeightedCost = AccountingEngine.computeWeightedAverageCostPaise(
                    existingStockMillis = existingStock,
                    existingUnitCostPaise = product.purchasePricePaise,
                    incomingQtyMillis = line.quantityMillis,
                    incomingUnitCostPaise = line.purchasePricePaise
                )
                db.productDao().update(product.copy(purchasePricePaise = newWeightedCost, updatedAt = now))

                val lineGross = MoneyUtils.calculateLineAmount(line.quantityMillis, line.purchasePricePaise)
                purchaseItems.add(
                    PurchaseItemEntity(
                        id = UUID.randomUUID().toString(),
                        purchaseId = purchaseId,
                        productId = product.id,
                        productNameSnapshot = product.name,
                        quantityMillis = line.quantityMillis,
                        purchasePricePaise = line.purchasePricePaise,
                        discountPaise = line.discountPaise,
                        taxPaise = line.taxPaise,
                        lineTotalPaise = lineGross - line.discountPaise + line.taxPaise
                    )
                )

                db.stockMovementDao().insert(
                    StockMovementEntity(
                        id = UUID.randomUUID().toString(),
                        productId = product.id,
                        movementType = StockMovementType.PURCHASE_RECEIVED.name,
                        quantityMillis = line.quantityMillis,
                        unitCostPaise = line.purchasePricePaise,
                        referenceType = "PURCHASE",
                        referenceId = purchaseId,
                        reason = "Purchase $validInvoice from ${supplier.name}",
                        createdAt = now,
                        createdBy = session.userId
                    )
                )
            }
            db.purchaseDao().insertItems(purchaseItems)

            // Credit increases supplier payable
            db.supplierDao().insertTransaction(
                SupplierTransactionEntity(
                    id = UUID.randomUUID().toString(),
                    supplierId = supplierId,
                    transactionType = "PURCHASE",
                    debitPaise = 0L,
                    creditPaise = total,
                    referenceId = purchaseId,
                    description = "Purchase Invoice $validInvoice",
                    transactionDate = purchaseDateUtc,
                    createdAt = now
                )
            )
            // If paid immediately, record debit reducing supplier payable
            if (amountPaidPaise > 0L) {
                db.supplierDao().insertTransaction(
                    SupplierTransactionEntity(
                        id = UUID.randomUUID().toString(),
                        supplierId = supplierId,
                        transactionType = "PAYMENT_MADE",
                        debitPaise = amountPaidPaise,
                        creditPaise = 0L,
                        referenceId = purchaseId,
                        description = "Paid for Invoice $validInvoice (${paymentMethod.label})",
                        transactionDate = purchaseDateUtc,
                        createdAt = now
                    )
                )
            }

            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "PURCHASE_RECORDED",
                entityType = "PURCHASE",
                entityId = purchaseId,
                eventData = "Purchase $validInvoice from ${supplier.name}: total=${MoneyUtils.formatInr(total)}, paid=${MoneyUtils.formatInr(amountPaidPaise)}",
                nowUtc = now
            )
        }
        return purchaseId
    }

    suspend fun returnPurchase(purchaseId: String, reason: String) {
        val session = sessionManager.requireOwner()
        val validReason = InputValidator.requireNonBlank(reason, "Return reason")
        val now = System.currentTimeMillis()

        db.withTransaction {
            val purchase = db.purchaseDao().getById(purchaseId)
                ?: throw IllegalArgumentException("Purchase not found")
            require(purchase.status == "COMPLETED") { "Purchase already ${purchase.status.lowercase()}" }
            val items = db.purchaseDao().getPurchaseItems(purchaseId)

            db.purchaseDao().updatePurchase(purchase.copy(status = "RETURNED"))
            for (item in items) {
                db.stockMovementDao().insert(
                    StockMovementEntity(
                        id = UUID.randomUUID().toString(),
                        productId = item.productId,
                        movementType = StockMovementType.SUPPLIER_RETURN.name,
                        quantityMillis = -item.quantityMillis,
                        unitCostPaise = item.purchasePricePaise,
                        referenceType = "PURCHASE_RETURN",
                        referenceId = purchaseId,
                        reason = "Return ${purchase.invoiceNumber}: $validReason",
                        createdAt = now,
                        createdBy = session.userId
                    )
                )
            }
            db.supplierDao().insertTransaction(
                SupplierTransactionEntity(
                    id = UUID.randomUUID().toString(),
                    supplierId = purchase.supplierId,
                    transactionType = "PURCHASE_RETURN",
                    debitPaise = purchase.totalPaise,
                    creditPaise = 0L,
                    referenceId = purchaseId,
                    description = "Return of Invoice ${purchase.invoiceNumber}: $validReason",
                    transactionDate = now,
                    createdAt = now
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "PURCHASE_RETURNED",
                entityType = "PURCHASE",
                entityId = purchaseId,
                eventData = "Returned purchase ${purchase.invoiceNumber} (${MoneyUtils.formatInr(purchase.totalPaise)}): $validReason",
                nowUtc = now
            )
        }
    }

    suspend fun paySupplier(
        supplierId: String,
        amountPaise: Long,
        paymentMethod: PaymentMethod,
        notes: String = "",
        dateUtc: Long = System.currentTimeMillis()
    ) {
        val session = sessionManager.requireOwner()
        InputValidator.validatePositivePaise(amountPaise, "Payment amount")
        val now = System.currentTimeMillis()

        db.withTransaction {
            val supplier = db.supplierDao().getById(supplierId)
                ?: throw IllegalArgumentException("Supplier not found")
            db.supplierDao().insertTransaction(
                SupplierTransactionEntity(
                    id = UUID.randomUUID().toString(),
                    supplierId = supplierId,
                    transactionType = "PAYMENT_MADE",
                    debitPaise = amountPaise,
                    creditPaise = 0L,
                    referenceId = null,
                    description = "Payment (${paymentMethod.label})" + if (notes.isNotBlank()) " - ${notes.trim()}" else "",
                    transactionDate = dateUtc,
                    createdAt = now
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "SUPPLIER_PAYMENT",
                entityType = "SUPPLIER",
                entityId = supplierId,
                eventData = "Paid ${MoneyUtils.formatInr(amountPaise)} to ${supplier.name} via ${paymentMethod.label}",
                nowUtc = now
            )
        }
    }

    suspend fun addExpense(
        category: ExpenseCategory,
        amountPaise: Long,
        paymentMethod: PaymentMethod,
        description: String,
        expenseDateUtc: Long = System.currentTimeMillis()
    ): String {
        val session = sessionManager.requireOwner()
        InputValidator.validatePositivePaise(amountPaise, "Expense amount")
        val validDesc = InputValidator.requireNonBlank(description, "Expense description")
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()

        db.withTransaction {
            db.expenseDao().insert(
                ExpenseEntity(
                    id = id,
                    category = category.name,
                    amountPaise = amountPaise,
                    description = validDesc,
                    paymentMethod = paymentMethod.name,
                    expenseDate = expenseDateUtc,
                    createdAt = now,
                    status = "POSTED"
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "EXPENSE_ADDED",
                entityType = "EXPENSE",
                entityId = id,
                eventData = "${category.label}: ${MoneyUtils.formatInr(amountPaise)} - $validDesc",
                nowUtc = now
            )
        }
        return id
    }

    suspend fun reverseExpense(expenseId: String, reason: String) {
        val session = sessionManager.requireOwner()
        val validReason = InputValidator.requireNonBlank(reason, "Reversal reason")
        val now = System.currentTimeMillis()

        db.withTransaction {
            val existing = db.expenseDao().getById(expenseId)
                ?: throw IllegalArgumentException("Expense not found")
            require(existing.status == "POSTED") { "Expense is already reversed" }
            db.expenseDao().update(existing.copy(status = "REVERSED"))
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "EXPENSE_REVERSED",
                entityType = "EXPENSE",
                entityId = expenseId,
                eventData = "Reversed expense ${MoneyUtils.formatInr(existing.amountPaise)} (${existing.description}): $validReason",
                nowUtc = now
            )
        }
    }
}
