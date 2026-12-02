package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.entity.ExpenseEntity
import com.example.data.local.entity.PurchaseEntity
import com.example.data.local.entity.PurchaseItemEntity
import com.example.data.local.entity.SupplierEntity
import com.example.data.local.entity.SupplierTransactionEntity
import kotlinx.coroutines.flow.Flow

data class SupplierBalanceRow(
    val id: String,
    val name: String,
    val phone: String,
    val email: String,
    val address: String,
    val openingPayablePaise: Long,
    val totalCreditsPaise: Long,
    val totalDebitsPaise: Long,
    val payablePaise: Long,
    val notes: String,
    val status: String,
    val createdAt: Long,
    val updatedAt: Long
)

@Dao
interface SupplierDao {
    @Query(
        """
        SELECT s.id, s.name, s.phone, s.email, s.address,
               s.opening_payable_paise AS openingPayablePaise,
               COALESCE(SUM(st.credit_paise), 0) AS totalCreditsPaise,
               COALESCE(SUM(st.debit_paise), 0) AS totalDebitsPaise,
               (s.opening_payable_paise + COALESCE(SUM(st.credit_paise), 0) - COALESCE(SUM(st.debit_paise), 0)) AS payablePaise,
               s.notes, s.status, s.created_at AS createdAt, s.updated_at AS updatedAt
        FROM suppliers s
        LEFT JOIN supplier_transactions st ON st.supplier_id = s.id
        GROUP BY s.id
        ORDER BY s.name COLLATE NOCASE ASC
        """
    )
    fun observeSuppliersWithBalance(): Flow<List<SupplierBalanceRow>>

    @Query("SELECT * FROM suppliers WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): SupplierEntity?

    @Query("SELECT * FROM supplier_transactions WHERE supplier_id = :supplierId ORDER BY transaction_date DESC, created_at DESC")
    fun observeSupplierLedger(supplierId: String): Flow<List<SupplierTransactionEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(supplier: SupplierEntity)

    @Update
    suspend fun update(supplier: SupplierEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertTransaction(tx: SupplierTransactionEntity)
}

data class PurchaseWithSupplierRow(
    val id: String,
    val supplierId: String,
    val supplierName: String,
    val invoiceNumber: String,
    val subtotalPaise: Long,
    val discountPaise: Long,
    val taxPaise: Long,
    val totalPaise: Long,
    val amountPaidPaise: Long,
    val paymentMethod: String,
    val notes: String,
    val purchaseDate: Long,
    val status: String,
    val createdAt: Long
)

@Dao
interface PurchaseDao {
    @Query(
        """
        SELECT p.id, p.supplier_id AS supplierId, COALESCE(s.name, 'Supplier') AS supplierName,
               p.invoice_number AS invoiceNumber, p.subtotal_paise AS subtotalPaise,
               p.discount_paise AS discountPaise, p.tax_paise AS taxPaise,
               p.total_paise AS totalPaise, p.amount_paid_paise AS amountPaidPaise,
               p.payment_method AS paymentMethod, p.notes, p.purchase_date AS purchaseDate,
               p.status, p.created_at AS createdAt
        FROM purchases p
        LEFT JOIN suppliers s ON s.id = p.supplier_id
        ORDER BY p.purchase_date DESC, p.created_at DESC
        """
    )
    fun observePurchases(): Flow<List<PurchaseWithSupplierRow>>

    @Query("SELECT * FROM purchases WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PurchaseEntity?

    @Query("SELECT * FROM purchase_items WHERE purchase_id = :purchaseId")
    suspend fun getPurchaseItems(purchaseId: String): List<PurchaseItemEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertPurchase(purchase: PurchaseEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertItems(items: List<PurchaseItemEntity>)

    @Update
    suspend fun updatePurchase(purchase: PurchaseEntity)
}

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expenses ORDER BY expense_date DESC, created_at DESC")
    fun observeExpenses(): Flow<List<ExpenseEntity>>

    @Query("SELECT * FROM expenses WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ExpenseEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(expense: ExpenseEntity)

    @Update
    suspend fun update(expense: ExpenseEntity)
}
