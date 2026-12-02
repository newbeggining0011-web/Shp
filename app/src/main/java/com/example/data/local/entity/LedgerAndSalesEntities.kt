package com.example.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "customer_transactions",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["id"],
            childColumns = ["customer_id"],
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
        Index(value = ["customer_id"]),
        Index(value = ["transaction_date"]),
        Index(value = ["transaction_type"]),
        Index(value = ["reference_id"]),
        Index(value = ["reversal_of_transaction_id"]),
        Index(value = ["created_by"])
    ]
)
data class CustomerTransactionEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "customer_id") val customerId: String,
    @ColumnInfo(name = "transaction_type") val transactionType: String,
    @ColumnInfo(name = "debit_paise") val debitPaise: Long,
    @ColumnInfo(name = "credit_paise") val creditPaise: Long,
    val description: String,
    @ColumnInfo(name = "payment_method") val paymentMethod: String? = null,
    @ColumnInfo(name = "reference_type") val referenceType: String? = null,
    @ColumnInfo(name = "reference_id") val referenceId: String? = null,
    @ColumnInfo(name = "reference_number") val referenceNumber: String? = null,
    @ColumnInfo(name = "reversal_of_transaction_id") val reversalOfTransactionId: String? = null,
    @ColumnInfo(name = "transaction_date") val transactionDate: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "created_by") val createdBy: String,
    val status: String = "POSTED" // POSTED | REVERSED
)

@Entity(
    tableName = "sales",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["id"],
            childColumns = ["customer_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["invoice_number"], unique = true),
        Index(value = ["customer_id"]),
        Index(value = ["sale_date"]),
        Index(value = ["status"])
    ]
)
data class SaleEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "invoice_number") val invoiceNumber: String,
    @ColumnInfo(name = "customer_id") val customerId: String?,
    @ColumnInfo(name = "subtotal_paise") val subtotalPaise: Long,
    @ColumnInfo(name = "discount_paise") val discountPaise: Long,
    @ColumnInfo(name = "tax_paise") val taxPaise: Long,
    @ColumnInfo(name = "total_paise") val totalPaise: Long,
    @ColumnInfo(name = "amount_received_paise") val amountReceivedPaise: Long,
    @ColumnInfo(name = "credit_amount_paise") val creditAmountPaise: Long,
    @ColumnInfo(name = "payment_method") val paymentMethod: String,
    val notes: String = "",
    val status: String = "COMPLETED", // COMPLETED | RETURNED | REVERSED
    @ColumnInfo(name = "sale_date") val saleDate: Long,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Entity(
    tableName = "sale_items",
    foreignKeys = [
        ForeignKey(
            entity = SaleEntity::class,
            parentColumns = ["id"],
            childColumns = ["sale_id"],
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
        Index(value = ["sale_id"]),
        Index(value = ["product_id"])
    ]
)
data class SaleItemEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "sale_id") val saleId: String,
    @ColumnInfo(name = "product_id") val productId: String,
    @ColumnInfo(name = "product_name_snapshot") val productNameSnapshot: String,
    @ColumnInfo(name = "unit_snapshot") val unitSnapshot: String,
    @ColumnInfo(name = "quantity_millis") val quantityMillis: Long,
    @ColumnInfo(name = "unit_price_paise") val unitPricePaise: Long,
    @ColumnInfo(name = "purchase_cost_snapshot_paise") val purchaseCostSnapshotPaise: Long,
    @ColumnInfo(name = "discount_paise") val discountPaise: Long,
    @ColumnInfo(name = "tax_paise") val taxPaise: Long,
    @ColumnInfo(name = "line_total_paise") val lineTotalPaise: Long
)

@Entity(
    tableName = "payments",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["id"],
            childColumns = ["customer_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["customer_id"]),
        Index(value = ["payment_date"]),
        Index(value = ["payment_method"]),
        Index(value = ["status"])
    ]
)
data class PaymentEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "customer_id") val customerId: String,
    @ColumnInfo(name = "amount_paise") val amountPaise: Long,
    @ColumnInfo(name = "payment_method") val paymentMethod: String,
    @ColumnInfo(name = "reference_number") val referenceNumber: String = "",
    @ColumnInfo(name = "payment_date") val paymentDate: Long,
    val notes: String = "",
    val status: String = "COMPLETED", // COMPLETED | REVERSED
    @ColumnInfo(name = "created_at") val createdAt: Long
)
