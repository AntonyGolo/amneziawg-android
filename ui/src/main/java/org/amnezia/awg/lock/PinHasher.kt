package org.amnezia.awg.lock

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** PBKDF2-хеш PIN с солью; сам PIN нигде не хранится. */
object PinHasher {
    const val ITERATIONS = 120_000
    const val SALT_BYTES = 16
    const val KEY_BITS = 256

    /** PBKDF2-HMAC-SHA256 появился в Android 8.0 (API 26), на более старых системах — SHA-1. */
    val DEFAULT_ALGORITHM: String = pickAlgorithm()

    private fun pickAlgorithm(): String {
        val preferred = "PBKDF2WithHmacSHA256"
        return try {
            SecretKeyFactory.getInstance(preferred)
            preferred
        } catch (e: Throwable) {
            "PBKDF2WithHmacSHA1"
        }
    }

    fun newSalt(random: SecureRandom = SecureRandom()): ByteArray =
        ByteArray(SALT_BYTES).also(random::nextBytes)

    fun hash(
        pin: String,
        salt: ByteArray,
        iterations: Int = ITERATIONS,
        algorithm: String = DEFAULT_ALGORITHM
    ): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    fun verify(
        pin: String,
        salt: ByteArray,
        expected: ByteArray,
        iterations: Int = ITERATIONS,
        algorithm: String = DEFAULT_ALGORITHM
    ): Boolean = MessageDigest.isEqual(hash(pin, salt, iterations, algorithm), expected)
}
