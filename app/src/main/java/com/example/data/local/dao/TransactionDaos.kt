package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.entity.CustomerTransactionEntity
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.SaleEntity
import com.example.data.local.entity.SaleItemEntity
import com.example.data.local.entity.StockMovementEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomerTransactionDao {
    @Query("SELECT * FROM customer_transactions WHERE customer_id = :customerId ORDER BY transaction_date ASC, created_at ASC")
    fun observeCustomerLedger(customerId: String): Flow<List<CustomerTransactionEntity>>

    @Query("SELECT * FROM customer_transactions WHERE customer_id = :customerId ORDER BY transaction_date ASC, created_at ASC")
    suspend fun getCustomerLedgerOnce(customerId: String): List<CustomerTransactionEntity>

    @Query("SELECT * FROM customer_transactions WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): CustomerTransactionEntity?

    @Query("SELECT * FROM customer_transactions WHERE transaction_date BETWEEN :startUtc AND :endUtc ORDER BY transaction_date DESC")
    fun observeInDateRange(startUtc: Long, endUtc: Long): Flow<List<CustomerTransactionEntity>>

    @Query("SELECT * FROM customer_transactions ORDER BY transaction_date DESC")
    suspend fun getAllOnce(): List<CustomerTransactionEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(tx: CustomerTransactionEntity)

    @Update
    suspend fun update(tx: CustomerTransactionEntity)
}

data class SaleWithCustomerRow(
    val id: String,
    val invoiceNumber: String,
    val customerId: String?,
    val customerName: String?,
    val subtotalPaise: Long,
    val discountPaise: Long,
    val taxPaise: Long,
    val totalPaise: Long,
    val amountReceivedPaise: Long,
    val creditAmountPaise: Long,
    val paymentMethod: String,
    val notes: String,
    val status: String,
    val saleDate: Long,
    val createdAt: Long
)

@Dao
interface SalesDao {
    @Query(
        """
        SELECT s.id, s.invoice_number AS invoiceNumber, s.customer_id AS customerId,
               c.name AS customerName, s.subtotal_paise AS subtotalPaise,
               s.discount_paise AS discountPaise, s.tax_paise AS taxPaise,
               s.total_paise AS totalPaise, s.amount_received_paise AS amountReceivedPaise,
               s.credit_amount_paise AS creditAmountPaise, s.payment_method AS paymentMethod,
               s.notes, s.status, s.sale_date AS saleDate, s.created_at AS createdAt
        FROM sales s
        LEFT JOIN customers c ON c.id = s.customer_id
        ORDER BY s.sale_date DESC, s.created_at DESC
        """
    )
    fun observeAllSales(): Flow<List<SaleWithCustomerRow>>

    @Query("SELECT * FROM sales WHERE id = :saleId LIMIT 1")
    suspend fun getSaleById(saleId: String): SaleEntity?

    @Query("SELECT * FROM sale_items WHERE sale_id = :saleId")
    suspend fun getSaleItems(saleId: String): List<SaleItemEntity>

    @Query("SELECT * FROM sale_items")
    fun observeAllSaleItems(): Flow<List<SaleItemEntity>>

    @Query("SELECT * FROM sales WHERE sale_date BETWEEN :startUtc AND :endUtc ORDER BY sale_date DESC")
    suspend fun getSalesInRangeOnce(startUtc: Long, endUtc: Long): List<SaleEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSale(sale: SaleEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSaleItems(items: List<SaleItemEntity>)

    @Update
    suspend fun updateSale(sale: SaleEntity)
}

@Dao
interface PaymentDao {
    @Query("SELECT * FROM payments ORDER BY payment_date DESC, created_at DESC")
    fun observeAllPayments(): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM payments WHERE customer_id = :customerId ORDER BY payment_date DESC")
    fun observeCustomerPayments(customerId: String): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM payments WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PaymentEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(payment: PaymentEntity)

    @Update
    suspend fun update(payment: PaymentEntity)
}

@Dao
interface StockMovementDao {
    @Query("SELECT * FROM stock_movements WHERE product_id = :productId ORDER BY created_at DESC")
    fun observeProductMovements(productId: String): Flow<List<StockMovementEntity>>

    @Query("SELECT * FROM stock_movements ORDER BY created_at DESC LIMIT 200")
    fun observeRecentMovements(): Flow<List<StockMovementEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(movement: StockMovementEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(movements: List<StockMovementEntity>)
}
