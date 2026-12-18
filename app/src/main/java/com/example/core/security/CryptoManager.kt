package com.example.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore backed AES-256-GCM streaming authenticated encryption for the Private Vault.
 *
 * File container format:
 *   [4 bytes magic "PVLT"]
 *   [4 bytes format version = 1]
 *   [chunk size int = 64KB]
 *   Repeated chunks until EOF:
 *     [4 bytes ciphertext length (including 16-byte GCM tag)]
 *     [12 bytes random GCM IV]
 *     [N bytes ciphertext + GCM auth tag]
 *   [4 bytes sentinel = 0]
 *
 * Every chunk uses a fresh CSPRNG IV and authenticated chunk-index AAD to prevent reordering/truncation.
 */
class CryptoManager {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "pyra_hole_vault_master_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val GCM_IV_BYTES = 12
        private const val CHUNK_SIZE_BYTES = 64 * 1024
        private val MAGIC = byteArrayOf('P'.code.toByte(), 'V'.code.toByte(), 'L'.code.toByte(), 'T'.code.toByte())
        private const val FORMAT_VERSION = 1
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(false) // We supply a fresh SecureRandom IV per chunk
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun encryptStream(input: InputStream, output: OutputStream): Long {
        val key = getOrCreateKey()
        val dataOut = DataOutputStream(output)
        val random = SecureRandom()

        dataOut.write(MAGIC)
        dataOut.writeInt(FORMAT_VERSION)
        dataOut.writeInt(CHUNK_SIZE_BYTES)

        val buffer = ByteArray(CHUNK_SIZE_BYTES)
        var chunkIndex = 0
        var totalPlainBytes = 0L

        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            if (read == 0) continue

            val iv = ByteArray(GCM_IV_BYTES)
            random.nextBytes(iv)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(intToBytes(chunkIndex))

            val encrypted = cipher.doFinal(buffer, 0, read)
            dataOut.writeInt(encrypted.size)
            dataOut.write(iv)
            dataOut.write(encrypted)

            totalPlainBytes += read
            chunkIndex++
        }

        // Write end sentinel with chunk count so truncation is detected
        dataOut.writeInt(0)
        dataOut.writeInt(chunkIndex)
        dataOut.flush()
        return totalPlainBytes
    }

    fun decryptStream(input: InputStream, output: OutputStream): Long {
        val key = getOrCreateKey()
        val dataIn = DataInputStream(input)

        val magic = ByteArray(4)
        dataIn.readFully(magic)
        if (!magic.contentEquals(MAGIC)) {
            throw SecurityException("Invalid vault file header.")
        }
        val version = dataIn.readInt()
        if (version != FORMAT_VERSION) {
            throw SecurityException("Unsupported vault container version: $version")
        }
        val declaredChunkSize = dataIn.readInt()
        if (declaredChunkSize <= 0 || declaredChunkSize > 4 * 1024 * 1024) {
            throw SecurityException("Corrupt vault chunk size.")
        }

        var chunkIndex = 0
        var totalPlainBytes = 0L

        while (true) {
            val cipherLen = dataIn.readInt()
            if (cipherLen == 0) {
                val expectedChunks = dataIn.readInt()
                if (expectedChunks != chunkIndex) {
                    throw SecurityException("Vault file integrity check failed: truncated stream.")
                }
                break
            }
            if (cipherLen < 16 || cipherLen > declaredChunkSize + 64) {
                throw SecurityException("Corrupt vault chunk length.")
            }

            val iv = ByteArray(GCM_IV_BYTES)
            dataIn.readFully(iv)

            val encrypted = ByteArray(cipherLen)
            dataIn.readFully(encrypted)

            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(intToBytes(chunkIndex))

            val decrypted = cipher.doFinal(encrypted)
            output.write(decrypted)
            totalPlainBytes += decrypted.size
            chunkIndex++
        }

        output.flush()
        return totalPlainBytes
    }

    private fun intToBytes(value: Int): ByteArray = byteArrayOf(
        (value shr 24).toByte(),
        (value shr 16).toByte(),
        (value shr 8).toByte(),
        value.toByte()
    )
}
