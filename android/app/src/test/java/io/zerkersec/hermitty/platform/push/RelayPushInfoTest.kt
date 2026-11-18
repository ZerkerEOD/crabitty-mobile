package io.zerkersec.hermitty.platform.push

import io.zerkersec.hermitty.core.RelayPushInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How the push controller reads `MobileCore.relayPushInfo()` (mobile.md 18.5, 11.2). */
class RelayPushInfoTest {
    private val vapidKey = PushPayload.encodeBase64Url(ByteArray(65) { if (it == 0) 4 else 9 })

    @Test
    fun providerListDecidesOnlyWhenTheRelayGaveOne() {
        val both = RelayPushInfo(listOf("fcm", "webpush"), null)
        assertFalse(PushController.lacksProvider(both, PushController.PROVIDER_FCM)!!)
        assertFalse(PushController.lacksProvider(both, PushController.PROVIDER_WEBPUSH)!!)
        assertTrue(PushController.lacksProvider(RelayPushInfo(listOf("webpush"), null), PushController.PROVIDER_FCM)!!)
        assertTrue(PushController.lacksProvider(RelayPushInfo(emptyList(), null), PushController.PROVIDER_WEBPUSH)!!)
        // An older relay without the route: unknown, never "lacks".
        assertNull(PushController.lacksProvider(RelayPushInfo(null, null), PushController.PROVIDER_FCM))
    }

    @Test
    fun vapidKeyOnlyWhenItIsAPoint() {
        assertEquals(vapidKey, PushController.vapidOf(RelayPushInfo(null, vapidKey)))
        assertNull(PushController.vapidOf(RelayPushInfo(null, null)))
        assertNull(PushController.vapidOf(RelayPushInfo(listOf("webpush"), "AAAA")))
    }
}
