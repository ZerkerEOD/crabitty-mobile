package io.zerkersec.hermitty.platform.push

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import javax.net.ssl.HttpsURLConnection

/**
 * The relay's two unsigned push routes (mobile.md 18.5), read before a registration:
 * `GET /v1/push/providers` → `{"providers":[<enabled names>]}` tells the settings screen
 * whether the user's relay delivers through the chosen provider, and `GET /v1/push/vapid` →
 * `{"key":<base64url 65 B>}` is the VAPID public key handed to a UnifiedPush distributor
 * (8.4). Both are advisory: hosts may use another relay than the user's (8.2 step 4), and a
 * failure here never blocks a registration (`MobileCore.pushRegister` does the real one).
 *
 * The interface of section 11 has no call for these routes, so this class fetches them with
 * the platform's HTTPS stack (the platform trust store, as `PlatformTrust` uses). Only `https`
 * is used, no redirects, no caches or cookies, a 15 s deadline (7.6) and a 4 KiB body cap.
 * The relay URL's credential is never sent: the routes are unsigned and the URL the core hands
 * the shell is the redacted one, whose user information is dropped here.
 */
class RelayPushProbe(
    private val fetch: (url: String) -> String? = ::httpsGet,
) {
    /** The provider names the relay has enabled, or null when unknown. */
    fun providers(relayUrl: String): Set<String>? {
        val base = relayBase(relayUrl) ?: return null
        return parseProviders(fetch("$base/v1/push/providers") ?: return null)
    }

    /** The relay's VAPID public key (base64url, 65 bytes decoded), or null. */
    fun vapid(relayUrl: String): String? {
        val base = relayBase(relayUrl) ?: return null
        return parseVapid(fetch("$base/v1/push/vapid") ?: return null)
    }

    companion object {
        /** Wire names of the relay's providers (18.5). */
        const val PROVIDER_FCM = "fcm"
        const val PROVIDER_WEBPUSH = "webpush"

        private const val TIMEOUT_MS = 15_000
        private const val MAX_BODY = 4096

        /**
         * `scheme://host[:port][/path]` of a relay URL without user information, query or
         * fragment and without a trailing slash; null unless the scheme is `https`. The
         * redacted form `https://••••@host` the core shows (5.8) is accepted: the part before
         * the last `@` of the authority is dropped.
         */
        fun relayBase(relayUrl: String): String? {
            val t = relayUrl.trim()
            if (!t.regionMatches(0, "https://", 0, 8, ignoreCase = true)) return null
            val rest = t.substring(8).substringBefore('#').substringBefore('?')
            val slash = rest.indexOf('/')
            var authority = if (slash < 0) rest else rest.substring(0, slash)
            val path = if (slash < 0) "" else rest.substring(slash).trimEnd('/')
            authority = authority.substringAfterLast('@')
            if (authority.isEmpty() || authority.any { it <= ' ' || it.code > 0x7E }) return null
            if (path.any { it <= ' ' || it.code > 0x7E }) return null
            return "https://" + authority.lowercase() + path
        }

        /** `{"providers":[...]}` → the names; null when the answer has another shape. */
        fun parseProviders(body: String): Set<String>? {
            val root = MiniJson.parse(body) as? Map<*, *> ?: return null
            val list = root["providers"] as? List<*> ?: return null
            if (list.size > 16) return null
            return list.map { it as? String ?: return null }.toSet()
        }

        /** `{"key":"<base64url 65 B>"}` → the key when it is an uncompressed P-256 point. */
        fun parseVapid(body: String): String? {
            val root = MiniJson.parse(body) as? Map<*, *> ?: return null
            val key = root["key"] as? String ?: return null
            return if (WebPushToken.p256dhAcceptable(key)) key else null
        }

        /** Plain GET over the platform's HTTPS; null on any failure or a non-200 answer. */
        fun httpsGet(url: String): String? {
            var conn: HttpURLConnection? = null
            return try {
                conn = URI(url).toURL().openConnection() as? HttpsURLConnection ?: return null
                conn.instanceFollowRedirects = false
                conn.useCaches = false
                conn.connectTimeout = TIMEOUT_MS
                conn.readTimeout = TIMEOUT_MS
                conn.requestMethod = "GET"
                conn.setRequestProperty("Accept", "application/json")
                if (conn.responseCode != 200) return null
                conn.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        if (out.size() + n > MAX_BODY) return null
                        out.write(buf, 0, n)
                    }
                    out.toString("UTF-8")
                }
            } catch (_: IOException) {
                null
            } catch (_: RuntimeException) {
                // Malformed URL as IllegalArgumentException, SecurityException without INTERNET.
                null
            } finally {
                conn?.disconnect()
            }
        }
    }
}
