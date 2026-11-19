package io.zerkersec.crabitty.ui.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The order of the core calls that end an IME composition (mobile.md 14.1, 11.2). */
class ImeCompositionTest {
    private val calls = mutableListOf<String>()
    private val ime = ImeComposition(
        compose = { preedit, cursor -> calls += "compose $preedit $cursor" },
        commit = { text -> calls += "text $text" },
    )

    @Test
    fun finishCommitsTheTextBeforeEndingTheComposition() {
        ime.set("ni", 1)
        ime.set("nih", 1)
        ime.finish()
        assertEquals(listOf("compose ni 2", "compose nih 3", "text nih", "compose  0"), calls)
        // Nothing composing: nothing to do.
        ime.finish()
        assertEquals(4, calls.size)
    }

    @Test
    fun cursorCountsCodePoints() {
        ime.set("😀a", 1)
        assertEquals(listOf("compose 😀a 2"), calls)
    }

    @Test
    fun commitReplacesTheComposingText() {
        ime.set("teh", 1)
        ime.commitReplacing("the ")
        assertEquals(listOf("compose teh 3", "text the ", "compose  0"), calls)
        assertEquals("", ime.composing)
    }

    @Test
    fun commitWithoutCompositionOnlySendsText() {
        ime.commitReplacing("x")
        ime.commitReplacing("")
        assertEquals(listOf("text x"), calls)
    }

    @Test
    fun abandonDropsTheComposition() {
        ime.set("ab", 1)
        ime.abandon()
        assertEquals(listOf("compose ab 2", "compose  0"), calls)
        ime.abandon()
        assertTrue(calls.none { it.startsWith("text") })
    }
}
