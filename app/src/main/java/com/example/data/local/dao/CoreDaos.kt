package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.entity.AppSettingsEntity
import com.example.data.local.entity.CategoryEntity
import com.example.data.local.entity.CustomerEntity
import com.example.data.local.entity.ProductEntity
import com.example.data.local.entity.UserEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SettingsDao {
    @Query("SELECT * FROM app_settings WHERE id = 'default' LIMIT 1")
    fun observeSettings(): Flow<AppSettingsEntity?>

    @Query("SELECT * FROM app_settings WHERE id = 'default' LIMIT 1")
    suspend fun getSettingsOnce(): AppSettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSettings(settings: AppSettingsEntity)
}

@Dao
interface UserDao {
    @Query("SELECT * FROM users WHERE status = 'ACTIVE' ORDER BY role DESC, name ASC")
    fun observeActiveUsers(): Flow<List<UserEntity>>

    @Query("SELECT * FROM users WHERE status = 'ACTIVE' ORDER BY role DESC, name ASC")
    suspend fun getActiveUsersOnce(): List<UserEntity>

    @Query("SELECT * FROM users WHERE role = 'OWNER' AND status = 'ACTIVE' LIMIT 1")
    suspend fun getOwnerOnce(): UserEntity?

    @Query("SELECT * FROM users WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): UserEntity?

    @Query("SELECT COUNT(*) FROM users WHERE role = 'OWNER'")
    suspend fun countOwners(): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(user: UserEntity)

    @Update
    suspend fun update(user: UserEntity)
}

data class CustomerBalanceRow(
    val id: String,
    val name: String,
    val phone: String,
    val email: String?,
    val address: String?,
    val notes: String?,
    val openingBalancePaise: Long,
    val totalDebitsPaise: Long,
    val totalCreditsPaise: Long,
    val balancePaise: Long,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long,
    val lastTransactionDate: Long?
)

@Dao
interface CustomerDao {
    @Query(
        """
        SELECT c.id, c.name, c.phone, c.email, c.address, c.notes,
               c.opening_balance_paise AS openingBalancePaise,
               COALESCE(SUM(t.debit_paise), 0) AS totalDebitsPaise,
               COALESCE(SUM(t.credit_paise), 0) AS totalCreditsPaise,
               (c.opening_balance_paise + COALESCE(SUM(t.debit_paise), 0) - COALESCE(SUM(t.credit_paise), 0)) AS balancePaise,
               c.status, c.created_at AS createdAt, c.updated_at AS updatedAt,
               MAX(t.transaction_date) AS lastTransactionDate
        FROM customers c
        LEFT JOIN customer_transactions t ON t.customer_id = c.id
        WHERE c.status != 'MERGED'
        GROUP BY c.id
        ORDER BY c.name COLLATE NOCASE ASC
        """
    )
    fun observeCustomersWithBalance(): Flow<List<CustomerBalanceRow>>

    @Query(
        """
        SELECT c.id, c.name, c.phone, c.email, c.address, c.notes,
               c.opening_balance_paise AS openingBalancePaise,
               COALESCE(SUM(t.debit_paise), 0) AS totalDebitsPaise,
               COALESCE(SUM(t.credit_paise), 0) AS totalCreditsPaise,
               (c.opening_balance_paise + COALESCE(SUM(t.debit_paise), 0) - COALESCE(SUM(t.credit_paise), 0)) AS balancePaise,
               c.status, c.created_at AS createdAt, c.updated_at AS updatedAt,
               MAX(t.transaction_date) AS lastTransactionDate
        FROM customers c
        LEFT JOIN customer_transactions t ON t.customer_id = c.id
        WHERE c.id = :customerId
        GROUP BY c.id
        LIMIT 1
        """
    )
    fun observeCustomerWithBalance(customerId: String): Flow<CustomerBalanceRow?>

    @Query("SELECT * FROM customers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CustomerEntity?

    @Query("SELECT * FROM customers WHERE phone = :phone AND status != 'MERGED'")
    suspend fun findByExactPhone(phone: String): List<CustomerEntity>

    @Query("SELECT * FROM customers WHERE status != 'MERGED' ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllCustomersOnce(): List<CustomerEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(customer: CustomerEntity)

    @Update
    suspend fun update(customer: CustomerEntity)
}

@Dao
interface CategoryDao {
    @Query("SELECT * FROM categories ORDER BY name COLLATE NOCASE ASC")
    fun observeCategories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM categories ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllOnce(): List<CategoryEntity>

    @Query("SELECT * FROM categories WHERE name = :name LIMIT 1")
    suspend fun findByName(name: String): CategoryEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(category: CategoryEntity)
}

data class ProductWithStockRow(
    val id: String,
    val name: String,
    val sku: String,
    val barcode: String,
    val categoryId: String,
    val categoryName: String,
    val brand: String,
    val unit: String,
    val purchasePricePaise: Long,
    val sellingPricePaise: Long,
    val minimumStockMillis: Long,
    val maximumStockMillis: Long?,
    val description: String,
    val status: String,
    val availableStockMillis: Long,
    val createdAt: Long,
    val updatedAt: Long
)

@Dao
interface ProductDao {
    @Query(
        """
        SELECT p.id, p.name, p.sku, p.barcode, p.category_id AS categoryId,
               COALESCE(cat.name, 'General') AS categoryName,
               p.brand, p.unit,
               p.purchase_price_paise AS purchasePricePaise,
               p.selling_price_paise AS sellingPricePaise,
               p.minimum_stock_millis AS minimumStockMillis,
               p.maximum_stock_millis AS maximumStockMillis,
               p.description, p.status,
               COALESCE(SUM(sm.quantity_millis), 0) AS availableStockMillis,
               p.created_at AS createdAt, p.updated_at AS updatedAt
        FROM products p
        LEFT JOIN categories cat ON cat.id = p.category_id
        LEFT JOIN stock_movements sm ON sm.product_id = p.id
        GROUP BY p.id
        ORDER BY p.name COLLATE NOCASE ASC
        """
    )
    fun observeProductsWithStock(): Flow<List<ProductWithStockRow>>

    @Query("SELECT * FROM products WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProductEntity?

    @Query("SELECT * FROM products WHERE barcode = :barcode AND barcode != '' AND status = 'ACTIVE' LIMIT 1")
    suspend fun findByBarcode(barcode: String): ProductEntity?

    @Query("SELECT COALESCE(SUM(quantity_millis), 0) FROM stock_movements WHERE product_id = :productId")
    suspend fun getCurrentStockMillis(productId: String): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(product: ProductEntity)

    @Update
    suspend fun update(product: ProductEntity)
}
