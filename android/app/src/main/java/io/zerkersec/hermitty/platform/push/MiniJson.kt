package io.zerkersec.hermitty.platform.push

/**
 * A small strict JSON reader and string quoting for the two relay answers this package reads
 * (`GET /v1/push/providers`, `GET /v1/push/vapid`) and the Web Push token it writes. Pure
 * Kotlin: `org.json` is a stub in JVM unit tests. Values: Map, List, String, Double, Boolean,
 * null ([NULL]). Depth and size are bounded by the caller's body cap and [MAX_DEPTH].
 */
internal object MiniJson {
    /** Stands for JSON null inside parsed values. */
    object NULL

    private const val MAX_DEPTH = 16

    /** Parses one JSON value spanning the whole text, or returns null when it is not JSON. */
    fun parse(text: String): Any? = try {
        val p = Parser(text)
        p.skipWs()
        val v = p.value(0)
        p.skipWs()
        if (p.pos != text.length) null else v
    } catch (_: IllegalArgumentException) {
        null
    }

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

    private class Parser(val s: String) {
        var pos = 0

        fun fail(): Nothing = throw IllegalArgumentException("json")

        fun skipWs() {
            while (pos < s.length && (s[pos] == ' ' || s[pos] == '\n' || s[pos] == '\r' || s[pos] == '\t')) pos++
        }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH || pos >= s.length) fail()
            return when (s[pos]) {
                '{' -> obj(depth)
                '[' -> arr(depth)
                '"' -> str()
                't' -> word("true", true)
                'f' -> word("false", false)
                'n' -> word("null", NULL)
                else -> num()
            }
        }

        fun word(w: String, v: Any): Any {
            if (!s.startsWith(w, pos)) fail()
            pos += w.length
            return v
        }

        fun obj(depth: Int): Map<String, Any?> {
            pos++ // {
            val m = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < s.length && s[pos] == '}') { pos++; return m }
            while (true) {
                skipWs()
                if (pos >= s.length || s[pos] != '"') fail()
                val k = str()
                if (m.containsKey(k)) fail() // duplicate members are refused
                skipWs()
                if (pos >= s.length || s[pos] != ':') fail()
                pos++
                skipWs()
                m[k] = value(depth + 1)
                skipWs()
                if (pos >= s.length) fail()
                when (s[pos++]) {
                    ',' -> continue
                    '}' -> return m
                    else -> fail()
                }
            }
        }

        fun arr(depth: Int): List<Any?> {
            pos++ // [
            val l = ArrayList<Any?>()
            skipWs()
            if (pos < s.length && s[pos] == ']') { pos++; return l }
            while (true) {
                skipWs()
                l.add(value(depth + 1))
                skipWs()
                if (pos >= s.length) fail()
                when (s[pos++]) {
                    ',' -> continue
                    ']' -> return l
                    else -> fail()
                }
            }
        }

        fun str(): String {
            pos++ // "
            val sb = StringBuilder()
            while (true) {
                if (pos >= s.length) fail()
                val c = s[pos++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (pos >= s.length) fail()
                        when (s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) fail()
                                val code = s.substring(pos, pos + 4).toIntOrNull(16) ?: fail()
                                sb.append(code.toChar())
                                pos += 4
                            }
                            else -> fail()
                        }
                    }
                    c < ' ' -> fail()
                    else -> sb.append(c)
                }
            }
        }

        fun num(): Double {
            val start = pos
            if (pos < s.length && s[pos] == '-') pos++
            while (pos < s.length && (s[pos].isDigit() || s[pos] in ".eE+-")) pos++
            if (pos == start) fail()
            return s.substring(start, pos).toDoubleOrNull() ?: fail()
        }
    }
}
