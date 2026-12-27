package org.amnezia.awg.router.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretMaskTest {
    @Test
    fun masksKeyValueSecrets() {
        val text = "PrivateKey = abc123def456\nPresharedKey = 9876543210"
        val masked = SecretMask.mask(text)
        assertFalse(masked.contains("abc123def456"))
        assertFalse(masked.contains("9876543210"))
        assertTrue(masked.contains("PrivateKey = ***"))
    }

    @Test
    fun masksStandaloneBase64Keys() {
        val key = "A".repeat(43) + "="
        val masked = SecretMask.mask("key: $key end")
        assertFalse(masked.contains(key))
    }

    @Test
    fun keepsPlainTextIntact() {
        val text = "uname -a\nLinux router 5.15.0 #1 SMP"
        assertTrue(SecretMask.mask(text) == text)
    }
}
