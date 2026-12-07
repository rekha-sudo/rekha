package com.diaryofad.app.sync

import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest

sealed interface TokenResult {
    data class Token(val value: String) : TokenResult
    data class NeedsConsent(val pendingIntent: PendingIntent) : TokenResult
    data class Failure(val error: Throwable) : TokenResult
}

/**
 * Google sign-in without Firebase: Google Play services matches this app by package name and
 * signing SHA-1 against an Android OAuth client in Google Cloud and hands back a Drive token.
 */
class AuthManager(private val context: Context) {
    private val client get() = Identity.getAuthorizationClient(context)

    private val request: AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_APPDATA_SCOPE))).build()

    suspend fun authorize(): TokenResult = try {
        val result: AuthorizationResult = client.authorize(request).await()
        val pending = result.pendingIntent
        when {
            result.hasResolution() && pending != null -> TokenResult.NeedsConsent(pending)
            result.accessToken != null -> TokenResult.Token(result.accessToken!!)
            else -> TokenResult.Failure(IllegalStateException("No access token returned"))
        }
    } catch (t: Throwable) {
        TokenResult.Failure(t)
    }

    fun tokenFromIntent(data: android.content.Intent?): String? = try {
        client.getAuthorizationResultFromIntent(data).accessToken
    } catch (_: Throwable) {
        null
    }

    suspend fun accessToken(): String = when (val r = authorize()) {
        is TokenResult.Token -> r.value
        is TokenResult.NeedsConsent -> throw NeedsSignInException()
        is TokenResult.Failure -> throw r.error
    }

    suspend fun invalidate(token: String) = withContext(Dispatchers.IO) {
        runCatching { GoogleAuthUtil.clearToken(context, token) }
    }

    /** Values to paste into the Google Cloud Android OAuth client. */
    fun signingSha1(): String? = fingerprint("SHA-1")
    fun signingSha256(): String? = fingerprint("SHA-256")

    @Suppress("DEPRECATION")
    private fun fingerprint(algo: String): String? = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val sig = info.signingInfo?.apkContentsSigners?.firstOrNull() ?: return null
        MessageDigest.getInstance(algo).digest(sig.toByteArray())
            .joinToString(":") { "%02X".format(it) }
    }.getOrNull()

    companion object {
        const val DRIVE_APPDATA_SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    }
}
