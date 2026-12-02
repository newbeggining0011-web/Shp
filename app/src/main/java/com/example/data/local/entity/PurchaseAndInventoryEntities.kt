package com.example.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "suppliers",
    indices = [Index(value = ["name"]), Index(value = ["phone"]), Index(value = ["status"])]
)
data class SupplierEntity(
    @PrimaryKey val id: String,
    val name: String,
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    @ColumnInfo(name = "opening_payable_paise") val openingPayablePaise: Long = 0L,
    val notes: String = "",
    val status: String = "ACTIVE", // ACTIVE | INACTIVE
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(
    tableName = "purchases",
    foreignKeys = [
        ForeignKey(
            entity = SupplierEntity::class,
            parentColumns = ["id"],
            childColumns = ["supplier_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["supplier_id"]),
        Index(value = ["invoice_number"]),
        Index(value = ["purchase_date"]),
        Index(value = ["status"])
    ]
)
data class PurchaseEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "supplier_id") val supplierId: String,
    @ColumnInfo(name = "invoice_number") val invoiceNumber: String,
    @ColumnInfo(name = "subtotal_paise") val subtotalPaise: Long,
    @ColumnInfo(name = "discount_paise") val discountPaise: Long,
    @ColumnInfo(name = "tax_paise") val taxPaise: Long,
    @ColumnInfo(name = "total_paise") val totalPaise: Long,
    @ColumnInfo(name = "amount_paid_paise") val amountPaidPaise: Long,
    @ColumnInfo(name = "payment_method") val paymentMethod: String,
    val notes: String = "",
    @ColumnInfo(name = "purchase_date") val purchaseDate: Long,
    val status: String = "COMPLETED", // COMPLETED | RETURNED | REVERSED
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Entity(
    tableName = "purchase_items",
    foreignKeys = [
        ForeignKey(
            entity = PurchaseEntity::class,
            parentColumns = ["id"],
            childColumns = ["purchase_id"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["product_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["purchase_id"]),
        Index(value = ["product_id"])
    ]
)
data class PurchaseItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "purchase_id") val purchaseId: String,
    @ColumnInfo(name = "product_id") val productId: String,
    @ColumnInfo(name = "product_name_snapshot") val productNameSnapshot: String,
    @ColumnInfo(name = "quantity_millis") val quantityMillis: Long,
    @ColumnInfo(name = "purchase_price_paise") val purchasePricePaise: Long,
    @ColumnInfo(name = "discount_paise") val discountPaise: Long,
    @ColumnInfo(name = "tax_paise") val taxPaise: Long,
    @ColumnInfo(name = "line_total_paise") val lineTotalPaise: Long
)

@Entity(
    tableName = "stock_movements",
    foreignKeys = [
        ForeignKey(
            entity = ProductEntity::class,
            parentColumns = ["id"],
            childColumns = ["product_id"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["created_by"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["product_id"]),
        Index(value = ["movement_type"]),
        Index(value = ["reference_id"]),
        Index(value = ["created_at"]),
        Index(value = ["created_by"])
    ]
)
data class StockMovementEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "product_id") val productId: String,
    @ColumnInfo(name = "movement_type") val movementType: String,
    @ColumnInfo(name = "quantity_millis") val quantityMillis: Long, // positive for in, negative for out
    @ColumnInfo(name = "unit_cost_paise") val unitCostPaise: Long = 0L,
    @ColumnInfo(name = "reference_type") val referenceType: String? = null,
    @ColumnInfo(name = "reference_id") val referenceId: String? = null,
    val reason: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String
)

/**
 * Supplier Liability Ledger convention:
 * - Credit = increases supplier payable (e.g., credit purchase, positive adjustment)
 * - Debit = decreases supplier payable (e.g., payment made, purchase return)
 * Supplier Payable = Opening Payable + Total Credits - Total Debits
 */
@Entity(
    tableName = "supplier_transactions",
    foreignKeys = [
        ForeignKey(
            entity = SupplierEntity::class,
            parentColumns = ["id"],
            childColumns = ["supplier_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["supplier_id"]),
        Index(value = ["transaction_date"]),
        Index(value = ["reference_id"])
    ]
)
data class SupplierTransactionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "supplier_id") val supplierId: String,
    @ColumnInfo(name = "transaction_type") val transactionType: String,
    @ColumnInfo(name = "debit_paise") val debitPaise: Long,
    @ColumnInfo(name = "credit_paise") val creditPaise: Long,
    @ColumnInfo(name = "reference_id") val referenceId: String? = null,
    val description: String,
    @ColumnInfo(name = "transaction_date") val transactionDate: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Entity(
    tableName = "expenses",
    indices = [
        Index(value = ["category"]),
        Index(value = ["expense_date"]),
        Index(value = ["status"])
    ]
)
data class ExpenseEntity(
    @PrimaryKey val id: String,
    val category: String,
    @ColumnInfo(name = "amount_paise") val amountPaise: Long,
    val description: String,
    @ColumnInfo(name = "payment_method") val paymentMethod: String,
    @ColumnInfo(name = "receipt_uri") val receiptUri: String? = null,
    @ColumnInfo(name = "expense_date") val expenseDate: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    val status: String = "POSTED" // POSTED | REVERSED
)
