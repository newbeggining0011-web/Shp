package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.security.SessionManager
import com.example.core.util.InputValidator
import com.example.core.util.MoneyUtils
import com.example.data.local.ShopDatabase
import com.example.data.local.dao.ProductWithStockRow
import com.example.data.local.dao.SaleWithCustomerRow
import com.example.data.local.entity.AppSettingsEntity
import com.example.data.local.entity.CategoryEntity
import com.example.data.local.entity.CustomerTransactionEntity
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.ProductEntity
import com.example.data.local.entity.SaleEntity
import com.example.data.local.entity.SaleItemEntity
import com.example.data.local.entity.StockMovementEntity
import com.example.domain.AccountingEngine
import com.example.domain.model.CartLineInput
import com.example.domain.model.CustomerTxType
import com.example.domain.model.PaymentMethod
import com.example.domain.model.StockMovementType
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class InventoryAndSalesRepository(
    private val db: ShopDatabase,
    private val sessionManager: SessionManager,
    private val auditHelper: AuditAndOutboxHelper
) {
    val productsFlow: Flow<List<ProductWithStockRow>> = db.productDao().observeProductsWithStock()
    val categoriesFlow: Flow<List<CategoryEntity>> = db.categoryDao().observeCategories()
    val salesFlow: Flow<List<SaleWithCustomerRow>> = db.salesDao().observeAllSales()
    val allSaleItemsFlow: Flow<List<SaleItemEntity>> = db.salesDao().observeAllSaleItems()
    val recentMovementsFlow: Flow<List<StockMovementEntity>> = db.stockMovementDao().observeRecentMovements()

    fun observeProductMovements(productId: String): Flow<List<StockMovementEntity>> =
        db.stockMovementDao().observeProductMovements(productId)

    suspend fun findProductByBarcode(barcode: String): ProductEntity? =
        db.productDao().findByBarcode(barcode.trim())

    suspend fun getSaleItems(saleId: String): List<SaleItemEntity> =
        db.salesDao().getSaleItems(saleId)

    suspend fun addCategory(name: String): String {
        val validName = InputValidator.requireNonBlank(name, "Category name")
        val existing = db.categoryDao().findByName(validName)
        if (existing != null) return existing.id
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        db.categoryDao().insert(
            CategoryEntity(id = id, name = validName, createdAt = now, updatedAt = now)
        )
        return id
    }

    suspend fun addProduct(
        name: String,
        sku: String,
        barcode: String,
        categoryId: String,
        brand: String,
        unit: String,
        purchasePricePaise: Long,
        sellingPricePaise: Long,
        openingStockMillis: Long,
        minimumStockMillis: Long,
        description: String
    ): String {
        val session = sessionManager.requireOwner()
        val validName = InputValidator.requireNonBlank(name, "Product name")
        InputValidator.validateNonNegativePaise(purchasePricePaise, "Purchase price")
        InputValidator.validateNonNegativePaise(sellingPricePaise, "Selling price")
        require(openingStockMillis >= 0L) { "Opening stock cannot be negative" }
        require(minimumStockMillis >= 0L) { "Minimum stock cannot be negative" }

        val now = System.currentTimeMillis()
        val productId = UUID.randomUUID().toString()

        db.withTransaction {
            db.productDao().insert(
                ProductEntity(
                    id = productId,
                    name = validName,
                    sku = sku.trim(),
                    barcode = barcode.trim(),
                    categoryId = categoryId,
                    brand = brand.trim(),
                    unit = unit.ifBlank { "Piece" },
                    purchasePricePaise = purchasePricePaise,
                    sellingPricePaise = sellingPricePaise,
                    minimumStockMillis = minimumStockMillis,
                    description = description.trim(),
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                )
            )
            if (openingStockMillis > 0L) {
                db.stockMovementDao().insert(
                    StockMovementEntity(
                        id = UUID.randomUUID().toString(),
                        productId = productId,
                        movementType = StockMovementType.OPENING_STOCK.name,
                        quantityMillis = openingStockMillis,
                        unitCostPaise = purchasePricePaise,
                        referenceType = "PRODUCT",
                        referenceId = productId,
                        reason = "Initial opening stock",
                        createdAt = now,
                        createdBy = session.userId
                    )
                )
            }
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "PRODUCT_CREATED",
                entityType = "PRODUCT",
                entityId = productId,
                eventData = "Added product $validName (Sell=${MoneyUtils.formatInr(sellingPricePaise)}, Buy=${MoneyUtils.formatInr(purchasePricePaise)})",
                nowUtc = now
            )
        }
        return productId
    }

    suspend fun updateProduct(
        productId: String,
        name: String,
        sku: String,
        barcode: String,
        categoryId: String,
        brand: String,
        unit: String,
        purchasePricePaise: Long,
        sellingPricePaise: Long,
        minimumStockMillis: Long,
        description: String,
        status: String
    ) {
        val session = sessionManager.requireOwner()
        val validName = InputValidator.requireNonBlank(name, "Product name")
        InputValidator.validateNonNegativePaise(purchasePricePaise, "Purchase price")
        InputValidator.validateNonNegativePaise(sellingPricePaise, "Selling price")
        val now = System.currentTimeMillis()

        db.withTransaction {
            val existing = db.productDao().getById(productId)
                ?: throw IllegalArgumentException("Product not found")
            db.productDao().update(
                existing.copy(
                    name = validName,
                    sku = sku.trim(),
                    barcode = barcode.trim(),
                    categoryId = categoryId,
                    brand = brand.trim(),
                    unit = unit.ifBlank { "Piece" },
                    purchasePricePaise = purchasePricePaise,
                    sellingPricePaise = sellingPricePaise,
                    minimumStockMillis = minimumStockMillis,
                    description = description.trim(),
                    status = status,
                    updatedAt = now
                )
            )
            val priceChanged = existing.sellingPricePaise != sellingPricePaise ||
                existing.purchasePricePaise != purchasePricePaise
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = if (priceChanged) "PRODUCT_PRICE_CHANGED" else "PRODUCT_UPDATED",
                entityType = "PRODUCT",
                entityId = productId,
                eventData = "Updated $validName: sell=${MoneyUtils.formatInr(sellingPricePaise)}, buy=${MoneyUtils.formatInr(purchasePricePaise)}, status=$status",
                nowUtc = now
            )
        }
    }

    suspend fun recordStockAdjustment(
        productId: String,
        movementType: StockMovementType,
        deltaQuantityMillis: Long,
        reason: String
    ) {
        val session = sessionManager.requireOwner()
        val validReason = InputValidator.requireNonBlank(reason, "Stock adjustment reason")
        require(deltaQuantityMillis != 0L) { "Adjustment quantity cannot be zero" }
        val now = System.currentTimeMillis()

        db.withTransaction {
            val product = db.productDao().getById(productId)
                ?: throw IllegalArgumentException("Product not found")
            val signedQty = when (movementType) {
                StockMovementType.DAMAGED_GOODS,
                StockMovementType.EXPIRED_GOODS,
                StockMovementType.SUPPLIER_RETURN -> -kotlin.math.abs(deltaQuantityMillis)
                else -> deltaQuantityMillis
            }
            db.stockMovementDao().insert(
                StockMovementEntity(
                    id = UUID.randomUUID().toString(),
                    productId = productId,
                    movementType = movementType.name,
                    quantityMillis = signedQty,
                    unitCostPaise = product.purchasePricePaise,
                    referenceType = "MANUAL_STOCK",
                    referenceId = productId,
                    reason = validReason,
                    createdAt = now,
                    createdBy = session.userId
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "STOCK_ADJUSTED",
                entityType = "PRODUCT",
                entityId = productId,
                eventData = "${product.name} ${movementType.label} qty=${MoneyUtils.formatQuantity(signedQty)}. Reason: $validReason",
                nowUtc = now
            )
        }
    }

    /**
     * Atomically records a complete POS Sale:
     * sale + sale_items (with price/cost snapshots) + stock_movements + payment + customer_transactions + audit + sync outbox.
     */
    suspend fun recordSale(
        customerId: String?,
        lines: List<CartLineInput>,
        orderDiscountPaise: Long,
        taxEnabled: Boolean,
        taxRateBps: Int,
        paymentMethod: PaymentMethod,
        amountReceivedPaise: Long,
        allowNegativeStockOverride: Boolean = false,
        notes: String = "",
        saleDateUtc: Long = System.currentTimeMillis()
    ): String {
        val session = sessionManager.requireUnlocked()
        if (session.role.name == "EMPLOYEE") {
            require(session.permissions.canCreateSales) { "Permission denied: cannot create sales" }
        }
        val totals = AccountingEngine.computeSaleTotals(
            lines = lines,
            orderDiscountPaise = orderDiscountPaise,
            globalTaxRateBps = taxRateBps,
            taxEnabled = taxEnabled,
            amountReceivedPaise = amountReceivedPaise
        )
        if (totals.creditAmountPaise > 0L) {
            require(!customerId.isNullOrBlank()) {
                "Select a customer to assign ${MoneyUtils.formatInr(totals.creditAmountPaise)} credit / Udhaar"
            }
        }

        val now = System.currentTimeMillis()
        val saleId = UUID.randomUUID().toString()
        var invoiceNum = ""

        db.withTransaction {
            val settings = db.settingsDao().getSettingsOnce()
                ?: AppSettingsEntity(shopName = "Shop Manager", createdAt = now, updatedAt = now)
            invoiceNum = "${settings.invoicePrefix}-${settings.nextInvoiceNumber}"
            db.settingsDao().upsertSettings(
                settings.copy(nextInvoiceNumber = settings.nextInvoiceNumber + 1L, updatedAt = now)
            )

            // Validate customer if selected
            val customer = customerId?.takeIf { it.isNotBlank() }?.let { cid ->
                db.customerDao().getById(cid)?.also {
                    require(it.status == "ACTIVE") { "Selected customer account is inactive" }
                } ?: throw IllegalArgumentException("Customer not found")
            }

            // Validate stock for each line
            val saleItems = mutableListOf<SaleItemEntity>()
            val movements = mutableListOf<StockMovementEntity>()
            var negativeOverridden = false

            for (line in lines) {
                val product = db.productDao().getById(line.productId)
                    ?: throw IllegalArgumentException("Product ${line.productName} not found")
                val currentStock = db.productDao().getCurrentStockMillis(line.productId)
                if (currentStock < line.quantityMillis) {
                    if (!allowNegativeStockOverride) {
                        throw IllegalStateException(
                            "Insufficient stock for ${product.name}: available ${MoneyUtils.formatQuantity(currentStock)} ${product.unit}"
                        )
                    }
                    require(session.role.name == "OWNER") {
                        "Owner authorization required to override negative stock"
                    }
                    negativeOverridden = true
                }

                val gross = MoneyUtils.calculateLineAmount(line.quantityMillis, line.unitPricePaise)
                val netLine = gross - line.lineDiscountPaise
                saleItems.add(
                    SaleItemEntity(
                        id = UUID.randomUUID().toString(),
                        saleId = saleId,
                        productId = product.id,
                        productNameSnapshot = product.name,
                        unitSnapshot = product.unit,
                        quantityMillis = line.quantityMillis,
                        unitPricePaise = line.unitPricePaise,
                        purchaseCostSnapshotPaise = product.purchasePricePaise,
                        discountPaise = line.lineDiscountPaise,
                        taxPaise = 0L,
                        lineTotalPaise = netLine
                    )
                )
                movements.add(
                    StockMovementEntity(
                        id = UUID.randomUUID().toString(),
                        productId = product.id,
                        movementType = StockMovementType.SALE.name,
                        quantityMillis = -line.quantityMillis,
                        unitCostPaise = product.purchasePricePaise,
                        referenceType = "SALE",
                        referenceId = saleId,
                        reason = "Sale $invoiceNum",
                        createdAt = now,
                        createdBy = session.userId
                    )
                )
            }

            db.salesDao().insertSale(
                SaleEntity(
                    id = saleId,
                    invoiceNumber = invoiceNum,
                    customerId = customer?.id,
                    subtotalPaise = totals.subtotalPaise,
                    discountPaise = totals.discountPaise,
                    taxPaise = totals.taxPaise,
                    totalPaise = totals.totalPayablePaise,
                    amountReceivedPaise = totals.amountReceivedPaise,
                    creditAmountPaise = totals.creditAmountPaise,
                    paymentMethod = paymentMethod.name,
                    notes = notes.trim(),
                    status = "COMPLETED",
                    saleDate = saleDateUtc,
                    createdAt = now
                )
            )
            db.salesDao().insertSaleItems(saleItems)
            db.stockMovementDao().insertAll(movements)

            if (customer != null && totals.creditAmountPaise > 0L) {
                val txId = UUID.randomUUID().toString()
                val itemNamesSummary = saleItems.joinToString(", ") {
                    "${it.productNameSnapshot} x${MoneyUtils.formatQuantity(it.quantityMillis)}"
                }
                db.customerTransactionDao().insert(
                    CustomerTransactionEntity(
                        id = txId,
                        customerId = customer.id,
                        transactionType = CustomerTxType.CREDIT_SALE.name,
                        debitPaise = totals.creditAmountPaise,
                        creditPaise = 0L,
                        description = "Invoice $invoiceNum ($itemNamesSummary)",
                        paymentMethod = if (totals.amountReceivedPaise > 0L) "${paymentMethod.label}+Credit" else PaymentMethod.CREDIT.label,
                        referenceType = "SALE",
                        referenceId = saleId,
                        referenceNumber = invoiceNum,
                        transactionDate = saleDateUtc,
                        createdAt = now,
                        createdBy = session.userId
                    )
                )
                auditHelper.enqueueCustomerSyncIfShared(customer.id, txId, "SALE_CREDIT", now)
            }

            if (customer != null && totals.amountReceivedPaise > 0L) {
                db.paymentDao().insert(
                    PaymentEntity(
                        id = UUID.randomUUID().toString(),
                        customerId = customer.id,
                        amountPaise = totals.amountReceivedPaise,
                        paymentMethod = paymentMethod.name,
                        referenceNumber = invoiceNum,
                        paymentDate = saleDateUtc,
                        notes = "At POS sale $invoiceNum",
                        status = "COMPLETED",
                        createdAt = now
                    )
                )
            }

            auditHelper.recordAudit(
                userId = session.userId,
                eventType = if (negativeOverridden) "SALE_NEGATIVE_STOCK_OVERRIDE" else "SALE_RECORDED",
                entityType = "SALE",
                entityId = saleId,
                eventData = "Sale $invoiceNum total=${MoneyUtils.formatInr(totals.totalPayablePaise)} paid=${MoneyUtils.formatInr(totals.amountReceivedPaise)} credit=${MoneyUtils.formatInr(totals.creditAmountPaise)}",
                nowUtc = now
            )
        }
        return saleId
    }

    /**
     * Reverses/returns a completed sale without deleting records:
     * restores stock, reverses customer udhaar receivable if any, and creates audit + sync entries.
     */
    suspend fun reverseSale(saleId: String, reason: String) {
        val session = sessionManager.requireOwner()
        val validReason = InputValidator.requireNonBlank(reason, "Reversal reason")
        val now = System.currentTimeMillis()

        db.withTransaction {
            val sale = db.salesDao().getSaleById(saleId)
                ?: throw IllegalArgumentException("Sale not found")
            require(sale.status == "COMPLETED") { "Sale is already ${sale.status.lowercase()}" }

            val items = db.salesDao().getSaleItems(saleId)
            db.salesDao().updateSale(sale.copy(status = "REVERSED"))

            val restoreMovements = items.map { item ->
                StockMovementEntity(
                    id = UUID.randomUUID().toString(),
                    productId = item.productId,
                    movementType = StockMovementType.CUSTOMER_RETURN.name,
                    quantityMillis = item.quantityMillis,
                    unitCostPaise = item.purchaseCostSnapshotPaise,
                    referenceType = "SALE_REVERSAL",
                    referenceId = saleId,
                    reason = "Reversal of ${sale.invoiceNumber}: $validReason",
                    createdAt = now,
                    createdBy = session.userId
                )
            }
            db.stockMovementDao().insertAll(restoreMovements)

            if (!sale.customerId.isNullOrBlank() && sale.creditAmountPaise > 0L) {
                val reversalTxId = UUID.randomUUID().toString()
                db.customerTransactionDao().insert(
                    CustomerTransactionEntity(
                        id = reversalTxId,
                        customerId = sale.customerId,
                        transactionType = CustomerTxType.SALES_RETURN.name,
                        debitPaise = 0L,
                        creditPaise = sale.creditAmountPaise,
                        description = "Sale Return / Reversal ${sale.invoiceNumber}: $validReason",
                        paymentMethod = sale.paymentMethod,
                        referenceType = "SALE_REVERSAL",
                        referenceId = saleId,
                        referenceNumber = sale.invoiceNumber,
                        transactionDate = now,
                        createdAt = now,
                        createdBy = session.userId
                    )
                )
                auditHelper.enqueueCustomerSyncIfShared(sale.customerId, reversalTxId, "SALE_REVERSED", now)
            }

            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "SALE_REVERSED",
                entityType = "SALE",
                entityId = saleId,
                eventData = "Reversed ${sale.invoiceNumber} (${MoneyUtils.formatInr(sale.totalPaise)}). Reason: $validReason",
                nowUtc = now
            )
        }
    }
}
