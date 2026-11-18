package io.zerkersec.hermitty.platform.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The `webpush` token (mobile.md 8.4): compact JSON with endpoint, p256dh, auth. */
class WebPushTokenTest {
    private val point = PushPayload.encodeBase64Url(ByteArray(65) { if (it == 0) 4 else it.toByte() })
    private val auth = PushPayload.encodeBase64Url(ByteArray(16) { it.toByte() })

    @Test
    fun buildsCompactJsonInOrder() {
        val token = WebPushToken.build("https://push.example.org/up/abc?x=1", point, auth)
        assertEquals("""{"endpoint":"https://push.example.org/up/abc?x=1","p256dh":"$point","auth":"$auth"}""", token)
        val parsed = MiniJson.parse(token!!) as Map<*, *>
        assertEquals(listOf("endpoint", "p256dh", "auth"), parsed.keys.toList())
    }

    @Test
    fun endpointRules() {
        assertTrue(WebPushToken.endpointAcceptable("https://push.example.org/x"))
        assertTrue(WebPushToken.endpointAcceptable("https://push.example.org:8443/x"))
        assertTrue(WebPushToken.endpointAcceptable("https://[2001:db8::1]:443/x"))
        assertTrue(WebPushToken.endpointAcceptable("HTTPS://push.example.org"))
        assertFalse(WebPushToken.endpointAcceptable("http://push.example.org/x"))
        assertFalse(WebPushToken.endpointAcceptable("https://user@push.example.org/x"))
        assertFalse(WebPushToken.endpointAcceptable("https:///x"))
        assertFalse(WebPushToken.endpointAcceptable("https://push.example.org/x#frag"))
        assertFalse(WebPushToken.endpointAcceptable("https://push.example.org/a b"))
        assertFalse(WebPushToken.endpointAcceptable("https://push.example.org:0/x"))
        assertFalse(WebPushToken.endpointAcceptable("https://push.example.org:99999/x"))
        assertFalse(WebPushToken.endpointAcceptable("https://push.example.org:12a/x"))
        assertFalse(WebPushToken.endpointAcceptable("https://exämple.org/x"))
        assertFalse(WebPushToken.endpointAcceptable("https://e.org/" + "a".repeat(WebPushToken.MAX_ENDPOINT_CHARS)))
        assertFalse(WebPushToken.endpointAcceptable(""))
    }

    @Test
    fun keysAreChecked() {
        val compressed = PushPayload.encodeBase64Url(ByteArray(65) { if (it == 0) 2 else 1 })
        assertNull(WebPushToken.build("https://e.org/x", compressed, auth))
        assertNull(WebPushToken.build("https://e.org/x", PushPayload.encodeBase64Url(ByteArray(64) { 4 }), auth))
        assertNull(WebPushToken.build("https://e.org/x", point, PushPayload.encodeBase64Url(ByteArray(15))))
        assertNull(WebPushToken.build("https://e.org/x", "$point=", auth))
    }

    @Test
    fun quotingEscapes() {
        assertEquals("\"a\\\"b\\\\c\\n\\u0001\"", MiniJson.quote("a\"b\\c\n\u0001"))
    }
}
