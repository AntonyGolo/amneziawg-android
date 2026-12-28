package org.amnezia.awg.lock

/** Когда приложение требует повторного подтверждения личности. */
object AppLockPolicy {
    const val BACKGROUND_TIMEOUT_MS = 5 * 60 * 1000L

    fun shouldLockOnProcessStart(hasSession: Boolean): Boolean = hasSession

    fun shouldLockOnForeground(
        hasSession: Boolean,
        now: Long,
        backgroundedAt: Long?,
        timeoutMs: Long = BACKGROUND_TIMEOUT_MS
    ): Boolean {
        if (!hasSession || backgroundedAt == null) return false
        val elapsed = now - backgroundedAt
        return elapsed >= timeoutMs || elapsed < 0
    }
}
