package org.amnezia.awg.lock

/**
 * Блокировка после неудачных попыток ввода PIN: 5 ошибок → пауза 30 секунд,
 * затем 1 минута, затем 5 минут. Счётчик пауз сбрасывается только при выходе из аккаунта.
 */
object PinLockout {
    const val MAX_ATTEMPTS = 5
    private val DELAYS_MS = longArrayOf(30_000L, 60_000L, 300_000L)

    data class State(
        val failedAttempts: Int = 0,
        val lockoutCount: Int = 0,
        val lockedUntil: Long = 0L
    ) {
        fun isLocked(now: Long): Boolean = now < lockedUntil

        fun remainingMs(now: Long): Long = (lockedUntil - now).coerceAtLeast(0L)

        fun attemptsLeft(): Int = (MAX_ATTEMPTS - failedAttempts).coerceAtLeast(0)

        fun registerFailure(now: Long): State {
            val failed = failedAttempts + 1
            if (failed < MAX_ATTEMPTS) return copy(failedAttempts = failed)
            val count = lockoutCount + 1
            return State(failedAttempts = 0, lockoutCount = count, lockedUntil = now + delayMs(count))
        }

        fun registerSuccess(): State = State(failedAttempts = 0, lockoutCount = lockoutCount, lockedUntil = 0L)
    }

    fun delayMs(lockoutCount: Int): Long = DELAYS_MS[(lockoutCount - 1).coerceIn(0, DELAYS_MS.size - 1)]
}
