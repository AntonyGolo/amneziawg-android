package org.amnezia.awg.lock

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import android.util.Base64

/**
 * Шифрованное хранилище PIN-хеша, соли и состояния блокировки.
 * Открытый PIN никуда не сохраняется и не логируется.
 */
object AppLockStore {
    private const val SECURE_PREFS = "goloai_app_lock_secure"
    private const val FALLBACK_PREFS = "goloai_app_lock"
    private const val KEY_SALT = "pin_salt"
    private const val KEY_HASH = "pin_hash"
    private const val KEY_ITERATIONS = "pin_iterations"
    private const val KEY_ALGORITHM = "pin_algorithm"
    private const val KEY_PIN_LENGTH = "pin_length"
    private const val KEY_FAILED = "failed_attempts"
    private const val KEY_LOCKOUTS = "lockout_count"
    private const val KEY_LOCKED_UNTIL = "locked_until"

    private var cached: SharedPreferences? = null

    sealed class PinCheckResult {
        object Success : PinCheckResult()
        data class Wrong(val attemptsLeft: Int) : PinCheckResult()
        data class Locked(val remainingMs: Long) : PinCheckResult()
        object NotSet : PinCheckResult()
    }

    private fun prefs(context: Context): SharedPreferences {
        val app = context.applicationContext
        cached?.let { return it }
        val store = try {
            val masterKey = MasterKey.Builder(app)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                app,
                SECURE_PREFS,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Throwable) {
            app.getSharedPreferences(FALLBACK_PREFS, Context.MODE_PRIVATE)
        }
        cached = store
        return store
    }

    fun hasPin(context: Context): Boolean = prefs(context).contains(KEY_HASH)

    /** Длина сохранённого PIN (4–6) или 0, если она неизвестна (PIN задан до появления поля). */
    fun getPinLength(context: Context): Int = prefs(context).getInt(KEY_PIN_LENGTH, 0)

    /** Сохраняет PIN только в виде соли и PBKDF2-хеша. Возвращает false, если PIN не проходит правила. */
    fun setPin(context: Context, pin: String): Boolean {
        if (PinPolicy.validate(pin) != null) return false
        val salt = PinHasher.newSalt()
        val hash = PinHasher.hash(pin, salt)
        prefs(context).edit()
            .putString(KEY_SALT, Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString(KEY_HASH, Base64.encodeToString(hash, Base64.NO_WRAP))
            .putInt(KEY_ITERATIONS, PinHasher.ITERATIONS)
            .putString(KEY_ALGORITHM, PinHasher.DEFAULT_ALGORITHM)
            .putInt(KEY_PIN_LENGTH, pin.length)
            .putInt(KEY_FAILED, 0)
            .putInt(KEY_LOCKOUTS, 0)
            .putLong(KEY_LOCKED_UNTIL, 0L)
            .apply()
        return true
    }

    fun verifyPin(context: Context, pin: String, now: Long = System.currentTimeMillis()): PinCheckResult {
        val prefs = prefs(context)
        val saltText = prefs.getString(KEY_SALT, null)
        val hashText = prefs.getString(KEY_HASH, null)
        if (saltText == null || hashText == null) return PinCheckResult.NotSet
        val state = lockoutState(context)
        if (state.isLocked(now)) return PinCheckResult.Locked(state.remainingMs(now))

        val salt = runCatching { Base64.decode(saltText, Base64.NO_WRAP) }.getOrNull()
        val expected = runCatching { Base64.decode(hashText, Base64.NO_WRAP) }.getOrNull()
        if (salt == null || expected == null) return PinCheckResult.NotSet
        val iterations = prefs.getInt(KEY_ITERATIONS, PinHasher.ITERATIONS)
        val algorithm = prefs.getString(KEY_ALGORITHM, PinHasher.DEFAULT_ALGORITHM) ?: PinHasher.DEFAULT_ALGORITHM

        val matches = PinHasher.verify(pin, salt, expected, iterations, algorithm)
        if (matches) {
            saveLockoutState(context, state.registerSuccess())
            if (!prefs.contains(KEY_PIN_LENGTH)) {
                prefs.edit().putInt(KEY_PIN_LENGTH, pin.length).apply()
            }
            return PinCheckResult.Success
        }
        val next = state.registerFailure(now)
        saveLockoutState(context, next)
        return if (next.isLocked(now)) {
            PinCheckResult.Locked(next.remainingMs(now))
        } else {
            PinCheckResult.Wrong(next.attemptsLeft())
        }
    }

    fun lockoutState(context: Context): PinLockout.State {
        val prefs = prefs(context)
        return PinLockout.State(
            failedAttempts = prefs.getInt(KEY_FAILED, 0),
            lockoutCount = prefs.getInt(KEY_LOCKOUTS, 0),
            lockedUntil = prefs.getLong(KEY_LOCKED_UNTIL, 0L)
        )
    }

    private fun saveLockoutState(context: Context, state: PinLockout.State) {
        prefs(context).edit()
            .putInt(KEY_FAILED, state.failedAttempts)
            .putInt(KEY_LOCKOUTS, state.lockoutCount)
            .putLong(KEY_LOCKED_UNTIL, state.lockedUntil)
            .apply()
    }

    /** Вызывается при выходе из аккаунта: PIN и состояние блокировки очищаются. */
    fun clear(context: Context) {
        prefs(context).edit().clear().apply()
    }
}
