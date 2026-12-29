package com.hiynet.aspatoys.installer.wireless

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.interfaces.RSAPublicKey
import java.security.spec.RSAKeyGenParameterSpec

class X509AndAdbProtocolTest {

    @Test
    fun buildsValidSelfSignedX509CertificateWithoutBouncyCastle() {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
        val kp = kpg.generateKeyPair()

        val cert = X509CertificateBuilder.createSelfSigned(kp.public, kp.private)
        assertEquals(3, cert.version)
        assertTrue(cert.subjectX500Principal.name.contains("CN=00"))
        assertEquals(cert.subjectX500Principal, cert.issuerX500Principal)
        cert.verify(kp.public)
    }

    @Test
    fun adbPublicKeyStructMatchesExpectedSizeAndExponent() {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(RSAKeyGenParameterSpec(2048, RSAKeyGenParameterSpec.F4))
        val pub = kpg.generateKeyPair().public as RSAPublicKey

        val struct = AdbKey.encodeAdbPublicKeyStruct(pub)
        assertEquals(AdbKey.ADB_RSA_PUBLIC_KEY_STRUCT_SIZE, struct.size)
        val buf = ByteBuffer.wrap(struct).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(64, buf.int) // 2048 / 32 words
        val exponent = ByteBuffer.wrap(struct, struct.size - 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        assertEquals(65537, exponent)

        val encoded = AdbKey.encodeAdbPublicKey(pub, "aspatoys@android")
        assertEquals(0.toByte(), encoded.last())
        assertTrue(String(encoded, 0, encoded.size - 1, Charsets.US_ASCII).endsWith(" aspatoys@android"))
    }

    @Test
    fun adbMessageRoundTripAndValidation() {
        val msg = AdbMessage(AdbProtocol.A_CNXN, AdbProtocol.A_VERSION, AdbProtocol.A_MAXDATA, "host::")
        assertTrue(msg.isValid())
        val wire = msg.toByteArray()
        assertEquals(AdbMessage.HEADER_LENGTH + 7, wire.size) // "host::\0"

        val bad = AdbMessage(AdbProtocol.A_CNXN, 0, 0, 3, 999, msg.magic, byteArrayOf(1, 2, 3))
        assertFalse(bad.isValid())
    }
}
