package com.example.data.integration

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.example.core.security.SecurePreferences
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class OAuthStepResult {
    data class Authorized(val email: String, val accessToken: String) : OAuthStepResult()
    data class NeedsUserConsent(val pendingIntent: PendingIntent) : OAuthStepResult()
    data class Failed(val message: String) : OAuthStepResult()
}

/**
 * Google OAuth 2.0 integration using Google Play Services AuthorizationClient.
 * Contains zero hardcoded secrets, zero service account keys, and stores tokens
 * encrypted via Android Keystore in SecurePreferences.
 */
class GoogleAuthManager(
    private val context: Context,
    private val securePrefs: SecurePreferences,
    private val driveApi: GoogleDriveApi
) {
    companion object {
        const val SCOPE_SHEETS = "https://www.googleapis.com/auth/spreadsheets"
        const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
        const val SCOPE_EMAIL = "https://www.googleapis.com/auth/userinfo.email"
    }

    suspend fun requestAuthorization(): OAuthStepResult {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(
                    listOf(
                        Scope(SCOPE_SHEETS),
                        Scope(SCOPE_DRIVE_FILE),
                        Scope(SCOPE_EMAIL)
                    )
                )
                .build()

            val result = authorizeSuspending(request)
            handleAuthorizationResult(result)
        } catch (e: Exception) {
            OAuthStepResult.Failed(
                e.localizedMessage ?: "Google OAuth unavailable on this device. Configure OAuth client in Google Cloud Console."
            )
        }
    }

    suspend fun handleActivityResultIntent(data: Intent?): OAuthStepResult {
        if (data == null) return OAuthStepResult.Failed("Authorization canceled")
        return try {
            val result = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
            handleAuthorizationResult(result)
        } catch (e: Exception) {
            OAuthStepResult.Failed(e.localizedMessage ?: "Failed to complete Google sign-in")
        }
    }

    private suspend fun handleAuthorizationResult(result: AuthorizationResult): OAuthStepResult {
        if (result.hasResolution()) {
            val pendingIntent = result.pendingIntent
                ?: return OAuthStepResult.Failed("Missing consent PendingIntent")
            return OAuthStepResult.NeedsUserConsent(pendingIntent)
        }
        val token = result.accessToken
            ?: return OAuthStepResult.Failed("No access token returned by Google")
        val email = resolveEmail(token)
        // Standard OAuth2 access token TTL ~55 minutes
        val expiryUtc = System.currentTimeMillis() + 55 * 60_000L
        securePrefs.saveGoogleAuthToken(email, token, expiryUtc)
        return OAuthStepResult.Authorized(email, token)
    }

    private suspend fun resolveEmail(accessToken: String): String {
        return try {
            val resp = driveApi.getUserInfo("Bearer $accessToken")
            resp.body()?.email ?: "Connected Google Account"
        } catch (_: Exception) {
            "Connected Google Account"
        }
    }

    private suspend fun authorizeSuspending(request: AuthorizationRequest): AuthorizationResult =
        suspendCancellableCoroutine { cont ->
            Identity.getAuthorizationClient(context)
                .authorize(request)
                .addOnSuccessListener { result -> cont.resume(result) }
                .addOnFailureListener { ex -> cont.resumeWithException(ex) }
        }

    suspend fun getValidAccessTokenOrNull(): String? {
        val cached = securePrefs.getGoogleAccessToken()
        if (!cached.isNullOrBlank()) return cached
        // Try silent refresh if user previously authorized
        return when (val step = requestAuthorization()) {
            is OAuthStepResult.Authorized -> step.accessToken
            else -> null
        }
    }

    suspend fun disconnectAccount() {
        securePrefs.clearGoogleAuth()
    }
}
