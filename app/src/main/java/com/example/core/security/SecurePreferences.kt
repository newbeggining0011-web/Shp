package com.example.core.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.securityDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "shop_security_prefs"
)

/**
 * Manages wrapped database key material, OAuth token storage (sealed via Keystore),
 * login rate limiting, biometric preference, auto-lock state, and screen privacy.
 */
class SecurePreferences(
    private val context: Context,
    private val cryptoManager: CryptoManager
) {
    companion object {
        private val KEY_WRAPPED_DB_PASSPHRASE = stringPreferencesKey("wrapped_db_passphrase")
        private val KEY_FAILED_ATTEMPTS = intPreferencesKey("failed_pin_attempts")
        private val KEY_LOCKOUT_UNTIL_UTC = longPreferencesKey("lockout_until_utc")
        private val KEY_BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        private val KEY_AUTO_LOCK_SECONDS = intPreferencesKey("auto_lock_seconds")
        private val KEY_OBSCURE_RECENTS = booleanPreferencesKey("obscure_recents")
        private val KEY_RECOVERY_QUESTION = stringPreferencesKey("recovery_question")
        private val KEY_RECOVERY_ANSWER_HASH = stringPreferencesKey("recovery_answer_hash")
        private val KEY_WRAPPED_GOOGLE_TOKEN = stringPreferencesKey("wrapped_google_token")
        private val KEY_GOOGLE_EMAIL = stringPreferencesKey("google_account_email")
        private val KEY_GOOGLE_TOKEN_EXPIRY = longPreferencesKey("google_token_expiry_utc")
        private val KEY_BACKUP_SECRET_HASH = stringPreferencesKey("backup_secret_hash")
    }

    val biometricEnabled: Flow<Boolean> = context.securityDataStore.data.map {
        it[KEY_BIOMETRIC_ENABLED] ?: false
    }

    val autoLockSeconds: Flow<Int> = context.securityDataStore.data.map {
        it[KEY_AUTO_LOCK_SECONDS] ?: 300
    }

    val obscureRecents: Flow<Boolean> = context.securityDataStore.data.map {
        it[KEY_OBSCURE_RECENTS] ?: false
    }

    val googleAccountEmail: Flow<String?> = context.securityDataStore.data.map {
        it[KEY_GOOGLE_EMAIL]
    }

    val failedAttempts: Flow<Int> = context.securityDataStore.data.map {
        it[KEY_FAILED_ATTEMPTS] ?: 0
    }

    val lockoutUntilUtc: Flow<Long> = context.securityDataStore.data.map {
        it[KEY_LOCKOUT_UNTIL_UTC] ?: 0L
    }

    suspend fun getOrCreateDbPassphrase(): ByteArray {
        val prefs = context.securityDataStore.data.first()
        val existing = prefs[KEY_WRAPPED_DB_PASSPHRASE]
        if (!existing.isNullOrBlank()) {
            return try {
                cryptoManager.unsealWithKeystore(existing)
            } catch (_: Exception) {
                // Only reached if keystore was wiped externally
                createAndStorePassphrase()
            }
        }
        return createAndStorePassphrase()
    }

    private suspend fun createAndStorePassphrase(): ByteArray {
        val raw = cryptoManager.generateRandomBytes(32)
        val sealed = cryptoManager.sealWithKeystore(raw)
        context.securityDataStore.edit { prefs ->
            prefs[KEY_WRAPPED_DB_PASSPHRASE] = sealed
        }
        return raw
    }

    suspend fun recordLoginFailure(nowUtc: Long = System.currentTimeMillis()): Long {
        var lockoutUntil = 0L
        context.securityDataStore.edit { prefs ->
            val count = (prefs[KEY_FAILED_ATTEMPTS] ?: 0) + 1
            prefs[KEY_FAILED_ATTEMPTS] = count
            // Progressive lockout after 3 failed attempts: 15s, 30s, 60s, 120s, max 15m
            if (count >= 3) {
                val exponent = (count - 3).coerceAtMost(6)
                val delayMs = (15_000L shl exponent).coerceAtMost(900_000L)
                lockoutUntil = nowUtc + delayMs
                prefs[KEY_LOCKOUT_UNTIL_UTC] = lockoutUntil
            }
        }
        return lockoutUntil
    }

    suspend fun resetLoginFailures() {
        context.securityDataStore.edit { prefs ->
            prefs[KEY_FAILED_ATTEMPTS] = 0
            prefs[KEY_LOCKOUT_UNTIL_UTC] = 0L
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.securityDataStore.edit { it[KEY_BIOMETRIC_ENABLED] = enabled }
    }

    suspend fun setAutoLockSeconds(seconds: Int) {
        context.securityDataStore.edit { it[KEY_AUTO_LOCK_SECONDS] = seconds.coerceAtLeast(30) }
    }

    suspend fun setObscureRecents(obscure: Boolean) {
        context.securityDataStore.edit { it[KEY_OBSCURE_RECENTS] = obscure }
    }

    suspend fun saveRecoveryChallenge(question: String, answerHash: String) {
        context.securityDataStore.edit {
            it[KEY_RECOVERY_QUESTION] = question
            it[KEY_RECOVERY_ANSWER_HASH] = answerHash
        }
    }

    suspend fun getRecoveryChallenge(): Pair<String, String>? {
        val prefs = context.securityDataStore.data.first()
        val q = prefs[KEY_RECOVERY_QUESTION]
        val h = prefs[KEY_RECOVERY_ANSWER_HASH]
        return if (!q.isNullOrBlank() && !h.isNullOrBlank()) q to h else null
    }

    suspend fun saveGoogleAuthToken(email: String, accessToken: String, expiresAtUtc: Long) {
        val sealed = cryptoManager.sealWithKeystore(accessToken.toByteArray(Charsets.UTF_8))
        context.securityDataStore.edit { prefs ->
            prefs[KEY_GOOGLE_EMAIL] = email
            prefs[KEY_WRAPPED_GOOGLE_TOKEN] = sealed
            prefs[KEY_GOOGLE_TOKEN_EXPIRY] = expiresAtUtc
        }
    }

    suspend fun getGoogleAccessToken(): String? {
        val prefs = context.securityDataStore.data.first()
        val sealed = prefs[KEY_WRAPPED_GOOGLE_TOKEN] ?: return null
        val expiry = prefs[KEY_GOOGLE_TOKEN_EXPIRY] ?: 0L
        if (expiry > 0L && System.currentTimeMillis() > expiry) return null
        return try {
            String(cryptoManager.unsealWithKeystore(sealed), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun clearGoogleAuth() {
        context.securityDataStore.edit { prefs ->
            prefs.remove(KEY_GOOGLE_EMAIL)
            prefs.remove(KEY_WRAPPED_GOOGLE_TOKEN)
            prefs.remove(KEY_GOOGLE_TOKEN_EXPIRY)
        }
    }

    suspend fun saveBackupSecretHash(hash: String) {
        context.securityDataStore.edit { it[KEY_BACKUP_SECRET_HASH] = hash }
    }

    suspend fun getBackupSecretHash(): String? =
        context.securityDataStore.data.first()[KEY_BACKUP_SECRET_HASH]
}
