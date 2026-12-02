package com.example.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.local.entity.AuditLogEntity
import com.example.data.local.entity.BackupHistoryEntity
import com.example.data.local.entity.CustomerShareEntity
import com.example.data.local.entity.SyncHistoryEntity
import com.example.data.local.entity.SyncOutboxEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AuditDao {
    @Query("SELECT * FROM audit_logs ORDER BY sequence_number DESC LIMIT 500")
    fun observeRecentLogs(): Flow<List<AuditLogEntity>>

    @Query("SELECT * FROM audit_logs ORDER BY sequence_number ASC")
    suspend fun getAllChronologicalOnce(): List<AuditLogEntity>

    @Query("SELECT * FROM audit_logs ORDER BY sequence_number DESC LIMIT 1")
    suspend fun getLatestLogOnce(): AuditLogEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(log: AuditLogEntity)
}

data class CustomerShareWithCustomerRow(
    val id: String,
    val customerId: String,
    val customerName: String,
    val customerPhone: String,
    val googleAccountEmail: String,
    val spreadsheetId: String,
    val spreadsheetUrl: String,
    val sharingStatus: String,
    val permissionStatus: String,
    val lastSyncedHash: String,
    val lastError: String?,
    val lastSuccessfulSyncAt: Long?,
    val updatedAt: Long
)

@Dao
interface SyncDao {
    @Query(
        """
        SELECT cs.id, cs.customer_id AS customerId, c.name AS customerName, c.phone AS customerPhone,
               cs.google_account_email AS googleAccountEmail, cs.spreadsheet_id AS spreadsheetId,
               cs.spreadsheet_url AS spreadsheetUrl, cs.sharing_status AS sharingStatus,
               cs.permission_status AS permissionStatus, cs.last_synced_hash AS lastSyncedHash,
               cs.last_error AS lastError, cs.last_successful_sync_at AS lastSuccessfulSyncAt,
               cs.updated_at AS updatedAt
        FROM customer_shares cs
        INNER JOIN customers c ON c.id = cs.customer_id
        ORDER BY c.name COLLATE NOCASE ASC
        """
    )
    fun observeCustomerShares(): Flow<List<CustomerShareWithCustomerRow>>

    @Query("SELECT * FROM customer_shares WHERE customer_id = :customerId LIMIT 1")
    suspend fun getShareByCustomerId(customerId: String): CustomerShareEntity?

    @Query("SELECT * FROM customer_shares WHERE sharing_status = 'ENABLED'")
    suspend fun getEnabledSharesOnce(): List<CustomerShareEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertShare(share: CustomerShareEntity)

    @Query("SELECT * FROM sync_outbox ORDER BY created_at DESC")
    fun observeOutbox(): Flow<List<SyncOutboxEntity>>

    @Query(
        """
        SELECT * FROM sync_outbox
        WHERE sync_status IN ('PENDING', 'FAILED_TRANSIENT')
          AND next_retry_at <= :nowUtc
        ORDER BY created_at ASC
        """
    )
    suspend fun getEligibleOutboxItems(nowUtc: Long): List<SyncOutboxEntity>

    @Query("SELECT COUNT(*) FROM sync_outbox WHERE sync_status IN ('PENDING', 'IN_PROGRESS', 'FAILED_TRANSIENT')")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM sync_outbox WHERE sync_status IN ('FAILED_TRANSIENT', 'FAILED_PERMANENT')")
    fun observeErrorCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertOutboxItem(item: SyncOutboxEntity)

    @Update
    suspend fun updateOutboxItem(item: SyncOutboxEntity)

    @Query("UPDATE sync_outbox SET sync_status = 'PENDING', next_retry_at = 0, updated_at = :nowUtc WHERE sync_status IN ('FAILED_TRANSIENT', 'FAILED_PERMANENT')")
    suspend fun retryAllFailed(nowUtc: Long)

    @Query("SELECT * FROM sync_history ORDER BY started_at DESC LIMIT 200")
    fun observeSyncHistory(): Flow<List<SyncHistoryEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSyncHistory(history: SyncHistoryEntity)
}

@Dao
interface BackupDao {
    @Query("SELECT * FROM backup_history ORDER BY created_at DESC")
    fun observeBackups(): Flow<List<BackupHistoryEntity>>

    @Query("SELECT * FROM backup_history WHERE integrity_status = 'VERIFIED' ORDER BY created_at DESC")
    suspend fun getVerifiedBackupsOnce(): List<BackupHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(backup: BackupHistoryEntity)

    @Query("DELETE FROM backup_history WHERE id = :id")
    suspend fun deleteById(id: String)
}
