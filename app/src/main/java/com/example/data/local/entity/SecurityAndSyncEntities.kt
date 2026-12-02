package com.example.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "audit_logs",
    indices = [
        Index(value = ["created_at"]),
        Index(value = ["event_type"]),
        Index(value = ["entity_type", "entity_id"])
    ]
)
data class AuditLogEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "sequence_number") val sequenceNumber: Long,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "event_type") val eventType: String,
    @ColumnInfo(name = "entity_type") val entityType: String,
    @ColumnInfo(name = "entity_id") val entityId: String,
    @ColumnInfo(name = "event_data") val eventData: String,
    @ColumnInfo(name = "previous_hash") val previousHash: String,
    @ColumnInfo(name = "current_hash") val currentHash: String,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Entity(
    tableName = "customer_shares",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["id"],
            childColumns = ["customer_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["customer_id"], unique = true),
        Index(value = ["sharing_status"])
    ]
)
data class CustomerShareEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "customer_id") val customerId: String,
    @ColumnInfo(name = "google_account_email") val googleAccountEmail: String,
    @ColumnInfo(name = "spreadsheet_id") val spreadsheetId: String,
    @ColumnInfo(name = "spreadsheet_url") val spreadsheetUrl: String,
    @ColumnInfo(name = "sharing_status") val sharingStatus: String, // ENABLED | PAUSED | REVOKED
    @ColumnInfo(name = "permission_status") val permissionStatus: String, // READER_GRANTED | PENDING | REVOKED | ERROR
    @ColumnInfo(name = "last_synced_hash") val lastSyncedHash: String = "",
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
    @ColumnInfo(name = "last_successful_sync_at") val lastSuccessfulSyncAt: Long? = null
)

@Entity(
    tableName = "sync_outbox",
    foreignKeys = [
        ForeignKey(
            entity = CustomerEntity::class,
            parentColumns = ["id"],
            childColumns = ["customer_id"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["event_uuid"], unique = true),
        Index(value = ["customer_id"]),
        Index(value = ["sync_status"]),
        Index(value = ["next_retry_at"])
    ]
)
data class SyncOutboxEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "event_uuid") val eventUuid: String,
    @ColumnInfo(name = "customer_id") val customerId: String,
    @ColumnInfo(name = "entity_id") val entityId: String,
    @ColumnInfo(name = "event_type") val eventType: String,
    @ColumnInfo(name = "payload_version") val payloadVersion: Int = 1,
    @ColumnInfo(name = "sync_status") val syncStatus: String, // PENDING | IN_PROGRESS | COMPLETED | FAILED_TRANSIENT | FAILED_PERMANENT
    @ColumnInfo(name = "retry_count") val retryCount: Int = 0,
    @ColumnInfo(name = "next_retry_at") val nextRetryAt: Long = 0L,
    @ColumnInfo(name = "last_error") val lastError: String? = null,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Long
)

@Entity(
    tableName = "sync_history",
    indices = [
        Index(value = ["customer_id"]),
        Index(value = ["started_at"]),
        Index(value = ["status"])
    ]
)
data class SyncHistoryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "customer_id") val customerId: String,
    @ColumnInfo(name = "event_id") val eventId: String,
    val operation: String,
    val status: String, // SUCCESS | FAILED | INTEGRITY_WARNING
    @ColumnInfo(name = "error_code") val errorCode: String? = null,
    @ColumnInfo(name = "error_message") val errorMessage: String? = null,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "completed_at") val completedAt: Long
)

@Entity(
    tableName = "backup_history",
    indices = [Index(value = ["created_at"]), Index(value = ["backup_type"])]
)
data class BackupHistoryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "backup_path") val backupPath: String,
    @ColumnInfo(name = "backup_type") val backupType: String, // AUTO_DAILY | AUTO_WEEKLY | AUTO_MONTHLY | MANUAL | SAFETY_PRE_RESTORE | EXTERNAL_SAF
    @ColumnInfo(name = "backup_size") val backupSize: Long,
    @ColumnInfo(name = "backup_version") val backupVersion: Int,
    @ColumnInfo(name = "integrity_status") val integrityStatus: String, // VERIFIED | FAILED
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(name = "verified_at") val verifiedAt: Long?
)
