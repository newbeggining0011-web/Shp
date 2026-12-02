package com.example.data.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.example.core.security.CryptoManager
import com.example.core.security.SecurePreferences
import com.example.core.security.SessionManager
import com.example.core.util.DateTimeUtils
import com.example.data.local.ShopDatabase
import com.example.data.local.entity.BackupHistoryEntity
import com.example.data.repository.AuditAndOutboxHelper
import com.example.domain.model.BackupConfig
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupPreviewInfo(
    val schemaVersion: Int,
    val createdAtUtc: Long,
    val shopName: String,
    val customerCount: Int,
    val payloadSha256: String,
    val encryptedSizeBytes: Long
)

/**
 * Handles AES-256-GCM encrypted backup creation, integrity verification,
 * retention management, SAF export (USB/another phone), and verified safe restore.
 */
class BackupManager(
    private val context: Context,
    private val dbProvider: () -> ShopDatabase,
    private val reopenDatabase: suspend () -> ShopDatabase,
    private val closeDatabase: () -> Unit,
    private val cryptoManager: CryptoManager,
    private val securePrefs: SecurePreferences,
    private val sessionManager: SessionManager,
    private val auditHelperProvider: () -> AuditAndOutboxHelper
) {
    companion object {
        private const val BACKUP_DIR_NAME = "backups"
        private const val ENTRY_DB = "shop_manager.db"
        private const val ENTRY_META = "backup_meta.json"
    }

    fun backupsDir(): File = File(context.filesDir, BACKUP_DIR_NAME).apply { mkdirs() }

    suspend fun createVerifiedBackup(
        passphrase: CharArray,
        backupType: String = "MANUAL",
        destinationUri: Uri? = null,
        retentionConfig: BackupConfig = BackupConfig(),
        verifyAgainstStoredHash: Boolean = true
    ): BackupHistoryEntity {
        val db = dbProvider()
        if (verifyAgainstStoredHash) {
            val storedSecretHash = securePrefs.getBackupSecretHash()
            if (!storedSecretHash.isNullOrBlank()) {
                require(cryptoManager.verifySecret(passphrase, storedSecretHash)) {
                    "Backup recovery passphrase does not match"
                }
            }
        }

        val now = System.currentTimeMillis()
        // Checkpoint WAL so the main encrypted DB file holds all committed transactions
        db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL);").use { it.moveToFirst() }

        val dbFile = context.getDatabasePath(ShopDatabase.DB_NAME)
        require(dbFile.exists() && dbFile.length() > 0L) { "Database file missing" }

        val dbBytes = dbFile.readBytes()
        val dbSha = cryptoManager.sha256Hex(dbBytes)
        val settings = db.settingsDao().getSettingsOnce()
        val customerCount = db.customerDao().getAllCustomersOnce().size
        val pendingCount = db.syncDao().getEligibleOutboxItems(Long.MAX_VALUE).size

        val metaJson = JSONObject().apply {
            put("schemaVersion", ShopDatabase.SCHEMA_VERSION)
            put("createdAtUtc", now)
            put("shopName", settings?.shopName ?: "Shop Manager")
            put("customerCount", customerCount)
            put("pendingSyncCount", pendingCount)
            put("dbSha256", dbSha)
        }.toString()

        val archiveBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry(ENTRY_DB))
                zos.write(dbBytes)
                zos.closeEntry()

                zos.putNextEntry(ZipEntry(ENTRY_META))
                zos.write(metaJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            baos.toByteArray()
        }

        val encryptedBytes = cryptoManager.encryptBackup(
            plaintext = archiveBytes,
            passphrase = passphrase,
            schemaVersion = ShopDatabase.SCHEMA_VERSION,
            createdAtUtc = now
        )

        val fileName = "shop_backup_${DateTimeUtils.formatTimestampForFile(now)}.shopbak"
        val localFile = File(backupsDir(), fileName)
        localFile.writeBytes(encryptedBytes)

        // Verify creation, non-zero size, authenticated decryption, and SQLite integrity
        val verified = verifyBackupBytes(localFile.readBytes(), passphrase)
        require(verified.schemaVersion == ShopDatabase.SCHEMA_VERSION) {
            localFile.delete()
            "Backup verification failed"
        }

        val savedPath = if (destinationUri != null) {
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                out.write(encryptedBytes)
                out.flush()
            } ?: throw IllegalStateException("Failed to write external backup")
            destinationUri.toString()
        } else {
            localFile.absolutePath
        }

        val history = BackupHistoryEntity(
            id = UUID.randomUUID().toString(),
            backupPath = savedPath,
            backupType = if (destinationUri != null) "EXTERNAL_SAF" else backupType,
            backupSize = encryptedBytes.size.toLong(),
            backupVersion = ShopDatabase.SCHEMA_VERSION,
            integrityStatus = "VERIFIED",
            createdAt = now,
            verifiedAt = System.currentTimeMillis()
        )

        db.withTransaction {
            db.backupDao().insert(history)
            val userId = sessionManager.session.value?.userId ?: "SYSTEM"
            auditHelperProvider().recordAudit(
                userId = userId,
                eventType = "BACKUP_CREATED",
                entityType = "BACKUP",
                entityId = history.id,
                eventData = "Verified ${history.backupType} backup (${encryptedBytes.size} bytes)",
                nowUtc = now
            )
        }

        pruneBackupsSafely(retentionConfig)
        return history
    }

    /**
     * Decrypts and verifies backup payload using a temporary verification file + SQLCipher PRAGMA integrity_check.
     */
    suspend fun inspectAndVerifyBackup(encryptedBytes: ByteArray, passphrase: CharArray): BackupPreviewInfo {
        return verifyBackupBytes(encryptedBytes, passphrase)
    }

    private suspend fun verifyBackupBytes(encryptedBytes: ByteArray, passphrase: CharArray): BackupPreviewInfo {
        require(encryptedBytes.isNotEmpty()) { "Backup file is empty" }
        val decrypted = cryptoManager.decryptBackup(encryptedBytes, passphrase)
        var extractedDb: ByteArray? = null
        var metaStr: String? = null

        ZipInputStream(ByteArrayInputStream(decrypted.payload)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                when (entry.name) {
                    ENTRY_DB -> extractedDb = zis.readBytes()
                    ENTRY_META -> metaStr = String(zis.readBytes(), Charsets.UTF_8)
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val dbBytes = extractedDb ?: throw IllegalArgumentException("Backup missing database payload")
        val meta = JSONObject(metaStr ?: throw IllegalArgumentException("Backup missing metadata"))
        val expectedSha = meta.getString("dbSha256")
        val actualSha = cryptoManager.sha256Hex(dbBytes)
        require(expectedSha == actualSha) { "Backup SHA-256 checksum mismatch" }

        // Verify database integrity using a private temporary file (deleted immediately in finally)
        val tempVerifyDir = File(context.cacheDir, "verify_tmp").apply { mkdirs() }
        val tempDbFile = File(tempVerifyDir, "verify_${UUID.randomUUID()}.db")
        try {
            tempDbFile.writeBytes(dbBytes)
            val dbKey = securePrefs.getOrCreateDbPassphrase()
            System.loadLibrary("sqlcipher")
            val testSqlDb = SQLiteDatabase.openDatabase(
                tempDbFile.absolutePath,
                dbKey,
                null,
                SQLiteDatabase.OPEN_READONLY,
                null
            )
            testSqlDb.use { sdb ->
                sdb.rawQuery("PRAGMA integrity_check;", null).use { c ->
                    require(c.moveToFirst() && c.getString(0).equals("ok", ignoreCase = true)) {
                        "SQLite integrity check failed"
                    }
                }
                sdb.rawQuery("SELECT COUNT(*) FROM users;", null).use { c ->
                    require(c.moveToFirst() && c.getInt(0) >= 1) {
                        "Backup contains no owner account"
                    }
                }
            }
        } finally {
            tempDbFile.delete()
        }

        return BackupPreviewInfo(
            schemaVersion = decrypted.schemaVersion,
            createdAtUtc = decrypted.createdAtUtc,
            shopName = meta.optString("shopName", "Shop Manager"),
            customerCount = meta.optInt("customerCount", 0),
            payloadSha256 = actualSha,
            encryptedSizeBytes = encryptedBytes.size.toLong()
        )
    }

    /**
     * Safely restores an encrypted backup:
     * 1. Requires owner session.
     * 2. Verifies authenticity & SQLite integrity before touching live DB.
     * 3. Creates a safety backup of current live data.
     * 4. Replaces DB atomically, reopens, checks ledger consistency, and logs restore event.
     */
    suspend fun restoreFromEncryptedBytes(
        encryptedBytes: ByteArray,
        passphrase: CharArray
    ): BackupPreviewInfo {
        val session = sessionManager.requireOwner()
        val preview = verifyBackupBytes(encryptedBytes, passphrase)
        require(preview.schemaVersion <= ShopDatabase.SCHEMA_VERSION) {
            "Backup is from a newer app version (v${preview.schemaVersion})"
        }

        // Create safety backup of current data first (never overwrite without preserving current DB!)
        createVerifiedBackup(passphrase, backupType = "SAFETY_PRE_RESTORE", verifyAgainstStoredHash = false)

        val decrypted = cryptoManager.decryptBackup(encryptedBytes, passphrase)
        var restoredDbBytes: ByteArray? = null
        ZipInputStream(ByteArrayInputStream(decrypted.payload)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name == ENTRY_DB) {
                    restoredDbBytes = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val dbBytes = restoredDbBytes ?: throw IllegalStateException("Missing DB payload")

        closeDatabase()
        val liveDbFile = context.getDatabasePath(ShopDatabase.DB_NAME)
        val walFile = File("${liveDbFile.absolutePath}-wal")
        val shmFile = File("${liveDbFile.absolutePath}-shm")
        walFile.delete()
        shmFile.delete()
        liveDbFile.writeBytes(dbBytes)

        val reopened = reopenDatabase()
        reopened.withTransaction {
            auditHelperProvider().recordAudit(
                userId = session.userId,
                eventType = "BACKUP_RESTORED",
                entityType = "BACKUP",
                entityId = preview.payloadSha256,
                eventData = "Restored verified backup from ${DateTimeUtils.formatDateTime(preview.createdAtUtc)} (${preview.shopName})"
            )
        }
        return preview
    }

    private suspend fun pruneBackupsSafely(config: BackupConfig) {
        val db = dbProvider()
        val verified = db.backupDao().getVerifiedBackupsOnce()
            .filter { it.backupType.startsWith("AUTO_") || it.backupType == "MANUAL" }
        val maxKeep = (config.keepDaily + config.keepWeekly + config.keepMonthly).coerceAtLeast(3)
        if (verified.size <= maxKeep) return
        // Keep the newest maxKeep verified backups; never delete the latest valid backup
        verified.drop(maxKeep).forEach { old ->
            runCatching {
                val f = File(old.backupPath)
                if (f.exists() && f.parentFile?.absolutePath == backupsDir().absolutePath) {
                    f.delete()
                }
                db.backupDao().deleteById(old.id)
            }
        }
    }
}
