package org.amnezia.awg.lock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinPolicyTest {
    @Test
    fun acceptsValidPins() {
        assertNull(PinPolicy.validate("2583"))
        assertNull(PinPolicy.validate("194753"))
        assertNull(PinPolicy.validate("5038"))
    }

    @Test
    fun rejectsWrongLength() {
        assertEquals(PinPolicy.Problem.TOO_SHORT, PinPolicy.validate(""))
        assertEquals(PinPolicy.Problem.TOO_SHORT, PinPolicy.validate("123"))
        assertEquals(PinPolicy.Problem.TOO_LONG, PinPolicy.validate("1538472"))
    }

    @Test
    fun rejectsNonDigits() {
        assertEquals(PinPolicy.Problem.NOT_DIGITS, PinPolicy.validate("12a4"))
        assertEquals(PinPolicy.Problem.NOT_DIGITS, PinPolicy.validate("12 45"))
    }

    @Test
    fun rejectsObviousCombinations() {
        assertTrue(PinPolicy.isTooSimple("1234"))
        assertTrue(PinPolicy.isTooSimple("0000"))
        assertTrue(PinPolicy.isTooSimple("999999"))
        assertTrue(PinPolicy.isTooSimple("4321"))
        assertTrue(PinPolicy.isTooSimple("123456"))
        assertTrue(PinPolicy.isTooSimple("1212"))
        assertTrue(PinPolicy.isTooSimple("123123"))
        assertTrue(PinPolicy.isTooSimple("1984"))
        assertTrue(PinPolicy.isTooSimple("2003"))
        assertEquals(PinPolicy.Problem.TOO_SIMPLE, PinPolicy.validate("1111"))
        assertEquals(PinPolicy.Problem.TOO_SIMPLE, PinPolicy.validate("654321"))
    }

    @Test
    fun doesNotRejectOrdinaryPins() {
        assertFalse(PinPolicy.isTooSimple("2583"))
        assertFalse(PinPolicy.isTooSimple("7058"))
        assertFalse(PinPolicy.isTooSimple("50381"))
    }
}
