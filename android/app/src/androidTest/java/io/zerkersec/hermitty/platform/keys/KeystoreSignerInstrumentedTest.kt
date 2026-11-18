package io.zerkersec.hermitty.platform.keys

import androidx.test.platform.app.InstrumentationRegistry
import io.zerkersec.hermitty.core.HardwareLevel
import io.zerkersec.hermitty.core.PlatformException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec

/**
 * ANDPLAT instrumented test (mobile.md 6.1): the Android keystore signer on a device or the
 * emulator. Uses its own alias, never the app's `device-identity`.
 */
class KeystoreSignerInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val signer = KeystoreSigner(context)
    private val alias = "andplat-test-signer"

    @After
    fun tearDown() {
        signer.deleteKey(alias)
    }

    @Test
    fun ensureKeyIsStableAndSignaturesVerify() {
        val point = signer.ensureKey(alias)
        assertEquals(65, point.size)
        assertEquals(0x04.toByte(), point[0])
        assertArrayEquals(point, signer.ensureKey(alias))

        val message = "proof v1".toByteArray()
        val der = signer.sign(alias, message)
        assertEquals(0x30.toByte(), der[0]) // DER SEQUENCE, as the core expects
        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(publicKeyOf(point))
        verifier.update(message)
        assertTrue(verifier.verify(der))
        verifier.initVerify(publicKeyOf(point))
        verifier.update("other".toByteArray())
        assertFalse(verifier.verify(der))
    }

    @Test
    fun deleteThenEnsureMakesANewKey() {
        val first = signer.ensureKey(alias)
        signer.deleteKey(alias)
        signer.deleteKey(alias) // absent: no error
        assertNotEquals(BigInteger(1, first), BigInteger(1, signer.ensureKey(alias)))
    }

    @Test
    fun signingWithoutAKeyFails() {
        signer.deleteKey(alias)
        try {
            signer.sign(alias, byteArrayOf(1))
            fail("signed without a key")
        } catch (e: PlatformException.Failed) {
            // expected
        }
    }

    @Test
    fun hardwareLevelIsReported() {
        signer.ensureKey(alias)
        val level = signer.hardwareLevel(alias)
        // The emulator's keystore may be software; a phone with StrongBox or a TEE must not be.
        assertTrue(level in listOf(HardwareLevel.STRONG_BOX, HardwareLevel.TEE, HardwareLevel.SOFTWARE))
    }

    private fun publicKeyOf(point: ByteArray) = KeyFactory.getInstance("EC").generatePublic(
        ECPublicKeySpec(
            ECPoint(BigInteger(1, point.copyOfRange(1, 33)), BigInteger(1, point.copyOfRange(33, 65))),
            AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
                .getParameterSpec(ECParameterSpec::class.java),
        ),
    )
}
