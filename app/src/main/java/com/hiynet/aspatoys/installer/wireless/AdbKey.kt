package com.hiynet.aspatoys.installer.wireless

import android.annotation.SuppressLint
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.math.BigInteger
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.Key
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAKeyGenParameterSpec
import java.security.spec.RSAPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

/**
 * Manages APT's persistent RSA-2048 ADB keypair, self-signed TLS 1.3 client certificate,
 * and Android ADB public key encoding (`RSAPublicKey` 524-byte struct).
 */
internal class AdbKey(
    private val keyStore: AdbKeyStore,
    private val name: String = "aspatoys@android",
) {
    private val encryptionKey: Key? = runCatching { getOrCreateEncryptionKey() }.getOrNull()
    private val privateKey: RSAPrivateKey = getOrCreatePrivateKey()
    private val publicKey: RSAPublicKey = KeyFactory.getInstance("RSA").generatePublic(
        RSAPublicKeySpec(privateKey.modulus, RSAKeyGenParameterSpec.F4),
    ) as RSAPublicKey
    private val certificate: X509Certificate = X509CertificateBuilder.createSelfSigned(
        publicKey = publicKey,
        privateKey = privateKey,
    )

    val adbPublicKey: ByteArray by lazy { encodeAdbPublicKey(publicKey, name) }

    val sslContext: SSLContext by lazy {
        SSLContext.getInstance("TLSv1.3").apply {
            init(arrayOf(keyManager), arrayOf(trustManager), SecureRandom())
        }
    }

    fun sign(data: ByteArray?): ByteArray {
        val cipher = Cipher.getInstance("RSA/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, privateKey)
        cipher.update(RSA_SHA1_PADDING)
        return cipher.doFinal(data ?: ByteArray(0))
    }

    private fun getOrCreateEncryptionKey(): Key {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE)
        ks.load(null)
        ks.getKey(ENCRYPTION_KEY_ALIAS, null)?.let { return it }

        val spec = KeyGenParameterSpec.Builder(
            ENCRYPTION_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plaintext: ByteArray): ByteArray? {
        val key = encryptionKey ?: return null
        return runCatching {
            val out = ByteArray(IV_SIZE + plaintext.size + TAG_SIZE)
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(KEY_AAD)
            cipher.doFinal(plaintext, 0, plaintext.size, out, IV_SIZE)
            System.arraycopy(cipher.iv, 0, out, 0, IV_SIZE)
            out
        }.getOrNull()
    }

    private fun decrypt(ciphertext: ByteArray): ByteArray? {
        val key = encryptionKey ?: return null
        if (ciphertext.size < IV_SIZE + TAG_SIZE) return null
        return runCatching {
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_SIZE * 8, ciphertext, 0, IV_SIZE))
            cipher.updateAAD(KEY_AAD)
            cipher.doFinal(ciphertext, IV_SIZE, ciphertext.size - IV_SIZE)
        }.getOrNull()
    }

    private fun getOrCreatePrivateKey(): RSAPrivateKey {
        val saved = keyStore.get()
        if (saved != null && saved.size > 1) {
            val encoded = when (saved[0]) {
                STORAGE_ENCRYPTED -> decrypt(saved.copyOfRange(1, saved.size))
                STORAGE_RAW -> saved.copyOfRange(1, saved.size)
                else -> null
            }
            if (encoded != null) {
                runCatching {
                    return KeyFactory.getInstance("RSA")
                        .generatePrivate(PKCS8EncodedKeySpec(encoded)) as RSAPrivateKey
                }
            }
        }

        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
        val pair = generator.generateKeyPair()
        val rsaPrivate = pair.private as RSAPrivateKey
        val pkcs8 = rsaPrivate.encoded

        val encrypted = encrypt(pkcs8)
        val stored = if (encrypted != null) {
            ByteArray(1 + encrypted.size).also {
                it[0] = STORAGE_ENCRYPTED
                encrypted.copyInto(it, 1)
            }
        } else {
            ByteArray(1 + pkcs8.size).also {
                it[0] = STORAGE_RAW
                pkcs8.copyInto(it, 1)
            }
        }
        keyStore.put(stored)
        return rsaPrivate
    }

    private val keyManager
        get() = object : X509ExtendedKeyManager() {
            private val alias = "aspatoys-adb"

            override fun chooseClientAlias(
                keyTypes: Array<out String>?,
                issuers: Array<out Principal>?,
                socket: Socket?,
            ): String? = if (keyTypes?.any { it == "RSA" } == true) alias else null

            override fun getCertificateChain(alias: String?): Array<X509Certificate>? =
                if (alias == this.alias) arrayOf(certificate) else null

            override fun getPrivateKey(alias: String?): PrivateKey? =
                if (alias == this.alias) privateKey else null

            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
            override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?): Array<String>? = null
            override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?): String? = null
        }

    // Local wireless ADB uses a self-signed ephemeral cert; trust is established by SPAKE2 pairing.
    private val trustManager
        get() = object : X509ExtendedTrustManager() {
            @SuppressLint("TrustAllX509TrustManager")
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = Unit

            @SuppressLint("TrustAllX509TrustManager")
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = Unit

            @SuppressLint("TrustAllX509TrustManager")
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

            @SuppressLint("TrustAllX509TrustManager")
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = Unit

            @SuppressLint("TrustAllX509TrustManager")
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = Unit

            @SuppressLint("TrustAllX509TrustManager")
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val ENCRYPTION_KEY_ALIAS = "aspatoys_adbkey_aes"
        private const val AES_GCM = "AES/GCM/NoPadding"
        private const val IV_SIZE = 12
        private const val TAG_SIZE = 16
        private const val STORAGE_ENCRYPTED: Byte = 1
        private const val STORAGE_RAW: Byte = 2

        private const val ANDROID_PUBKEY_MODULUS_SIZE = 2048 / 8
        private const val ANDROID_PUBKEY_MODULUS_WORDS = ANDROID_PUBKEY_MODULUS_SIZE / 4
        internal const val ADB_RSA_PUBLIC_KEY_STRUCT_SIZE = 524

        private val KEY_AAD = ByteArray(16).apply {
            "adbkey".toByteArray(Charsets.US_ASCII).copyInto(this)
        }

        // PKCS#1 v1.5 SHA-1 DigestInfo prefix for 2048-bit RSA legacy ADB A_AUTH signing.
        private val RSA_SHA1_PADDING = ByteArray(236).apply {
            this[0] = 0x00
            this[1] = 0x01
            for (i in 2 until 220) this[i] = 0xff.toByte()
            this[220] = 0x00
            val digestInfo = byteArrayOf(
                0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
                0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14,
            )
            digestInfo.copyInto(this, 221)
        }

        /** Encodes an RSA-2048 public key into Android `adbkey.pub` wire format (NUL-terminated). */
        internal fun encodeAdbPublicKey(publicKey: RSAPublicKey, name: String): ByteArray {
            val struct = encodeAdbPublicKeyStruct(publicKey)
            val b64 = java.util.Base64.getEncoder().encode(struct)
            val suffix = " $name\u0000".toByteArray(Charsets.US_ASCII)
            return ByteArray(b64.size + suffix.size).also {
                b64.copyInto(it, 0)
                suffix.copyInto(it, b64.size)
            }
        }

        internal fun encodeAdbPublicKeyStruct(publicKey: RSAPublicKey): ByteArray {
            val r32 = BigInteger.ONE.shiftLeft(32)
            val n0inv = publicKey.modulus.remainder(r32).modInverse(r32).negate()
            val r = BigInteger.ONE.shiftLeft(ANDROID_PUBKEY_MODULUS_SIZE * 8)
            val rr = r.modPow(BigInteger.valueOf(2), publicKey.modulus)

            val buffer = ByteBuffer.allocate(ADB_RSA_PUBLIC_KEY_STRUCT_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(ANDROID_PUBKEY_MODULUS_WORDS)
            buffer.putInt(n0inv.toInt())
            publicKey.modulus.toLittleEndianWords().forEach { buffer.putInt(it) }
            rr.toLittleEndianWords().forEach { buffer.putInt(it) }
            buffer.putInt(publicKey.publicExponent.toInt())
            return buffer.array()
        }

        private fun BigInteger.toLittleEndianWords(): IntArray {
            val words = IntArray(ANDROID_PUBKEY_MODULUS_WORDS)
            val r32 = BigInteger.ONE.shiftLeft(32)
            var tmp = this
            for (i in 0 until ANDROID_PUBKEY_MODULUS_WORDS) {
                val (q, rem) = tmp.divideAndRemainder(r32)
                tmp = q
                words[i] = rem.toInt()
            }
            return words
        }

        fun supportsTls(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
    }
}

internal interface AdbKeyStore {
    fun put(bytes: ByteArray)
    fun get(): ByteArray?
    fun clear()
}

internal class PreferenceAdbKeyStore(
    private val prefs: SharedPreferences,
    private val key: String = "wireless_adb_key",
) : AdbKeyStore {
    override fun put(bytes: ByteArray) {
        prefs.edit().putString(key, Base64.encodeToString(bytes, Base64.NO_WRAP)).apply()
    }

    override fun get(): ByteArray? {
        val raw = prefs.getString(key, null) ?: return null
        return runCatching { Base64.decode(raw, Base64.NO_WRAP) }.getOrNull()
    }

    override fun clear() {
        prefs.edit().remove(key).apply()
    }
}
