package org.amnezia.awg.lock

import android.content.Context
import org.amnezia.awg.util.GoloAiAccount

/**
 * Состояние блокировки приложения в пределах процесса.
 * При холодном старте блокируемся всегда, если сессия есть; в фоне — по таймауту.
 */
object AppLock {
    @Volatile
    private var locked = false
    private var backgroundedAt: Long? = null

    fun onProcessStart(context: Context) {
        locked = AppLockPolicy.shouldLockOnProcessStart(hasSession(context))
        backgroundedAt = null
    }

    fun isLocked(): Boolean = locked

    /** Явная блокировка кнопкой «Заблокировать приложение». */
    fun lock(context: Context) {
        if (hasSession(context)) locked = true
    }

    fun onBackground(context: Context, now: Long = System.currentTimeMillis()) {
        backgroundedAt = if (hasSession(context) && !locked) now else null
    }

    fun onForeground(context: Context, now: Long = System.currentTimeMillis()) {
        val backgrounded = backgroundedAt
        backgroundedAt = null
        if (AppLockPolicy.shouldLockOnForeground(hasSession(context), now, backgrounded)) locked = true
    }

    fun unlock() {
        locked = false
        backgroundedAt = null
    }

    /** Полный сброс, в том числе при выходе из аккаунта. */
    fun reset() {
        locked = false
        backgroundedAt = null
    }

    private fun hasSession(context: Context): Boolean =
        !GoloAiAccount.getToken(context).isNullOrEmpty()
}
