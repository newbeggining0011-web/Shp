package com.example.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "app_settings")
data class AppSettingsEntity(
    @PrimaryKey val id: String = "default",
    @ColumnInfo(name = "shop_name") val shopName: String,
    @ColumnInfo(name = "shop_address") val shopAddress: String = "",
    @ColumnInfo(name = "shop_phone") val shopPhone: String = "",
    @ColumnInfo(name = "shop_email") val shopEmail: String = "",
    val currency: String = "INR",
    val timezone: String = "Asia/Kolkata",
    @ColumnInfo(name = "invoice_prefix") val invoicePrefix: String = "INV",
    @ColumnInfo(name = "next_invoice_number") val nextInvoiceNumber: Long = 1001L,
    @ColumnInfo(name = "tax_configuration") val taxConfiguration: String = "{\"enabled\":false,\"defaultRateBps\":0,\"label\":\"GST\"}",
    @ColumnInfo(name = "backup_configuration") val backupConfiguration: String = "{\"dailyEnabled\":true,\"keepDaily\":7,\"keepWeekly\":4,\"keepMonthly\":3}",
    @ColumnInfo(name = "security_configuration") val securityConfiguration: String = "{\"allowNegativeStock\":false,\"overpaymentPolicy\":\"CREDIT_ADVANCE\",\"defaultPaymentMethod\":\"CASH\",\"theme\":\"SYSTEM\"}",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(
    tableName = "users",
    indices = [Index(value = ["role"]), Index(value = ["status"])]
)
data class UserEntity(
    @PrimaryKey val id: String,
    val name: String,
    val role: String, // OWNER | EMPLOYEE
    @ColumnInfo(name = "pin_hash") val pinHash: String,
    @ColumnInfo(name = "permissions_json") val permissionsJson: String = "{}",
    val status: String = "ACTIVE", // ACTIVE | INACTIVE
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(
    tableName = "customers",
    indices = [
        Index(value = ["name"]),
        Index(value = ["phone"]),
        Index(value = ["status"])
    ]
)
data class CustomerEntity(
    @PrimaryKey val id: String,
    val name: String,
    val phone: String,
    val email: String? = null,
    val address: String? = null,
    val notes: String? = null,
    @ColumnInfo(name = "opening_balance_paise") val openingBalancePaise: Long = 0L,
    val status: String = "ACTIVE", // ACTIVE | INACTIVE | MERGED
    @ColumnInfo(name = "merged_into_customer_id") val mergedIntoCustomerId: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(
    tableName = "categories",
    indices = [Index(value = ["name"], unique = true)]
)
data class CategoryEntity(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(
    tableName = "products",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["category_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["name"]),
        Index(value = ["sku"]),
        Index(value = ["barcode"]),
        Index(value = ["category_id"]),
        Index(value = ["status"])
    ]
)
data class ProductEntity(
    @PrimaryKey val id: String,
    val name: String,
    val sku: String = "",
    val barcode: String = "",
    @ColumnInfo(name = "category_id") val categoryId: String,
    val brand: String = "",
    val unit: String = "Piece",
    @ColumnInfo(name = "purchase_price_paise") val purchasePricePaise: Long,
    @ColumnInfo(name = "selling_price_paise") val sellingPricePaise: Long,
    @ColumnInfo(name = "minimum_stock_millis") val minimumStockMillis: Long = 5_000L,
    @ColumnInfo(name = "maximum_stock_millis") val maximumStockMillis: Long? = null,
    val description: String = "",
    val status: String = "ACTIVE", // ACTIVE | INACTIVE
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)
