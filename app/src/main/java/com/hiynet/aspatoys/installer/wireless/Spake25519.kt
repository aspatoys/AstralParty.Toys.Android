package com.hiynet.aspatoys.installer.wireless

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure-Kotlin implementation of BoringSSL's SPAKE2 over Edwards25519 (`spake25519.cc`),
 * matching Android 11+ wireless ADB pairing (`adbd` / `pairing_auth.cpp`).
 *
 * Keeping this in pure Kotlin avoids bundling native `libspake2.so` / `libconscrypt_jni.so`
 * binaries that break 16 KB page alignment on Android 15+ devices.
 */
internal class Spake25519 private constructor(
    private val role: Role,
    private val myName: ByteArray,
    private val theirName: ByteArray,
    private val random: SecureRandom,
) {
    enum class Role { ALICE, BOB }

    private var privateKey: BigInteger? = null
    private var passwordHash: ByteArray? = null
    private var passwordScalar: BigInteger? = null
    private var myMsg: ByteArray? = null
    private var state = State.INIT

    private enum class State { INIT, MSG_GENERATED, KEY_GENERATED }

    fun generateMessage(password: ByteArray): ByteArray {
        check(state == State.INIT) { "SPAKE2 message already generated" }

        val privBytes = ByteArray(64)
        random.nextBytes(privBytes)
        return generateMessageWithRandom(password, privBytes)
    }

    /** Deterministic overload for unit tests. */
    internal fun generateMessageWithRandom(password: ByteArray, random64: ByteArray): ByteArray {
        check(state == State.INIT) { "SPAKE2 message already generated" }
        require(random64.size == 64) { "random64 must be 64 bytes" }

        // BoringSSL: x25519_sc_reduce(private_tmp); left_shift_3(private_tmp);
        val privReduced = reduceModL(random64)
        val privCleared = privReduced.shiftLeft(3)
        privateKey = privCleared

        val pPoint = scalarMult(BASE, privCleared)

        // mask = password_scalar * (ALICE ? M : N)
        val pwHash = MessageDigest.getInstance("SHA-512").digest(password)
        passwordHash = pwHash
        var pwScalar = reduceModL(pwHash)

        // BoringSSL's password_scalar_hack: add L, 2L, 4L so (pwScalar & 7) == 0.
        if (pwScalar.testBit(0)) pwScalar = pwScalar.add(L)
        if (pwScalar.testBit(1)) pwScalar = pwScalar.add(L.shiftLeft(1))
        if (pwScalar.testBit(2)) pwScalar = pwScalar.add(L.shiftLeft(2))
        passwordScalar = pwScalar

        val blindPoint = if (role == Role.ALICE) POINT_M else POINT_N
        val mask = scalarMult(blindPoint, pwScalar)
        val pStar = add(pPoint, mask)
        val encoded = encodePoint(pStar)

        myMsg = encoded
        state = State.MSG_GENERATED
        return encoded.copyOf()
    }

    fun processMessage(theirMsg: ByteArray): ByteArray? {
        if (state != State.MSG_GENERATED || theirMsg.size != 32) return null
        val qStar = decodePoint(theirMsg) ?: return null
        val pwScalar = passwordScalar ?: return null
        val priv = privateKey ?: return null
        val ownMsg = myMsg ?: return null
        val pwHash = passwordHash ?: return null

        val peerBlindPoint = if (role == Role.ALICE) POINT_N else POINT_M
        val peerMask = scalarMult(peerBlindPoint, pwScalar)
        val qPoint = sub(qStar, peerMask)
        val dhShared = scalarMult(qPoint, priv)
        val dhEncoded = encodePoint(dhShared)

        val sha = MessageDigest.getInstance("SHA-512")
        if (role == Role.ALICE) {
            updateWithLengthPrefix(sha, myName)
            updateWithLengthPrefix(sha, theirName)
            updateWithLengthPrefix(sha, ownMsg)
            updateWithLengthPrefix(sha, theirMsg)
        } else {
            updateWithLengthPrefix(sha, theirName)
            updateWithLengthPrefix(sha, myName)
            updateWithLengthPrefix(sha, theirMsg)
            updateWithLengthPrefix(sha, ownMsg)
        }
        updateWithLengthPrefix(sha, dhEncoded)
        updateWithLengthPrefix(sha, pwHash)

        state = State.KEY_GENERATED
        return sha.digest()
    }

    companion object {
        // BoringSSL / AOSP adb_pairing.cpp uses sizeof("adb pair client") including the trailing NUL.
        val ADB_CLIENT_NAME: ByteArray = "adb pair client\u0000".toByteArray(Charsets.US_ASCII)
        val ADB_SERVER_NAME: ByteArray = "adb pair server\u0000".toByteArray(Charsets.US_ASCII)

        fun forAdbClient(random: SecureRandom = SecureRandom()): Spake25519 =
            Spake25519(Role.ALICE, ADB_CLIENT_NAME, ADB_SERVER_NAME, random)

        fun forAdbServer(random: SecureRandom = SecureRandom()): Spake25519 =
            Spake25519(Role.BOB, ADB_SERVER_NAME, ADB_CLIENT_NAME, random)

        fun create(
            role: Role,
            myName: ByteArray,
            theirName: ByteArray,
            random: SecureRandom = SecureRandom(),
        ): Spake25519 = Spake25519(role, myName.copyOf(), theirName.copyOf(), random)

        // Field prime p = 2^255 - 19
        internal val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))

        // Subgroup order L = 2^252 + 27742317777372353535851937790883648493
        internal val L: BigInteger = BigInteger.ONE.shiftLeft(252)
            .add(BigInteger("27742317777372353535851937790883648493"))

        // Curve constant d = -121665 / 121666 mod p
        internal val D: BigInteger = BigInteger.valueOf(-121665)
            .multiply(BigInteger.valueOf(121666).modInverse(P))
            .mod(P)

        private val TWO: BigInteger = BigInteger.valueOf(2)
        private val SQRT_M1: BigInteger = TWO.modPow(P.subtract(BigInteger.ONE).shiftRight(2), P)
        private val P_PLUS_3_DIV_8: BigInteger = P.add(BigInteger.valueOf(3)).shiftRight(3)

        // Ed25519 base point B: y = 4/5 mod p, positive (even) x
        internal val BASE: Point = run {
            val y = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P)
            val x = recoverX(y, signBit = 0) ?: error("Invalid Ed25519 base point")
            Point.fromAffine(x, y)
        }

        // BoringSSL spake25519.cc fixed points M and N (compressed little-endian hex).
        internal val POINT_M: Point = decodePoint(
            hexToBytes("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e"),
        ) ?: error("Invalid SPAKE2 point M")

        internal val POINT_N: Point = decodePoint(
            hexToBytes("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778"),
        ) ?: error("Invalid SPAKE2 point N")

        /** Extended twisted Edwards coordinates (X:Y:Z:T) with x = X/Z, y = Y/Z, xy = T/Z. */
        internal data class Point(
            val x: BigInteger,
            val y: BigInteger,
            val z: BigInteger,
            val t: BigInteger,
        ) {
            fun toAffine(): Pair<BigInteger, BigInteger> {
                val zInv = z.modInverse(P)
                return x.multiply(zInv).mod(P) to y.multiply(zInv).mod(P)
            }

            companion object {
                val IDENTITY = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)

                fun fromAffine(x: BigInteger, y: BigInteger): Point =
                    Point(x.mod(P), y.mod(P), BigInteger.ONE, x.multiply(y).mod(P))
            }
        }

        internal fun add(p1: Point, p2: Point): Point {
            // Complete unified addition formula for a = -1 twisted Edwards curve (Hisil et al. 2008).
            val a = p1.y.subtract(p1.x).multiply(p2.y.subtract(p2.x)).mod(P)
            val b = p1.y.add(p1.x).multiply(p2.y.add(p2.x)).mod(P)
            val c = TWO.multiply(p1.t).multiply(p2.t).multiply(D).mod(P)
            val d = TWO.multiply(p1.z).multiply(p2.z).mod(P)
            val e = b.subtract(a).mod(P)
            val f = d.subtract(c).mod(P)
            val g = d.add(c).mod(P)
            val h = b.add(a).mod(P)
            return Point(
                x = e.multiply(f).mod(P),
                y = g.multiply(h).mod(P),
                z = f.multiply(g).mod(P),
                t = e.multiply(h).mod(P),
            )
        }

        internal fun negate(p: Point): Point = Point(
            x = P.subtract(p.x).mod(P),
            y = p.y,
            z = p.z,
            t = P.subtract(p.t).mod(P),
        )

        internal fun sub(p1: Point, p2: Point): Point = add(p1, negate(p2))

        internal fun scalarMult(base: Point, scalar: BigInteger): Point {
            var result = Point.IDENTITY
            var addend = base
            val bitCount = scalar.bitLength()
            for (i in 0 until bitCount) {
                if (scalar.testBit(i)) {
                    result = add(result, addend)
                }
                addend = add(addend, addend)
            }
            return result
        }

        internal fun encodePoint(point: Point): ByteArray {
            val (x, y) = point.toAffine()
            val out = bigIntToLittleEndian32(y)
            if (x.testBit(0)) {
                out[31] = (out[31].toInt() or 0x80).toByte()
            }
            return out
        }

        internal fun decodePoint(encoded: ByteArray): Point? {
            if (encoded.size != 32) return null
            val signBit = (encoded[31].toInt() ushr 7) and 1
            val yBytes = encoded.copyOf()
            yBytes[31] = (yBytes[31].toInt() and 0x7f).toByte()
            val y = littleEndianToBigInt(yBytes)
            // BoringSSL x25519_ge_frombytes_vartime reduces y mod p; reject non-canonical?
            // Note: curve25519.c actually masks bit 255 and reduces mod p, then checks x^2.
            val yMod = y.mod(P)
            val x = recoverX(yMod, signBit) ?: return null
            return Point.fromAffine(x, yMod)
        }

        private fun recoverX(y: BigInteger, signBit: Int): BigInteger? {
            // x^2 = (y^2 - 1) / (d * y^2 + 1) mod p
            val y2 = y.multiply(y).mod(P)
            val u = y2.subtract(BigInteger.ONE).mod(P)
            val v = D.multiply(y2).add(BigInteger.ONE).mod(P)
            if (v.signum() == 0) return null

            val v3 = v.multiply(v).mod(P).multiply(v).mod(P)
            val v7 = v3.multiply(v3).mod(P).multiply(v).mod(P)
            var x = u.multiply(v3).mod(P)
                .multiply(u.multiply(v7).mod(P).modPow(P_PLUS_3_DIV_8.subtract(BigInteger.ONE), P))
                .mod(P)
            // Wait: simpler canonical formula: x = (u * v^3) * (u * v^7)^((p-5)/8) mod p
            // Let's verify x^2 * v == u or -u mod p directly.
            val check = v.multiply(x).mod(P).multiply(x).mod(P)
            if (check != u) {
                if (check == P.subtract(u).mod(P)) {
                    x = x.multiply(SQRT_M1).mod(P)
                } else {
                    return null
                }
            }
            // Final verification: v * x^2 == u mod p
            if (v.multiply(x).mod(P).multiply(x).mod(P) != u) return null
            if (x.signum() == 0 && signBit == 1) return null
            if ((if (x.testBit(0)) 1 else 0) != signBit) {
                x = P.subtract(x).mod(P)
            }
            return x
        }

        private fun reduceModL(littleEndian: ByteArray): BigInteger =
            littleEndianToBigInt(littleEndian).mod(L)

        private fun littleEndianToBigInt(bytes: ByteArray): BigInteger {
            val be = ByteArray(bytes.size)
            for (i in bytes.indices) {
                be[bytes.size - 1 - i] = bytes[i]
            }
            return BigInteger(1, be)
        }

        private fun bigIntToLittleEndian32(value: BigInteger): ByteArray {
            val be = value.toByteArray()
            val out = ByteArray(32)
            var dst = 0
            for (i in be.size - 1 downTo 0) {
                if (dst >= 32) break
                out[dst++] = be[i]
            }
            return out
        }

        private fun updateWithLengthPrefix(sha: MessageDigest, data: ByteArray) {
            val lenLe = ByteArray(8)
            var l = data.size.toLong()
            for (i in 0 until 8) {
                lenLe[i] = (l and 0xffL).toByte()
                l = l ushr 8
            }
            sha.update(lenLe)
            sha.update(data)
        }

        private fun hexToBytes(hex: String): ByteArray {
            require(hex.length % 2 == 0)
            return ByteArray(hex.length / 2) { i ->
                hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }
    }
}
