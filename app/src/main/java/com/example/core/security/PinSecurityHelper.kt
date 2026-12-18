package com.example.core.security

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Salted PBKDF2WithHmacSHA256 PIN hashing and constant-time verification.
 * Plaintext PINs are never persisted.
 */
object PinSecurityHelper {

    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 100_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16

    data class HashedPin(val hashBase64: String, val saltBase64: String)

    fun isValidPinFormat(pin: String): Boolean {
        return pin.length in 4..8 && pin.all { it.isDigit() }
    }

    fun hashPin(pin: String): HashedPin {
        require(isValidPinFormat(pin)) { "PIN must be 4 to 8 digits." }
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        val derived = deriveKey(pin.toCharArray(), salt)
        return HashedPin(
            hashBase64 = Base64.getEncoder().encodeToString(derived),
            saltBase64 = Base64.getEncoder().encodeToString(salt)
        )
    }

    fun verifyPin(candidatePin: String, expectedHashBase64: String, saltBase64: String): Boolean {
        if (!isValidPinFormat(candidatePin)) return false
        if (expectedHashBase64.isBlank() || saltBase64.isBlank()) return false
        return runCatching {
            val salt = Base64.getDecoder().decode(saltBase64)
            val expected = Base64.getDecoder().decode(expectedHashBase64)
            val actual = deriveKey(candidatePin.toCharArray(), salt)
            MessageDigest.isEqual(expected, actual)
        }.getOrDefault(false)
    }

    private fun deriveKey(chars: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(chars, salt, ITERATIONS, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }
}
