package org.amnezia.awg.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinLockoutTest {
    private val now = 1_000_000L

    @Test
    fun countsAttemptsBeforeLockout() {
        var state = PinLockout.State()
        for (attempt in 1 until PinLockout.MAX_ATTEMPTS) {
            state = state.registerFailure(now)
            assertEquals(attempt, state.failedAttempts)
            assertEquals(PinLockout.MAX_ATTEMPTS - attempt, state.attemptsLeft())
            assertFalse(state.isLocked(now))
        }
    }

    @Test
    fun fifthFailureLocksForThirtySeconds() {
        val state = failures(PinLockout.MAX_ATTEMPTS)
        assertEquals(1, state.lockoutCount)
        assertEquals(0, state.failedAttempts)
        assertTrue(state.isLocked(now))
        assertEquals(30_000L, state.remainingMs(now))
        assertFalse(state.isLocked(now + 30_000L))
    }

    @Test
    fun delaysGrowAndAreCapped() {
        assertEquals(30_000L, PinLockout.delayMs(1))
        assertEquals(60_000L, PinLockout.delayMs(2))
        assertEquals(300_000L, PinLockout.delayMs(3))
        assertEquals(300_000L, PinLockout.delayMs(4))

        var state = failures(PinLockout.MAX_ATTEMPTS)
        var time = now + 30_000L
        state = failures(state, PinLockout.MAX_ATTEMPTS, time)
        assertTrue(state.isLocked(time))
        assertEquals(60_000L, state.remainingMs(time))

        time += 60_000L
        state = failures(state, PinLockout.MAX_ATTEMPTS, time)
        assertEquals(300_000L, state.remainingMs(time))
    }

    @Test
    fun successResetsAttemptsButKeepsEscalation() {
        val state = failures(PinLockout.MAX_ATTEMPTS)
        val afterSuccess = state.registerSuccess()
        assertEquals(0, afterSuccess.failedAttempts)
        assertEquals(1, afterSuccess.lockoutCount)
        assertFalse(afterSuccess.isLocked(now))
    }

    @Test
    fun failureDuringLockoutExtendsOnlyAfterUnlock() {
        var state = failures(PinLockout.MAX_ATTEMPTS)
        val locked = state
        assertTrue(locked.isLocked(now + 29_000L))
        // Попытки внутри паузы не должны её продлевать: проверка выполняется до регистрации ошибки.
        val later = now + 30_000L
        state = state.registerFailure(later)
        assertEquals(1, state.failedAttempts)
        assertFalse(state.isLocked(later))
    }

    private fun failures(count: Int, start: Long = now): PinLockout.State =
        failures(PinLockout.State(), count, start)

    private fun failures(initial: PinLockout.State, count: Int, start: Long): PinLockout.State {
        var state = initial
        repeat(count) { state = state.registerFailure(start) }
        return state
    }
}
