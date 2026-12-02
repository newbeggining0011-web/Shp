package com.example.data.repository

import androidx.room.withTransaction
import com.example.core.security.ActiveSession
import com.example.core.security.CryptoManager
import com.example.core.security.EmployeePermissions
import com.example.core.security.SecurePreferences
import com.example.core.security.SessionManager
import com.example.core.security.UserRole
import com.example.core.util.InputValidator
import com.example.data.local.ShopDatabase
import com.example.data.local.entity.AppSettingsEntity
import com.example.data.local.entity.AuditLogEntity
import com.example.data.local.entity.CategoryEntity
import com.example.data.local.entity.UserEntity
import com.example.domain.AccountingEngine
import com.example.domain.model.AuditVerificationResult
import com.example.domain.model.BackupConfig
import com.example.domain.model.OverpaymentPolicy
import com.example.domain.model.PaymentMethod
import com.example.domain.model.ShopPolicyConfig
import com.example.domain.model.TaxConfig
import kotlinx.coroutines.flow.Flow
import org.json.JSONObject
import java.util.UUID

sealed class PinLoginResult {
    data class Success(val session: ActiveSession) : PinLoginResult()
    data class Failed(val remainingBeforeLockout: Int, val lockoutUntilUtc: Long) : PinLoginResult()
    data class LockedOut(val lockoutUntilUtc: Long) : PinLoginResult()
}

class AuthAndSettingsRepository(
    private val db: ShopDatabase,
    private val cryptoManager: CryptoManager,
    private val securePrefs: SecurePreferences,
    private val sessionManager: SessionManager,
    private val auditHelper: AuditAndOutboxHelper
) {
    val settingsFlow: Flow<AppSettingsEntity?> = db.settingsDao().observeSettings()
    val activeUsersFlow: Flow<List<UserEntity>> = db.userDao().observeActiveUsers()
    val auditLogsFlow: Flow<List<AuditLogEntity>> = db.auditDao().observeRecentLogs()

    suspend fun isFirstTimeSetupRequired(): Boolean = db.userDao().countOwners() == 0

    suspend fun completeFirstTimeSetup(
        shopName: String,
        ownerName: String,
        shopPhone: String,
        pin: String,
        recoveryQuestion: String,
        recoveryAnswer: String,
        backupPassphrase: String
    ): ActiveSession {
        val validShop = InputValidator.requireNonBlank(shopName, "Shop name")
        val validOwner = InputValidator.requireNonBlank(ownerName, "Owner name")
        val validPhone = InputValidator.validatePhone(shopPhone, required = false)
        val validPin = InputValidator.validatePinFormat(pin)
        val validQuestion = InputValidator.requireNonBlank(recoveryQuestion, "Recovery question")
        val validAnswer = InputValidator.requireNonBlank(recoveryAnswer, "Recovery answer").lowercase()
        val validBackupPass = InputValidator.requireNonBlank(backupPassphrase, "Backup recovery passphrase")
        require(validBackupPass.length >= 6) { "Backup passphrase must be at least 6 characters" }

        val now = System.currentTimeMillis()
        val ownerId = UUID.randomUUID().toString()
        val pinHash = cryptoManager.hashSecret(validPin.toCharArray())
        val recoveryHash = cryptoManager.hashSecret(validAnswer.toCharArray())
        val backupHash = cryptoManager.hashSecret(validBackupPass.toCharArray())

        db.withTransaction {
            require(db.userDao().countOwners() == 0) { "Owner already configured" }

            db.settingsDao().upsertSettings(
                AppSettingsEntity(
                    id = "default",
                    shopName = validShop,
                    shopPhone = validPhone,
                    createdAt = now,
                    updatedAt = now
                )
            )
            db.userDao().insert(
                UserEntity(
                    id = ownerId,
                    name = validOwner,
                    role = UserRole.OWNER.name,
                    pinHash = pinHash,
                    permissionsJson = "{}",
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                )
            )
            // Seed standard retail categories so product entry is immediately ready
            listOf("Groceries", "Beverages", "Personal Care", "Household", "Stationery", "General").forEach { cat ->
                db.categoryDao().insert(
                    CategoryEntity(
                        id = UUID.randomUUID().toString(),
                        name = cat,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            }
            auditHelper.recordAudit(
                userId = ownerId,
                eventType = "OWNER_SETUP",
                entityType = "USER",
                entityId = ownerId,
                eventData = "Initial owner setup completed for $validShop",
                nowUtc = now
            )
        }

        securePrefs.saveRecoveryChallenge(validQuestion, recoveryHash)
        securePrefs.saveBackupSecretHash(backupHash)
        securePrefs.resetLoginFailures()

        val session = ActiveSession(
            userId = ownerId,
            userName = validOwner,
            role = UserRole.OWNER
        )
        sessionManager.unlock(session)
        return session
    }

    suspend fun loginWithPin(pin: String, lockoutUntilUtc: Long, currentFailedCount: Int): PinLoginResult {
        val now = System.currentTimeMillis()
        if (lockoutUntilUtc > now) {
            return PinLoginResult.LockedOut(lockoutUntilUtc)
        }
        val activeUsers = db.userDao().getActiveUsersOnce()
        // Check owner and any active employees
        val matched = activeUsers.firstOrNull { user ->
            cryptoManager.verifySecret(pin.toCharArray(), user.pinHash)
        }
        if (matched != null) {
            securePrefs.resetLoginFailures()
            val role = UserRole.valueOf(matched.role)
            val perms = parseEmployeePermissions(matched.permissionsJson)
            db.withTransaction {
                auditHelper.recordAudit(
                    userId = matched.id,
                    eventType = "LOGIN_SUCCESS",
                    entityType = "USER",
                    entityId = matched.id,
                    eventData = "PIN login succeeded (${matched.role})",
                    nowUtc = now
                )
            }
            val session = ActiveSession(
                userId = matched.id,
                userName = matched.name,
                role = role,
                permissions = perms
            )
            sessionManager.unlock(session)
            return PinLoginResult.Success(session)
        }

        val newLockout = securePrefs.recordLoginFailure(now)
        val ownerId = activeUsers.firstOrNull()?.id ?: "UNKNOWN"
        db.withTransaction {
            auditHelper.recordAudit(
                userId = ownerId,
                eventType = "LOGIN_FAILED",
                entityType = "USER",
                entityId = ownerId,
                eventData = "Failed PIN attempt #${currentFailedCount + 1}",
                nowUtc = now
            )
        }
        return if (newLockout > now) {
            PinLoginResult.LockedOut(newLockout)
        } else {
            PinLoginResult.Failed((2 - currentFailedCount).coerceAtLeast(0), 0L)
        }
    }

    suspend fun unlockViaBiometric(): ActiveSession {
        val owner = db.userDao().getOwnerOnce()
            ?: throw IllegalStateException("Owner account not initialized")
        val now = System.currentTimeMillis()
        securePrefs.resetLoginFailures()
        db.withTransaction {
            auditHelper.recordAudit(
                userId = owner.id,
                eventType = "LOGIN_BIOMETRIC",
                entityType = "USER",
                entityId = owner.id,
                eventData = "Biometric login succeeded",
                nowUtc = now
            )
        }
        val session = ActiveSession(
            userId = owner.id,
            userName = owner.name,
            role = UserRole.OWNER
        )
        sessionManager.unlock(session)
        return session
    }

    suspend fun changeOwnerPin(currentPin: String, newPin: String) {
        val session = sessionManager.requireOwner()
        val owner = db.userDao().getById(session.userId)
            ?: throw IllegalStateException("Owner not found")
        require(cryptoManager.verifySecret(currentPin.toCharArray(), owner.pinHash)) {
            "Current PIN is incorrect"
        }
        val validNew = InputValidator.validatePinFormat(newPin)
        val newHash = cryptoManager.hashSecret(validNew.toCharArray())
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.userDao().update(owner.copy(pinHash = newHash, updatedAt = now))
            auditHelper.recordAudit(
                userId = owner.id,
                eventType = "PIN_CHANGED",
                entityType = "USER",
                entityId = owner.id,
                eventData = "Owner PIN changed",
                nowUtc = now
            )
        }
    }

    suspend fun resetPinWithRecovery(recoveryAnswer: String, newPin: String) {
        val challenge = securePrefs.getRecoveryChallenge()
            ?: throw IllegalStateException("Recovery challenge not configured")
        val normalized = recoveryAnswer.trim().lowercase()
        require(cryptoManager.verifySecret(normalized.toCharArray(), challenge.second)) {
            "Recovery answer does not match"
        }
        val validNew = InputValidator.validatePinFormat(newPin)
        val owner = db.userDao().getOwnerOnce()
            ?: throw IllegalStateException("Owner account missing")
        val newHash = cryptoManager.hashSecret(validNew.toCharArray())
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.userDao().update(owner.copy(pinHash = newHash, updatedAt = now))
            auditHelper.recordAudit(
                userId = owner.id,
                eventType = "PIN_RECOVERED",
                entityType = "USER",
                entityId = owner.id,
                eventData = "Owner PIN reset via recovery answer",
                nowUtc = now
            )
        }
        securePrefs.resetLoginFailures()
    }

    suspend fun createEmployee(name: String, pin: String, permissions: EmployeePermissions) {
        val session = sessionManager.requireOwner()
        val validName = InputValidator.requireNonBlank(name, "Employee name")
        val validPin = InputValidator.validatePinFormat(pin)
        val now = System.currentTimeMillis()
        val empId = UUID.randomUUID().toString()
        val permsJson = JSONObject().apply {
            put("canCreateSales", permissions.canCreateSales)
            put("canAddCustomers", permissions.canAddCustomers)
            put("canRecordPayments", permissions.canRecordPayments)
            put("canViewStock", permissions.canViewStock)
            put("canViewCustomerBalances", permissions.canViewCustomerBalances)
        }.toString()

        db.withTransaction {
            db.userDao().insert(
                UserEntity(
                    id = empId,
                    name = validName,
                    role = UserRole.EMPLOYEE.name,
                    pinHash = cryptoManager.hashSecret(validPin.toCharArray()),
                    permissionsJson = permsJson,
                    status = "ACTIVE",
                    createdAt = now,
                    updatedAt = now
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "EMPLOYEE_CREATED",
                entityType = "USER",
                entityId = empId,
                eventData = "Created employee $validName",
                nowUtc = now
            )
        }
    }

    suspend fun updateShopProfile(
        shopName: String,
        shopAddress: String,
        shopPhone: String,
        shopEmail: String,
        invoicePrefix: String,
        timezone: String
    ) {
        val session = sessionManager.requireOwner()
        val validName = InputValidator.requireNonBlank(shopName, "Shop name")
        val validPhone = InputValidator.validatePhone(shopPhone, required = false)
        val validEmail = InputValidator.validateOptionalEmail(shopEmail).orEmpty()
        val validPrefix = InputValidator.requireNonBlank(invoicePrefix, "Invoice prefix").uppercase()
        val now = System.currentTimeMillis()
        db.withTransaction {
            val existing = db.settingsDao().getSettingsOnce()
                ?: AppSettingsEntity(shopName = validName, createdAt = now, updatedAt = now)
            db.settingsDao().upsertSettings(
                existing.copy(
                    shopName = validName,
                    shopAddress = shopAddress.trim(),
                    shopPhone = validPhone,
                    shopEmail = validEmail,
                    invoicePrefix = validPrefix,
                    timezone = timezone.ifBlank { "Asia/Kolkata" },
                    updatedAt = now
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "SETTINGS_UPDATED",
                entityType = "APP_SETTINGS",
                entityId = "default",
                eventData = "Updated shop profile ($validName)",
                nowUtc = now
            )
        }
    }

    suspend fun updateTaxAndPolicies(
        taxConfig: TaxConfig,
        policyConfig: ShopPolicyConfig,
        backupConfig: BackupConfig
    ) {
        val session = sessionManager.requireOwner()
        val now = System.currentTimeMillis()
        val taxJson = JSONObject().apply {
            put("enabled", taxConfig.enabled)
            put("defaultRateBps", taxConfig.defaultRateBps.coerceIn(0, 5000))
            put("label", taxConfig.label.ifBlank { "GST" })
        }.toString()
        val policyJson = JSONObject().apply {
            put("allowNegativeStock", policyConfig.allowNegativeStock)
            put("overpaymentPolicy", policyConfig.overpaymentPolicy.name)
            put("defaultPaymentMethod", policyConfig.defaultPaymentMethod.name)
            put("theme", policyConfig.themeMode)
        }.toString()
        val backupJson = JSONObject().apply {
            put("dailyEnabled", backupConfig.dailyEnabled)
            put("keepDaily", backupConfig.keepDaily.coerceIn(1, 30))
            put("keepWeekly", backupConfig.keepWeekly.coerceIn(1, 12))
            put("keepMonthly", backupConfig.keepMonthly.coerceIn(1, 12))
        }.toString()

        db.withTransaction {
            val existing = db.settingsDao().getSettingsOnce()
                ?: AppSettingsEntity(shopName = "My Shop", createdAt = now, updatedAt = now)
            db.settingsDao().upsertSettings(
                existing.copy(
                    taxConfiguration = taxJson,
                    securityConfiguration = policyJson,
                    backupConfiguration = backupJson,
                    updatedAt = now
                )
            )
            auditHelper.recordAudit(
                userId = session.userId,
                eventType = "POLICY_UPDATED",
                entityType = "APP_SETTINGS",
                entityId = "default",
                eventData = "Tax enabled=${taxConfig.enabled}, negativeStock=${policyConfig.allowNegativeStock}, overpayment=${policyConfig.overpaymentPolicy}",
                nowUtc = now
            )
        }
    }

    suspend fun verifyAuditIntegrity(): AuditVerificationResult {
        val logs = db.auditDao().getAllChronologicalOnce()
        val result = AccountingEngine.verifyAuditChain(logs, cryptoManager)
        if (!result.isValid) {
            val session = sessionManager.session.value
            val userId = session?.userId ?: "SYSTEM"
            // Record an incident event without overwriting existing suspicious records
            try {
                db.withTransaction {
                    auditHelper.recordAudit(
                        userId = userId,
                        eventType = "AUDIT_INTEGRITY_FAILURE",
                        entityType = "AUDIT_LOG",
                        entityId = result.brokenSequenceNumber?.toString() ?: "UNKNOWN",
                        eventData = result.failureReason ?: "Audit verification failed"
                    )
                }
            } catch (_: Exception) {
                // Preserve existing DB state
            }
        }
        return result
    }

    fun parseTaxConfig(settings: AppSettingsEntity?): TaxConfig {
        if (settings == null) return TaxConfig()
        return try {
            val obj = JSONObject(settings.taxConfiguration)
            TaxConfig(
                enabled = obj.optBoolean("enabled", false),
                defaultRateBps = obj.optInt("defaultRateBps", 0),
                label = obj.optString("label", "GST")
            )
        } catch (_: Exception) {
            TaxConfig()
        }
    }

    fun parseShopPolicyConfig(settings: AppSettingsEntity?): ShopPolicyConfig {
        if (settings == null) return ShopPolicyConfig()
        return try {
            val obj = JSONObject(settings.securityConfiguration)
            ShopPolicyConfig(
                allowNegativeStock = obj.optBoolean("allowNegativeStock", false),
                overpaymentPolicy = runCatching {
                    OverpaymentPolicy.valueOf(obj.optString("overpaymentPolicy", "CREDIT_ADVANCE"))
                }.getOrDefault(OverpaymentPolicy.CREDIT_ADVANCE),
                defaultPaymentMethod = runCatching {
                    PaymentMethod.valueOf(obj.optString("defaultPaymentMethod", "CASH"))
                }.getOrDefault(PaymentMethod.CASH),
                themeMode = obj.optString("theme", "SYSTEM")
            )
        } catch (_: Exception) {
            ShopPolicyConfig()
        }
    }

    fun parseBackupConfig(settings: AppSettingsEntity?): BackupConfig {
        if (settings == null) return BackupConfig()
        return try {
            val obj = JSONObject(settings.backupConfiguration)
            BackupConfig(
                dailyEnabled = obj.optBoolean("dailyEnabled", true),
                keepDaily = obj.optInt("keepDaily", 7),
                keepWeekly = obj.optInt("keepWeekly", 4),
                keepMonthly = obj.optInt("keepMonthly", 3)
            )
        } catch (_: Exception) {
            BackupConfig()
        }
    }

    private fun parseEmployeePermissions(json: String): EmployeePermissions {
        return try {
            val obj = JSONObject(json)
            EmployeePermissions(
                canCreateSales = obj.optBoolean("canCreateSales", true),
                canAddCustomers = obj.optBoolean("canAddCustomers", true),
                canRecordPayments = obj.optBoolean("canRecordPayments", true),
                canViewStock = obj.optBoolean("canViewStock", true),
                canViewCustomerBalances = obj.optBoolean("canViewCustomerBalances", true)
            )
        } catch (_: Exception) {
            EmployeePermissions()
        }
    }
}
