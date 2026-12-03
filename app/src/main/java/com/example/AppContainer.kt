package com.example

import android.content.Context
import com.example.core.security.CryptoManager
import com.example.core.security.SecurePreferences
import com.example.core.security.SessionManager
import com.example.data.backup.BackupManager
import com.example.data.export.ExportManager
import com.example.data.export.KhatabookImportParser
import com.example.data.export.SpreadsheetImportHelper
import com.example.data.integration.CustomerSheetSyncService
import com.example.data.integration.GoogleApiClientFactory
import com.example.data.integration.GoogleAuthManager
import com.example.data.integration.NetworkConnectivityObserver
import com.example.data.local.ShopDatabase
import com.example.data.repository.AuditAndOutboxHelper
import com.example.data.repository.AuthAndSettingsRepository
import com.example.data.repository.BusinessOperationsRepository
import com.example.data.repository.CustomerAndLedgerRepository
import com.example.data.repository.InventoryAndSalesRepository
import kotlinx.coroutines.runBlocking

/**
 * Manual Constructor Injection container for Shop Manager.
 * Manages encrypted SQLCipher database lifecycle cleanly across restores.
 */
class AppContainer(val appContext: Context) {
    val cryptoManager = CryptoManager(useAndroidKeystore = true)
    val securePrefs = SecurePreferences(appContext, cryptoManager)
    val sessionManager = SessionManager()
    val networkObserver = NetworkConnectivityObserver(appContext)
    val exportManager = ExportManager(appContext)
    val importHelper = SpreadsheetImportHelper(appContext)
    val khatabookImportParser = KhatabookImportParser(appContext, importHelper)

    private val sheetsApi by lazy { GoogleApiClientFactory.createSheetsApi() }
    private val driveApi by lazy { GoogleApiClientFactory.createDriveApi() }
    val googleAuthManager by lazy { GoogleAuthManager(appContext, securePrefs, driveApi) }

    @Volatile
    private var _database: ShopDatabase? = null

    val database: ShopDatabase
        get() = _database ?: synchronized(this) {
            _database ?: openEncryptedDatabase().also { _database = it }
        }

    private fun openEncryptedDatabase(): ShopDatabase {
        val key = runBlocking { securePrefs.getOrCreateDbPassphrase() }
        return ShopDatabase.createEncrypted(appContext, key)
    }

    @Synchronized
    fun closeDatabase() {
        _database?.close()
        _database = null
    }

    suspend fun reopenDatabase(): ShopDatabase {
        closeDatabase()
        val key = securePrefs.getOrCreateDbPassphrase()
        return synchronized(this) {
            _database?.close()
            ShopDatabase.createEncrypted(appContext, key).also { _database = it }
        }
    }

    private fun currentAuditHelper(): AuditAndOutboxHelper =
        AuditAndOutboxHelper(database, cryptoManager)

    val authRepo: AuthAndSettingsRepository
        get() = AuthAndSettingsRepository(database, cryptoManager, securePrefs, sessionManager, currentAuditHelper())

    val customerRepo: CustomerAndLedgerRepository
        get() = CustomerAndLedgerRepository(database, sessionManager, currentAuditHelper())

    val inventorySalesRepo: InventoryAndSalesRepository
        get() = InventoryAndSalesRepository(database, sessionManager, currentAuditHelper())

    val businessRepo: BusinessOperationsRepository
        get() = BusinessOperationsRepository(database, sessionManager, currentAuditHelper())

    val sheetSyncService: CustomerSheetSyncService
        get() = CustomerSheetSyncService(
            db = database,
            sheetsApi = sheetsApi,
            driveApi = driveApi,
            authManager = googleAuthManager,
            cryptoManager = cryptoManager,
            sessionManager = sessionManager,
            auditHelper = currentAuditHelper(),
            networkObserver = networkObserver
        )

    val backupManager: BackupManager = BackupManager(
        context = appContext,
        dbProvider = { database },
        reopenDatabase = { reopenDatabase() },
        closeDatabase = { closeDatabase() },
        cryptoManager = cryptoManager,
        securePrefs = securePrefs,
        sessionManager = sessionManager,
        auditHelperProvider = { currentAuditHelper() }
    )
}
