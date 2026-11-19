package io.zerkersec.crabitty.platform.push

/**
 * JSON string quoting for the Web Push token this package writes ([WebPushToken]). Pure Kotlin:
 * `org.json` is a stub in JVM unit tests. The relay's push routes are read by the core
 * (`MobileCore.relayPushInfo`), so nothing here parses JSON.
 */
internal object MiniJson {
    /** `s` as a JSON string literal (quotes included); escapes control characters. */
    fun quote(s: String): String {
        val sb = StringBuilder(s.length + 2).append('"')
        for (c in s) {
            when (c) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> if (c < ' ' || c == ' ' || c == ' ') {
                    sb.append("\\u").append(String.format("%04x", c.code))
                } else {
                    sb.append(c)
                }
            }
        }
        return sb.append('"').toString()
    }
}
