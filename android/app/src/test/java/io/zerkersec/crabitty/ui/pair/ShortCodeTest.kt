package io.zerkersec.crabitty.ui.pair

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM test of the local short-code check against the Rust crate's fixtures
 * (`crates/pairing/tests/fixtures/codes.json`, short_valid and short_invalid).
 */
class ShortCodeTest {
    private val valid = listOf(
        "00000-00000-00000-00000-00000-00000-000",
        "ZZZZZ-ZZZZZ-ZZZZZ-ZZZZZ-ZZZZZ-ZZZZZ-ZZ8",
        "VTPVX-VXTR7-4CZNP-XWKNZ-5Y800-W71A7-13Q",
        "04106-16SW3-KYXXF-W0C51-260Z4-RPK8E-T2Y",
    )

    @Test
    fun fixtureCodesPassAndComeBackCanonical() {
        for (c in valid) {
            val r = ShortCode.check(c)
            assertTrue(c, r is ShortCode.Result.Ok)
            assertEquals(c, (r as ShortCode.Result.Ok).code)
        }
    }

    @Test
    fun typedSpellingsPass() {
        val c = "04106-16SW3-KYXXF-W0C51-260Z4-RPK8E-T2Y"
        for (typed in listOf(
            c.replace("-", ""),
            c.lowercase(),
            "  $c  ",
            c.replace('0', 'o').replace('1', 'l'),
            "0410-616SW-3KYXX-FW0C5-1260Z-4RPK8-ET2Y",
        )) {
            val r = ShortCode.check(typed)
            assertTrue(typed, r is ShortCode.Result.Ok)
            assertEquals(c, (r as ShortCode.Result.Ok).code)
        }
    }

    @Test
    fun fixtureRefusals() {
        val cases = mapOf(
            "" to ShortCode.Problem.TOO_SHORT,
            "0410616SW3KYXXFW0C51260Z4RPK8ET2" to ShortCode.Problem.TOO_SHORT,
            "0410616SW3KYXXFW0C51260Z4RPK8ET2Y0" to ShortCode.Problem.TOO_LONG,
            "0410616SW3KYXXFW0C51260Z4RPK8ET20" to ShortCode.Problem.CHECK,
            "0410616SW3AYXXFW0C51260Z4RPK8ET2Y" to ShortCode.Problem.CHECK,
            "U410616SW3KYXXFW0C51260Z4RPK8ET2Y" to ShortCode.Problem.BAD_SYMBOL,
            "041*616SW3KYXXFW0C51260Z4RPK8ET2Y" to ShortCode.Problem.BAD_SYMBOL,
            "04106 16SW3-KYXXF-W0C51-260Z4-RPK8E-T2Y" to ShortCode.Problem.BAD_SYMBOL,
            "0410616SW3KYXXFW0C51260Z4RPK8ET2Ä" to ShortCode.Problem.BAD_SYMBOL,
            "04106-16SW3-KYXXF-W0C51-260Z4-RPK8E-T2Y" + "-".repeat(60) to ShortCode.Problem.TOO_LONG,
        )
        for ((code, problem) in cases) {
            val r = ShortCode.check(code)
            assertTrue(code, r is ShortCode.Result.Bad)
            assertEquals(code, problem, (r as ShortCode.Result.Bad).problem)
        }
    }

    @Test
    fun everySingleSubstitutionIsCaught() {
        val flat = valid[3].replace("-", "")
        val alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        for (i in 0 until flat.length - 1) {
            for (sub in alphabet) {
                if (flat[i] == sub) continue
                val s = flat.substring(0, i) + sub + flat.substring(i + 1)
                assertTrue("$i $sub", ShortCode.check(s) is ShortCode.Result.Bad)
            }
        }
    }

    @Test
    fun countAndSentences() {
        assertEquals(10, ShortCode.countSymbols(" 04106-16SW3 "))
        assertEquals("The code has 10 of 33 symbols.", ShortCode.sentence(ShortCode.Problem.TOO_SHORT, 10))
    }
}
