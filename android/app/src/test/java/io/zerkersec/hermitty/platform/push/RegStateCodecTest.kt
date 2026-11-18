package io.zerkersec.hermitty.platform.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Persistence of the registration state. */
class RegStateCodecTest {
    private val up = Delivery.UnifiedPush("org.example.distributor")
    private val hash = RegistrationMachine.sha256Hex("x")

    private fun roundTrip(s: RegState, ct: String?) = RegStateCodec.decode(RegStateCodec.encode(s), ct)

    @Test
    fun roundTrips() {
        assertEquals(RegState.Off, roundTrip(RegState.Off, null))
        assertEquals(RegState.Registered(Delivery.Fcm, hash), roundTrip(RegState.Registered(Delivery.Fcm, hash), null))
        assertEquals(RegState.Registered(up, hash, "ct"), roundTrip(RegState.Registered(up, hash, "ct"), "ct"))
        assertEquals(
            RegState.Failed(up, FailReason.BAD_ENDPOINT, "ct"),
            roundTrip(RegState.Failed(up, FailReason.BAD_ENDPOINT, "ct"), "ct"),
        )
        assertEquals(RegState.AwaitingToken(Delivery.Fcm), roundTrip(RegState.AwaitingToken(Delivery.Fcm), null))
    }

    @Test
    fun interruptedRegistrationIsRedone() {
        assertEquals(RegState.AwaitingToken(up, "ct"), roundTrip(RegState.Registering(up, hash, "ct"), "ct"))
    }

    @Test
    fun connectorTokenIsNotInTheRecord() {
        val record = RegStateCodec.encode(RegState.Registered(up, hash, "secret-token"))
        assertFalse(record.values.any { it.contains("secret-token") })
    }

    @Test
    fun damagedRecordsDecodeSafely() {
        assertEquals(RegState.Off, RegStateCodec.decode(emptyMap(), null))
        assertEquals(RegState.Off, RegStateCodec.decode(mapOf("delivery" to "carrier-pigeon"), null))
        assertEquals(RegState.Off, RegStateCodec.decode(mapOf("delivery" to "unifiedpush", "distributor" to "../x"), null))
        assertEquals(
            RegState.AwaitingToken(Delivery.Fcm),
            RegStateCodec.decode(mapOf("delivery" to "fcm", "phase" to "registered", "hash" to "zz"), null),
        )
        assertEquals(
            RegState.Failed(Delivery.Fcm, FailReason.INTERNAL),
            RegStateCodec.decode(mapOf("delivery" to "fcm", "phase" to "failed", "reason" to "NOPE"), null),
        )
        // A token for FCM is never attached.
        assertEquals(RegState.AwaitingToken(Delivery.Fcm), RegStateCodec.decode(mapOf("delivery" to "fcm"), "ct"))
    }

    @Test
    fun packageNames() {
        assertTrue(RegStateCodec.packageNameOk("io.heckel.ntfy"))
        assertTrue(RegStateCodec.packageNameOk("org.unifiedpush.distributor.nextpush"))
        assertFalse(RegStateCodec.packageNameOk("ntfy"))
        assertFalse(RegStateCodec.packageNameOk("a..b"))
        assertFalse(RegStateCodec.packageNameOk("1a.b"))
        assertFalse(RegStateCodec.packageNameOk("a.b/c"))
    }
}
