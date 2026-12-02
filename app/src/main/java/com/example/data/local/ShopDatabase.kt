package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.local.dao.AuditDao
import com.example.data.local.dao.BackupDao
import com.example.data.local.dao.CategoryDao
import com.example.data.local.dao.CustomerDao
import com.example.data.local.dao.CustomerTransactionDao
import com.example.data.local.dao.ExpenseDao
import com.example.data.local.dao.PaymentDao
import com.example.data.local.dao.ProductDao
import com.example.data.local.dao.PurchaseDao
import com.example.data.local.dao.SalesDao
import com.example.data.local.dao.SettingsDao
import com.example.data.local.dao.StockMovementDao
import com.example.data.local.dao.SupplierDao
import com.example.data.local.dao.SyncDao
import com.example.data.local.dao.UserDao
import com.example.data.local.entity.AppSettingsEntity
import com.example.data.local.entity.AuditLogEntity
import com.example.data.local.entity.BackupHistoryEntity
import com.example.data.local.entity.CategoryEntity
import com.example.data.local.entity.CustomerEntity
import com.example.data.local.entity.CustomerShareEntity
import com.example.data.local.entity.CustomerTransactionEntity
import com.example.data.local.entity.ExpenseEntity
import com.example.data.local.entity.PaymentEntity
import com.example.data.local.entity.ProductEntity
import com.example.data.local.entity.PurchaseEntity
import com.example.data.local.entity.PurchaseItemEntity
import com.example.data.local.entity.SaleEntity
import com.example.data.local.entity.SaleItemEntity
import com.example.data.local.entity.StockMovementEntity
import com.example.data.local.entity.SupplierEntity
import com.example.data.local.entity.SupplierTransactionEntity
import com.example.data.local.entity.SyncHistoryEntity
import com.example.data.local.entity.SyncOutboxEntity
import com.example.data.local.entity.UserEntity
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [
        AppSettingsEntity::class,
        UserEntity::class,
        CustomerEntity::class,
        CategoryEntity::class,
        ProductEntity::class,
        CustomerTransactionEntity::class,
        SaleEntity::class,
        SaleItemEntity::class,
        PaymentEntity::class,
        SupplierEntity::class,
        PurchaseEntity::class,
        PurchaseItemEntity::class,
        StockMovementEntity::class,
        SupplierTransactionEntity::class,
        ExpenseEntity::class,
        AuditLogEntity::class,
        CustomerShareEntity::class,
        SyncOutboxEntity::class,
        SyncHistoryEntity::class,
        BackupHistoryEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class ShopDatabase : RoomDatabase() {
    abstract fun settingsDao(): SettingsDao
    abstract fun userDao(): UserDao
    abstract fun customerDao(): CustomerDao
    abstract fun categoryDao(): CategoryDao
    abstract fun productDao(): ProductDao
    abstract fun customerTransactionDao(): CustomerTransactionDao
    abstract fun salesDao(): SalesDao
    abstract fun paymentDao(): PaymentDao
    abstract fun stockMovementDao(): StockMovementDao
    abstract fun supplierDao(): SupplierDao
    abstract fun purchaseDao(): PurchaseDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun auditDao(): AuditDao
    abstract fun syncDao(): SyncDao
    abstract fun backupDao(): BackupDao

    companion object {
        const val DB_NAME = "shop_manager_encrypted.db"
        const val SCHEMA_VERSION = 1

        fun createEncrypted(
            context: Context,
            passphraseBytes: ByteArray
        ): ShopDatabase {
            System.loadLibrary("sqlcipher")
            val factory = SupportOpenHelperFactory(passphraseBytes)
            return Room.databaseBuilder(
                context.applicationContext,
                ShopDatabase::class.java,
                DB_NAME
            )
                .openHelperFactory(factory)
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        super.onOpen(db)
                        db.execSQL("PRAGMA foreign_keys=ON;")
                    }
                })
                .build()
        }

        fun createInMemoryForTest(context: Context): ShopDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                ShopDatabase::class.java
            )
                .allowMainThreadQueries()
                .addCallback(object : Callback() {
                    override fun onOpen(db: SupportSQLiteDatabase) {
                        super.onOpen(db)
                        db.execSQL("PRAGMA foreign_keys=ON;")
                    }
                })
                .build()
        }
    }
}
