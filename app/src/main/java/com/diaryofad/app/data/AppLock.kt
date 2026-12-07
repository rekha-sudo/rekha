package com.diaryofad.app.data

import android.content.Context
import android.util.Base64
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Two secrets. The app password unlocks the app. The master password guards the lock itself:
 * it is required to enable or disable the lock, and it is the only way to reset the app password.
 * Neither is stored; only salted PBKDF2 hashes are.
 */
class AppLock(context: Context, private val clock: () -> Long = System::currentTimeMillis) {
    sealed interface Result {
        data object Ok : Result
        data class Wrong(val attemptsLeft: Int) : Result
        data class LockedOut(val seconds: Long) : Result
        data object TooShort : Result
        data object NotSet : Result
    }

    private val prefs = context.getSharedPreferences("diary_lock", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.contains(APP) && prefs.getBoolean("enabled", false))
    val enabled: StateFlow<Boolean> = _enabled
    val hasMaster: Boolean get() = prefs.contains(MASTER)

    /** One-time setup. The master password cannot be changed afterwards. */
    fun createMaster(pw: String): Result {
        if (hasMaster) return Result.NotSet
        if (pw.length < MASTER_MIN) return Result.TooShort
        prefs.edit { putString(MASTER, hash(pw)) }
        return Result.Ok
    }

    fun checkMaster(pw: String): Result = check(MASTER, pw)

    fun enable(master: String, newAppPassword: String): Result = withMaster(master) {
        if (newAppPassword.length < APP_MIN) return@withMaster Result.TooShort
        prefs.edit { putString(APP, hash(newAppPassword)); putBoolean("enabled", true) }
        _enabled.value = true
        Result.Ok
    }

    fun disable(master: String): Result = withMaster(master) {
        prefs.edit { putBoolean("enabled", false) }
        _enabled.value = false
        Result.Ok
    }

    /** Change or reset the app password; only possible with the master password. */
    fun resetAppPassword(master: String, newAppPassword: String): Result = withMaster(master) {
        if (newAppPassword.length < APP_MIN) return@withMaster Result.TooShort
        prefs.edit { putString(APP, hash(newAppPassword)) }
        Result.Ok
    }

    fun unlock(pw: String): Result = check(APP, pw)

    private inline fun withMaster(master: String, block: () -> Result): Result {
        if (!hasMaster) return Result.NotSet
        val r = check(MASTER, master)
        return if (r is Result.Ok) block() else r
    }

    private fun check(key: String, pw: String): Result {
        val stored = prefs.getString(key, null) ?: return Result.NotSet
        val now = clock()
        val until = prefs.getLong("until_$key", 0)
        if (until > now) return Result.LockedOut((until - now + 999) / 1000)
        if (verify(pw, stored)) {
            prefs.edit { putInt("fails_$key", 0); putLong("until_$key", 0) }
            return Result.Ok
        }
        val fails = prefs.getInt("fails_$key", 0) + 1
        if (fails % MAX_TRIES == 0) {
            val wait = (30_000L shl ((fails / MAX_TRIES) - 1).coerceAtMost(5)).coerceAtMost(15 * 60_000L)
            prefs.edit { putInt("fails_$key", fails); putLong("until_$key", now + wait) }
            return Result.LockedOut(wait / 1000)
        }
        prefs.edit { putInt("fails_$key", fails) }
        return Result.Wrong(MAX_TRIES - fails % MAX_TRIES)
    }

    private fun derive(pw: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(pw.toCharArray(), salt, ITERATIONS, 256)).encoded

    private fun hash(pw: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return Base64.encodeToString(salt, Base64.NO_WRAP) + ":" + Base64.encodeToString(derive(pw, salt), Base64.NO_WRAP)
    }

    private fun verify(pw: String, stored: String): Boolean {
        val (s, h) = stored.split(':')
        val expected = Base64.decode(h, Base64.NO_WRAP)
        return MessageDigest.isEqual(derive(pw, Base64.decode(s, Base64.NO_WRAP)), expected)
    }

    companion object {
        private const val MASTER = "master"
        private const val APP = "app"
        const val MASTER_MIN = 6
        const val APP_MIN = 4
        private const val MAX_TRIES = 5
        private const val ITERATIONS = 120_000
    }
}
