package org.amnezia.awg.lock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinHasherTest {
    private val iterations = 1_000

    @Test
    fun verifiesCorrectPin() {
        val salt = PinHasher.newSalt()
        val hash = PinHasher.hash("2583", salt, iterations)
        assertTrue(PinHasher.verify("2583", salt, hash, iterations))
    }

    @Test
    fun rejectsWrongPin() {
        val salt = PinHasher.newSalt()
        val hash = PinHasher.hash("2583", salt, iterations)
        assertFalse(PinHasher.verify("2584", salt, hash, iterations))
        assertFalse(PinHasher.verify("", salt, hash, iterations))
    }

    @Test
    fun samePinWithDifferentSaltGivesDifferentHash() {
        val first = PinHasher.hash("2583", PinHasher.newSalt(), iterations)
        val second = PinHasher.hash("2583", PinHasher.newSalt(), iterations)
        assertNotEquals(first.toList(), second.toList())
    }

    @Test
    fun hashIsDeterministicForSameSalt() {
        val salt = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)
        val first = PinHasher.hash("5038", salt, iterations)
        val second = PinHasher.hash("5038", salt, iterations)
        assertTrue(first.contentEquals(second))
        assertTrue(first.size * 8 == PinHasher.KEY_BITS)
    }

    @Test
    fun defaultAlgorithmHashesAndVerifies() {
        val salt = PinHasher.newSalt()
        val hash = PinHasher.hash("194753", salt)
        assertTrue(PinHasher.verify("194753", salt, hash))
        assertFalse(PinHasher.verify("194754", salt, hash))
    }
}
