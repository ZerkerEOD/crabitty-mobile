package io.zerkersec.hermitty.platform.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The relay's `GET /v1/push/providers` and `GET /v1/push/vapid` (mobile.md 18.5). */
class RelayPushProbeTest {
    private val vapidKey = PushPayload.encodeBase64Url(ByteArray(65) { if (it == 0) 4 else 9 })

    @Test
    fun relayBaseDropsCredentialAndQuery() {
        assertEquals("https://relay.example.org", RelayPushProbe.relayBase("https://relay.example.org/"))
        assertEquals("https://relay.example.org/r", RelayPushProbe.relayBase("https://secret@Relay.Example.org/r/?q=1#f"))
        assertEquals("https://relay.example.org", RelayPushProbe.relayBase("https://••••@relay.example.org"))
        assertEquals("https://relay.example.org:8443", RelayPushProbe.relayBase(" https://relay.example.org:8443 "))
        assertNull(RelayPushProbe.relayBase("http://relay.example.org"))
        assertNull(RelayPushProbe.relayBase("https://"))
        assertNull(RelayPushProbe.relayBase("relay.example.org"))
    }

    @Test
    fun parsesAnswers() {
        assertEquals(setOf("fcm", "webpush"), RelayPushProbe.parseProviders("""{"providers":["fcm","webpush"]}"""))
        assertEquals(emptySet<String>(), RelayPushProbe.parseProviders("""{"providers":[]}"""))
        assertNull(RelayPushProbe.parseProviders("""{"providers":"fcm"}"""))
        assertNull(RelayPushProbe.parseProviders("""{"providers":[1]}"""))
        assertNull(RelayPushProbe.parseProviders("""not json"""))
        assertEquals(vapidKey, RelayPushProbe.parseVapid("""{"key":"$vapidKey"}"""))
        assertNull(RelayPushProbe.parseVapid("""{"key":"AAAA"}"""))
        assertNull(RelayPushProbe.parseVapid("""{"key":"$vapidKey","key":"$vapidKey"}"""))
    }

    @Test
    fun fetchesTheRoutesUnderTheBase() {
        val asked = mutableListOf<String>()
        val probe = RelayPushProbe { url ->
            asked += url
            when {
                url.endsWith("/v1/push/providers") -> """{"providers":["webpush"]}"""
                url.endsWith("/v1/push/vapid") -> """{"key":"$vapidKey"}"""
                else -> null
            }
        }
        assertEquals(setOf("webpush"), probe.providers("https://cred@relay.example.org/base"))
        assertEquals(vapidKey, probe.vapid("https://cred@relay.example.org/base"))
        assertEquals(
            listOf("https://relay.example.org/base/v1/push/providers", "https://relay.example.org/base/v1/push/vapid"),
            asked,
        )
        assertNull(RelayPushProbe { null }.vapid("https://relay.example.org"))
        assertNull(probe.providers("http://relay.example.org"))
    }

    @Test
    fun miniJsonIsStrict() {
        assertEquals(mapOf("a" to listOf(1.0, true, MiniJson.NULL, "x")), MiniJson.parse("""{"a":[1,true,null,"x"]}"""))
        assertNull(MiniJson.parse("""{"a":1"""))
        assertNull(MiniJson.parse("""{"a":1} x"""))
        assertNull(MiniJson.parse("""{'a':1}"""))
        assertNull(MiniJson.parse("[".repeat(40) + "]".repeat(40)))
        assertEquals("é/", MiniJson.parse("\"\\u00e9\\/\""))
    }
}
