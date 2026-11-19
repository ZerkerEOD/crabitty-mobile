package io.zerkersec.crabitty.ui.terminal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Read new output" (mobile.md 14.4): what is announced between two readings. */
class OutputDiffTest {
    @Test
    fun sameScreenSaysNothing() {
        assertEquals("", OutputDiff.newText("$ ls\na b\n", "$ ls\na b\n"))
        assertEquals("", OutputDiff.newText("$ ls  \n\n", "$ ls\n"))
    }

    @Test
    fun rowsBelowTheOldOnesAreNew() {
        assertEquals("a b\n$", OutputDiff.newText("$ ls\n\n\n", "$ ls\na b\n$\n"))
    }

    @Test
    fun aScrolledScreenAnnouncesOnlyTheNewRows() {
        val old = "one\ntwo\nthree\nfour"
        val new = "three\nfour\nfive\nsix"
        assertEquals("five\nsix", OutputDiff.newText(old, new))
    }

    @Test
    fun anEditedPromptLineIsReadAgain() {
        assertEquals("$ ls -l", OutputDiff.newText("out\n$ ls", "out\n$ ls -l"))
    }

    @Test
    fun aClearedScreenIsNewAsAWhole() {
        assertEquals("top\nbottom", OutputDiff.newText("x\ny", "top\n\nbottom"))
    }

    @Test
    fun longOutputKeepsItsEnd() {
        val new = (1..1000).joinToString("\n") { "row $it" }
        val said = OutputDiff.newText("", new)
        assertEquals(OutputDiff.MAX_CHARS, said.length)
        assertTrue(said.endsWith("row 1000"))
    }
}
