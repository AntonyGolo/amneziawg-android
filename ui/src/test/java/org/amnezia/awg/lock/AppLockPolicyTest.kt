package org.amnezia.awg.lock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockPolicyTest {
    private val now = 10_000_000L

    @Test
    fun locksOnColdStartOnlyWithSession() {
        assertTrue(AppLockPolicy.shouldLockOnProcessStart(hasSession = true))
        assertFalse(AppLockPolicy.shouldLockOnProcessStart(hasSession = false))
    }

    @Test
    fun doesNotLockWithoutTimeout() {
        assertFalse(AppLockPolicy.shouldLockOnForeground(true, now, backgroundedAt = now - 60_000L))
        assertFalse(AppLockPolicy.shouldLockOnForeground(true, now, backgroundedAt = now - 299_999L))
    }

    @Test
    fun locksAfterDefaultTimeout() {
        assertTrue(AppLockPolicy.shouldLockOnForeground(true, now, backgroundedAt = now - 300_000L))
        assertTrue(AppLockPolicy.shouldLockOnForeground(true, now, backgroundedAt = now - 600_000L))
    }

    @Test
    fun doesNotLockWithoutBackgroundMarkOrSession() {
        assertFalse(AppLockPolicy.shouldLockOnForeground(true, now, backgroundedAt = null))
        assertFalse(AppLockPolicy.shouldLockOnForeground(false, now, backgroundedAt = now - 600_000L))
    }

    @Test
    fun respectsCustomTimeoutAndClockJumpBack() {
        assertTrue(AppLockPolicy.shouldLockOnForeground(true, now, now - 10_000L, timeoutMs = 5_000L))
        assertTrue(AppLockPolicy.shouldLockOnForeground(true, now, now + 60_000L))
    }
}
