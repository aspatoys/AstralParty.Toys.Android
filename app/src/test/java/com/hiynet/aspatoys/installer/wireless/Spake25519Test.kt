package com.hiynet.aspatoys.installer.wireless

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigInteger

class Spake25519Test {

    @Test
    fun pointMAndPointNMatchBoringSslAffineCoordinates() {
        // Exact affine coordinates documented in BoringSSL crypto/curve25519/spake25519.cc.
        val (mx, my) = Spake25519.POINT_M.toAffine()
        assertEquals(
            BigInteger("31406539342727633121250288103050113562375374900226415211311216773867585644232"),
            mx,
        )
        assertEquals(
            BigInteger("21177308356423958466833845032658859666296341766942662650232962324899758529114"),
            my,
        )

        val (nx, ny) = Spake25519.POINT_N.toAffine()
        assertEquals(
            BigInteger("49918732221787544735331783592030787422991506689877079631459872391322455579424"),
            nx,
        )
        assertEquals(
            BigInteger("54629554431565467720832445949441049581317094546788069926228343916274969994000"),
            ny,
        )
    }

    @Test
    fun aliceAndBobDeriveIdenticalSharedSecretForSamePassword() {
        val password = ("123456".toByteArray() + ByteArray(64) { (it * 7 + 3).toByte() })
        val alice = Spake25519.forAdbClient()
        val bob = Spake25519.forAdbServer()

        val aliceMsg = alice.generateMessageWithRandom(password, ByteArray(64) { (it + 11).toByte() })
        val bobMsg = bob.generateMessageWithRandom(password, ByteArray(64) { (it * 3 + 5).toByte() })

        assertEquals(32, aliceMsg.size)
        assertEquals(32, bobMsg.size)

        val aliceKey = alice.processMessage(bobMsg)
        val bobKey = bob.processMessage(aliceMsg)

        assertNotNull(aliceKey)
        assertNotNull(bobKey)
        assertEquals(64, aliceKey!!.size)
        assertArrayEquals(aliceKey, bobKey)
    }

    @Test
    fun mismatchedPasswordsDeriveDifferentKeysAndFailGcmAuth() {
        val keyMaterial = ByteArray(64) { it.toByte() }
        val alice = Spake25519.forAdbClient()
        val bob = Spake25519.forAdbServer()

        val aliceMsg = alice.generateMessage("123456".toByteArray() + keyMaterial)
        val bobMsg = bob.generateMessage("654321".toByteArray() + keyMaterial)

        val aliceKey = alice.processMessage(bobMsg)!!
        val bobKey = bob.processMessage(aliceMsg)!!
        assertFalse(aliceKey.contentEquals(bobKey))

        val aliceCipher = PairingCipher(aliceKey)
        val bobCipher = PairingCipher(bobKey)
        val encrypted = aliceCipher.encrypt("peer-info".toByteArray())
        assertNull(bobCipher.decrypt(encrypted))
    }

    @Test
    fun pairingCipherEncryptsAndDecryptsSequentialMessages() {
        val sharedKey = ByteArray(64) { (it * 13).toByte() }
        val client = PairingCipher(sharedKey)
        val server = PairingCipher(sharedKey)

        val msg1 = ByteArray(8192) { (it and 0xff).toByte() }
        val msg2 = "second-frame".toByteArray()

        val ct1 = client.encrypt(msg1)
        val ct2 = client.encrypt(msg2)

        assertArrayEquals(msg1, server.decrypt(ct1))
        assertArrayEquals(msg2, server.decrypt(ct2))
        // Replay with next sequence number must fail GCM authentication.
        assertNull(server.decrypt(ct1))
    }
}
