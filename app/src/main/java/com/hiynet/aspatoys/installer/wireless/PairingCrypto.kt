package com.hiynet.aspatoys.installer.wireless

import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * ADB wireless pairing authenticated encryption layer (`pairing_auth.cpp` / `aes_128_gcm.cpp`):
 * - Key derivation: HKDF-SHA256 with empty salt and info `"adb pairing_auth aes-128-gcm key"` (16-byte key)
 * - AEAD: AES-128-GCM with 128-bit tag, empty AAD, 12-byte nonce = uint64_le(sequence) || 0x00000000
 */
internal class PairingCipher(spakeKeyMaterial: ByteArray) {
    private val keySpec = SecretKeySpec(deriveKey(spakeKeyMaterial), "AES")
    private var encSequence = 0L
    private var decSequence = 0L

    fun encrypt(plaintext: ByteArray): ByteArray {
        val nonce = buildNonce(encSequence)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, nonce))
        val ciphertext = cipher.doFinal(plaintext)
        encSequence++
        return ciphertext
    }

    fun decrypt(ciphertext: ByteArray): ByteArray? {
        val nonce = buildNonce(decSequence)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        return try {
            cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(TAG_BITS, nonce))
            val plaintext = cipher.doFinal(ciphertext)
            decSequence++
            plaintext
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val NONCE_SIZE = 12
        private const val KEY_SIZE = 16
        private val HKDF_INFO = "adb pairing_auth aes-128-gcm key".toByteArray(Charsets.US_ASCII)

        internal fun deriveKey(ikm: ByteArray): ByteArray =
            hkdfSha256(ikm = ikm, salt = ByteArray(0), info = HKDF_INFO, length = KEY_SIZE)

        internal fun hkdfSha256(
            ikm: ByteArray,
            salt: ByteArray,
            info: ByteArray,
            length: Int,
        ): ByteArray {
            val actualSalt = if (salt.isEmpty()) ByteArray(32) else salt
            val prk = hmacSha256(actualSalt, ikm)

            val result = ByteArray(length)
            var t = ByteArray(0)
            var offset = 0
            var counter = 1
            while (offset < length) {
                val input = ByteArray(t.size + info.size + 1)
                t.copyInto(input, 0)
                info.copyInto(input, t.size)
                input[input.size - 1] = counter.toByte()
                t = hmacSha256(prk, input)
                val toCopy = minOf(t.size, length - offset)
                t.copyInto(result, offset, 0, toCopy)
                offset += toCopy
                counter++
            }
            return result
        }

        private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(key, "HmacSHA256"))
            return mac.doFinal(data)
        }

        private fun buildNonce(sequence: Long): ByteArray {
            val buf = ByteBuffer.allocate(NONCE_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            buf.putLong(sequence)
            buf.putInt(0)
            return buf.array()
        }
    }
}
