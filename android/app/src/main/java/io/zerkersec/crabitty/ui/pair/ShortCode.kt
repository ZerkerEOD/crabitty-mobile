package io.zerkersec.crabitty.ui.pair

/**
 * A first look at a typed short code (Phase 6 spec 7.6): 33 Crockford Base32 symbols, the last
 * one a mod-37 check symbol, hyphens allowed between groups, whitespace around the line
 * trimmed. It lets the screen say "check the code" before anything is dialled. The core decodes
 * the code again and is the authority (`pairing::short_code_decode`); this mirror follows the
 * same rules (case-insensitive, `I`/`L` read as `1`, `O` as `0`) and is tested against the Rust
 * crate's fixtures. Pure JVM code; the code is a secret and is never logged.
 */
object ShortCode {
    /** Data symbols (160 bits). */
    const val DATA_SYMBOLS = 32

    /** Symbols including the check symbol. */
    const val SYMBOLS = DATA_SYMBOLS + 1

    /** Longest input accepted, as the Rust decoder (`SHORT_INPUT_MAX`). */
    const val MAX_INPUT = 80

    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val CHECK_EXTRA = "*~\$=U"

    /** Why a code is not ready. */
    enum class Problem {
        /** Fewer than 33 symbols so far. */
        TOO_SHORT,

        /** More than 33 symbols, or longer than [MAX_INPUT]. */
        TOO_LONG,

        /** A character that is no code symbol (spaces inside the code included). */
        BAD_SYMBOL,

        /** 33 symbols whose check symbol does not match: a typo. */
        CHECK,
    }

    /** The outcome: the canonical code (upper case, grouped) or the problem. */
    sealed interface Result {
        class Ok(val code: String) : Result {
            override fun toString() = "Ok"
        }

        data class Bad(val problem: Problem, val symbols: Int) : Result
    }

    /** Symbols typed so far (hyphens and surrounding whitespace not counted). */
    fun countSymbols(input: String): Int = input.trim().count { it != '-' }

    /** Checks [input]. */
    fun check(input: String): Result {
        val s = input.trim()
        val count = countSymbols(s)
        if (s.length > MAX_INPUT) return Result.Bad(Problem.TOO_LONG, count)
        val values = ArrayList<Int>(SYMBOLS)
        for (c in s) {
            if (c == '-') continue
            if (values.size >= SYMBOLS) return Result.Bad(Problem.TOO_LONG, count)
            val v = (if (values.size == DATA_SYMBOLS) checkValue(c) else dataValue(c))
                ?: return Result.Bad(Problem.BAD_SYMBOL, count)
            values += v
        }
        if (values.size < SYMBOLS) return Result.Bad(Problem.TOO_SHORT, count)
        if (mod37(values.subList(0, DATA_SYMBOLS)) != values[DATA_SYMBOLS]) {
            return Result.Bad(Problem.CHECK, count)
        }
        return Result.Ok(format(values))
    }

    /** A sentence for [problem]. */
    fun sentence(problem: Problem, symbols: Int): String = when (problem) {
        Problem.TOO_SHORT -> "The code has $symbols of $SYMBOLS symbols."
        Problem.TOO_LONG -> "The code is too long: a code has $SYMBOLS symbols."
        Problem.BAD_SYMBOL -> "The code has a character that is not part of a code."
        Problem.CHECK -> "The code has a typo. Check it against the host's screen."
    }

    private fun dataValue(c: Char): Int? {
        val u = when (val x = c.uppercaseChar()) {
            'I', 'L' -> '1'
            'O' -> '0'
            else -> x
        }
        val i = ALPHABET.indexOf(u)
        return if (i >= 0) i else null
    }

    private fun checkValue(c: Char): Int? {
        dataValue(c)?.let { return it }
        val i = CHECK_EXTRA.indexOf(c.uppercaseChar())
        return if (i >= 0) 32 + i else null
    }

    private fun mod37(values: List<Int>): Int {
        var r = 0
        for (v in values) r = (r * 32 + v) % 37
        return r
    }

    private fun format(values: List<Int>): String {
        val sb = StringBuilder(SYMBOLS + SYMBOLS / 5)
        for ((i, v) in values.withIndex()) {
            if (i > 0 && i % 5 == 0) sb.append('-')
            sb.append(if (v < 32) ALPHABET[v] else CHECK_EXTRA[v - 32])
        }
        return sb.toString()
    }
}
