package io.zerkersec.hermitty.platform.keys

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec

/** JVM test: the SEC1 encoding `ensure_key` returns (mobile.md 11.2). */
class Sec1Test {
    @Test
    fun generatedKeysEncodeTo65BytesAndBack() {
        val gen = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        repeat(20) {
            val pub = gen.generateKeyPair().public as ECPublicKey
            val p = Sec1.uncompressed(pub)
            assertEquals(65, p.size)
            assertEquals(0x04.toByte(), p[0])
            assertEquals(pub.w.affineX, BigInteger(1, p.copyOfRange(1, 33)))
            assertEquals(pub.w.affineY, BigInteger(1, p.copyOfRange(33, 65)))
            // The point decodes to the same key.
            val spec = ECPublicKeySpec(ECPoint(BigInteger(1, p.copyOfRange(1, 33)), BigInteger(1, p.copyOfRange(33, 65))), pub.params)
            assertEquals(pub, KeyFactory.getInstance("EC").generatePublic(spec))
        }
    }

    @Test
    fun shortAndSignedCoordinatesArePadded() {
        // 1 needs 31 leading zero bytes; 2^255 has a sign byte in toByteArray().
        val x = BigInteger.ONE
        val y = BigInteger.ONE.shiftLeft(255)
        val p = Sec1.uncompressed(x, y)
        val want = ByteArray(65).also {
            it[0] = 4
            it[32] = 1
            it[33] = 0x80.toByte()
        }
        assertArrayEquals(want, p)
    }

    @Test
    fun outOfRangeCoordinatesAreRefused() {
        for (bad in listOf(BigInteger.ONE.shiftLeft(256), BigInteger.valueOf(-1))) {
            try {
                Sec1.uncompressed(bad, BigInteger.ONE)
                fail("accepted $bad")
            } catch (e: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun otherCurvesAreRefused() {
        val gen = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp384r1")) }
        try {
            Sec1.uncompressed(gen.generateKeyPair().public as ECPublicKey)
            fail("accepted P-384")
        } catch (e: IllegalArgumentException) {
            // expected
        }
    }
}
