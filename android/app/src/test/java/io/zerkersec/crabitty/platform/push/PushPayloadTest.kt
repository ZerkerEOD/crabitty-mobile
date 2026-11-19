package io.zerkersec.crabitty.platform.push

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Payload extraction (mobile.md 8.3, 18.5): the FCM `h` field and the UnifiedPush body. */
class PushPayloadTest {
    private fun bytes(n: Int) = ByteArray(n) { (it * 7 + 3).toByte() }

    @Test
    fun base64UrlRoundTripsEveryLengthRemainder() {
        for (n in 0..70) {
            val b = bytes(n)
            val s = PushPayload.encodeBase64Url(b)
            if (n == 0) {
                assertNull(PushPayload.decodeBase64Url(s))
            } else {
                assertArrayEquals("length $n", b, PushPayload.decodeBase64Url(s))
                assertEquals(java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b), s)
            }
        }
    }

    @Test
    fun decoderIsStrict() {
        assertNull("padding", PushPayload.decodeBase64Url("AAA="))
        assertNull("standard alphabet", PushPayload.decodeBase64Url("ab+/"))
        assertNull("whitespace", PushPayload.decodeBase64Url("AAAA AAAA"))
        assertNull("newline", PushPayload.decodeBase64Url("AAAA\nAAAA"))
        assertNull("4n+1 length", PushPayload.decodeBase64Url("AAAAA"))
        assertNull("non-canonical trailing bits", PushPayload.decodeBase64Url("AB"))
        assertNotNull(PushPayload.decodeBase64Url("AA"))
        assertNull("too long", PushPayload.decodeBase64Url("A".repeat(PushPayload.MAX_FIELD_CHARS + 4)))
    }

    @Test
    fun fcmDataCarriesTheFieldH() {
        val sealed = bytes(80).also { it[0] = 1 }
        val data = mapOf("h" to PushPayload.encodeBase64Url(sealed), "other" to "x")
        assertArrayEquals(sealed, PushPayload.fromFcmData(data))
    }

    @Test
    fun fcmDataWithoutUsableFieldIsDropped() {
        assertNull(PushPayload.fromFcmData(emptyMap()))
        assertNull(PushPayload.fromFcmData(mapOf("H" to PushPayload.encodeBase64Url(bytes(80)))))
        assertNull(PushPayload.fromFcmData(mapOf("h" to "")))
        assertNull(PushPayload.fromFcmData(mapOf("h" to "not base64!")))
        // Shorter than version byte + nonce + tag.
        assertNull(PushPayload.fromFcmData(mapOf("h" to PushPayload.encodeBase64Url(bytes(28)))))
        assertNotNull(PushPayload.fromFcmData(mapOf("h" to PushPayload.encodeBase64Url(bytes(29)))))
    }

    @Test
    fun noticeJsonIsCarriedAsBytes() {
        val notice = """{"v":1,"notice":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","handle":"00ff"}""".toByteArray()
        val got = PushPayload.fromFcmData(mapOf("h" to PushPayload.encodeBase64Url(notice)))
        assertArrayEquals(notice, got)
    }

    @Test
    fun unifiedPushBodyBounds() {
        assertNull(PushPayload.fromUnifiedPush(null))
        assertNull(PushPayload.fromUnifiedPush(ByteArray(0)))
        assertNull(PushPayload.fromUnifiedPush(bytes(20)))
        assertNull(PushPayload.fromUnifiedPush(bytes(PushPayload.MAX_WEBPUSH_BODY + 1)))
        val body = bytes(200)
        assertArrayEquals(body, PushPayload.fromUnifiedPush(body))
        assertNotNull(PushPayload.fromUnifiedPush(bytes(PushPayload.MAX_WEBPUSH_BODY)))
    }
}
