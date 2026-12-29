package com.hiynet.aspatoys.installer.wireless

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Minimal pure-Kotlin ASN.1 DER encoder for a self-signed X.509v3 RSA certificate (`SHA256withRSA`).
 * Used for ADB TLS 1.3 client authentication without pulling BouncyCastle into the APK.
 */
internal object X509CertificateBuilder {
    // OID 1.2.840.113549.1.1.11 = sha256WithRSAEncryption
    private val OID_SHA256_WITH_RSA = byteArrayOf(
        0x2a, 0x86.toByte(), 0x48, 0x86.toByte(), 0xf7.toByte(), 0x0d, 0x01, 0x01, 0x0b,
    )

    // OID 2.5.4.3 = commonName (CN)
    private val OID_COMMON_NAME = byteArrayOf(0x55, 0x04, 0x03)

    fun createSelfSigned(
        publicKey: PublicKey,
        privateKey: PrivateKey,
        commonName: String = "00",
        serial: BigInteger = BigInteger.ONE,
        notBefore: Date = Date(0L),
        notAfter: Date = Date(2461449600L * 1000L),
    ): X509Certificate {
        val signatureAlg = derSequence(derOid(OID_SHA256_WITH_RSA), derNull())
        val name = derName(commonName)
        val validity = derSequence(derTime(notBefore), derTime(notAfter))
        val spki = publicKey.encoded // Java PublicKey.getEncoded() is already DER SubjectPublicKeyInfo.

        // TBSCertificate
        val tbs = derSequence(
            // [0] EXPLICIT Version ::= INTEGER { v3(2) }
            derExplicit(0, derInteger(BigInteger.valueOf(2))),
            derInteger(serial),
            signatureAlg,
            name,
            validity,
            name,
            spki,
        )

        val sig = Signature.getInstance("SHA256withRSA")
        sig.initSign(privateKey)
        sig.update(tbs)
        val signatureBytes = sig.sign()

        val certDer = derSequence(
            tbs,
            signatureAlg,
            derBitString(signatureBytes),
        )
        return CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
    }

    private fun derName(cn: String): ByteArray {
        val atv = derSequence(derOid(OID_COMMON_NAME), derUtf8String(cn))
        val rdn = derTag(0x31, atv) // SET
        return derSequence(rdn)
    }

    private fun derTime(date: Date): ByteArray {
        val year = SimpleDateFormat("yyyy", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(date).toInt()
        return if (year in 1950..2049) {
            val formatted = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.format(date)
            derTag(0x17, formatted.toByteArray(Charsets.US_ASCII)) // UTCTime
        } else {
            val formatted = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.format(date)
            derTag(0x18, formatted.toByteArray(Charsets.US_ASCII)) // GeneralizedTime
        }
    }

    private fun derSequence(vararg items: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (item in items) out.write(item)
        return derTag(0x30, out.toByteArray())
    }

    private fun derExplicit(tagNumber: Int, content: ByteArray): ByteArray =
        derTag(0xa0 or tagNumber, content)

    private fun derInteger(value: BigInteger): ByteArray = derTag(0x02, value.toByteArray())

    private fun derOid(encodedOid: ByteArray): ByteArray = derTag(0x06, encodedOid)

    private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)

    private fun derUtf8String(text: String): ByteArray = derTag(0x0c, text.toByteArray(Charsets.UTF_8))

    private fun derBitString(bytes: ByteArray): ByteArray {
        val content = ByteArray(bytes.size + 1)
        content[0] = 0 // 0 unused bits
        bytes.copyInto(content, 1)
        return derTag(0x03, content)
    }

    private fun derTag(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(content.size + 6)
        out.write(tag)
        val len = content.size
        when {
            len < 0x80 -> out.write(len)
            len <= 0xff -> {
                out.write(0x81)
                out.write(len)
            }
            len <= 0xffff -> {
                out.write(0x82)
                out.write((len ushr 8) and 0xff)
                out.write(len and 0xff)
            }
            else -> {
                out.write(0x83)
                out.write((len ushr 16) and 0xff)
                out.write((len ushr 8) and 0xff)
                out.write(len and 0xff)
            }
        }
        out.write(content)
        return out.toByteArray()
    }
}
