package io.zerkersec.hermitty.ui.terminal

import android.content.ComponentCallbacks2
import io.zerkersec.hermitty.core.ConnState
import io.zerkersec.hermitty.core.CoreException
import io.zerkersec.hermitty.core.KeyCode
import io.zerkersec.hermitty.core.KeyRowItem
import io.zerkersec.hermitty.core.LinkInfo
import io.zerkersec.hermitty.core.NetworkKind
import io.zerkersec.hermitty.core.RouteKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Key row, sticky modifiers, and the small pure policies of the terminal screen. */
class KeyRowAndPolicyTest {
    @Test
    fun stickyModifierOnceThenOff() {
        val m = StickyModifier(doubleTapMs = 300)
        m.tap(0)
        assertEquals(StickyModifier.State.ONCE, m.state)
        m.consume()
        assertEquals(StickyModifier.State.OFF, m.state)
    }

    @Test
    fun stickyModifierDoubleTapLocks() {
        val m = StickyModifier(doubleTapMs = 300)
        m.tap(0)
        m.tap(200)
        assertEquals(StickyModifier.State.LOCKED, m.state)
        m.consume()
        assertEquals(StickyModifier.State.LOCKED, m.state)
        m.tap(5000)
        assertEquals(StickyModifier.State.OFF, m.state)
    }

    @Test
    fun stickyModifierSlowSecondTapTurnsOff() {
        val m = StickyModifier(doubleTapMs = 300)
        m.tap(0)
        m.tap(1000)
        assertEquals(StickyModifier.State.OFF, m.state)
    }

    @Test
    fun defaultRowMatchesTheSpec() {
        val d = KeyRow.DEFAULT
        assertEquals(KeyRowItem.Esc, d.first())
        for (item in listOf(KeyRowItem.Tab, KeyRowItem.Ctrl, KeyRowItem.Alt, KeyRowItem.Up, KeyRowItem.Down,
            KeyRowItem.Left, KeyRowItem.Right, KeyRowItem.Home, KeyRowItem.End, KeyRowItem.PageUp,
            KeyRowItem.PageDown, KeyRowItem.FunctionPage, KeyRowItem.Paste, KeyRowItem.HideKeyboard)) {
            assertTrue("$item in the default row", item in d)
        }
        for (t in listOf("|", "~", "/", "-")) assertTrue(KeyRowItem.Text(t) in d)
        assertEquals(KeyRow.DEFAULT, KeyRow.itemsOrDefault(emptyList()))
        assertEquals(KeyRow.DEFAULT, KeyRow.itemsOrDefault(null))
        assertEquals(listOf(KeyRowItem.Esc), KeyRow.itemsOrDefault(listOf(KeyRowItem.Esc)))
    }

    @Test
    fun actionsAndNames() {
        assertEquals(KeyRowAction.SendKey(KeyCode.Escape), KeyRow.action(KeyRowItem.Esc))
        assertEquals(KeyRowAction.SendKey(KeyCode.PageDown), KeyRow.action(KeyRowItem.PageDown))
        assertEquals(KeyRowAction.ToggleCtrl, KeyRow.action(KeyRowItem.Ctrl))
        assertEquals(KeyRowAction.SendText("|"), KeyRow.action(KeyRowItem.Text("|")))
        assertEquals("Control", KeyRow.spokenName(KeyRowItem.Ctrl))
        assertEquals("Escape", KeyRow.spokenName(KeyRowItem.Esc))
        assertEquals("Vertical bar", KeyRow.spokenName(KeyRowItem.Text("|")))
        // Every item has a label and a spoken name.
        for (item in KeyRow.DEFAULT) {
            assertTrue(KeyRow.label(item).isNotBlank())
            assertTrue(KeyRow.spokenName(item).isNotBlank())
        }
    }

    @Test
    fun functionPageIsF1ToF12() {
        assertEquals(12, KeyRow.FUNCTION_PAGE.size)
        assertEquals("F1", KeyRow.functionLabel(KeyRow.FUNCTION_PAGE.first()))
        assertEquals("F12", KeyRow.functionLabel(KeyRow.FUNCTION_PAGE.last()))
        assertEquals("Function 5", KeyRow.functionSpokenName(KeyCode.F(5u)))
    }

    @Test
    fun fontSizeIsClampedAndRounded() {
        assertEquals(6f, FontSize.clamp(1f))
        assertEquals(32f, FontSize.clamp(100f))
        assertEquals(12.5f, FontSize.clamp(12.4f))
        assertEquals(12f, FontSize.clamp(12.2f))
        assertEquals(FontSize.DEFAULT, FontSize.clamp(Float.NaN))
    }

    @Test
    fun linksOpenOnlyForAllowedSchemes() {
        assertTrue(LinkPolicy.canOpen(LinkInfo("https://example.org/a", openable = true, explicit = true)))
        assertTrue(LinkPolicy.canOpen(LinkInfo("HTTP://example.org", openable = true, explicit = false)))
        assertTrue(LinkPolicy.canOpen(LinkInfo("mailto:a@example.org", openable = true, explicit = true)))
        assertFalse(LinkPolicy.canOpen(LinkInfo("file:///etc/passwd", openable = true, explicit = true)))
        assertFalse(LinkPolicy.canOpen(LinkInfo("intent://x#Intent;end", openable = true, explicit = true)))
        assertFalse(LinkPolicy.canOpen(LinkInfo("https://example.org", openable = false, explicit = true)))
        assertFalse(LinkPolicy.canOpen(LinkInfo("no-scheme", openable = true, explicit = true)))
    }

    @Test
    fun trimLevels() {
        @Suppress("DEPRECATION")
        run {
            assertFalse(TrimPolicy.dropsCaches(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
            assertTrue(TrimPolicy.dropsCaches(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
            assertTrue(TrimPolicy.dropsCaches(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
            assertFalse(TrimPolicy.dropsCaches(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
            assertTrue(TrimPolicy.dropsCaches(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
            assertTrue(TrimPolicy.dropsCaches(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
        }
    }

    @Test
    fun roamingReportsChangesOnly() {
        val t = RoamingTracker()
        assertEquals(NetworkKind.WIFI, t.changed(1, NetworkKind.WIFI))
        assertNull(t.changed(1, NetworkKind.WIFI)) // capability noise on the same network
        assertEquals(NetworkKind.CELLULAR, t.changed(2, NetworkKind.CELLULAR)) // roamed
        assertNull(t.lost(1)) // the old network going away later is not news
        assertEquals(NetworkKind.NONE, t.lost(2))
        assertNull(t.lost(2))
        assertEquals(NetworkKind.WIFI, t.changed(3, NetworkKind.WIFI))
        assertEquals(NetworkKind.WIFI, t.changed(4, NetworkKind.WIFI)) // another Wi-Fi: new sockets needed
        assertEquals(NetworkKind.WIFI, RoamingTracker.kindOf(wifi = true, cellular = true))
        assertEquals(NetworkKind.CELLULAR, RoamingTracker.kindOf(wifi = false, cellular = true))
        assertEquals(NetworkKind.OTHER, RoamingTracker.kindOf(wifi = false, cellular = false))
    }

    @Test
    fun stateLines() {
        assertEquals(TerminalText.CONNECTING, TerminalText.state(null, 0, null))
        assertEquals(TerminalText.LIVE_DIRECT, TerminalText.state(ConnState.Live(RouteKind.DIRECT), 0, null))
        assertEquals(TerminalText.LIVE_HOSTED, TerminalText.state(ConnState.Live(RouteKind.HOSTED), 0, null))
        assertEquals("Reconnecting in 3 s", TerminalText.state(ConnState.Reconnecting(2u, 2500u), 1000, 3500))
        assertEquals(TerminalText.RECONNECTING, TerminalText.state(ConnState.Reconnecting(2u, 2500u), 4000, 3500))
        assertEquals(TerminalText.PAUSED, TerminalText.state(ConnState.Paused, 0, null))
        assertEquals(TerminalText.DETACHED, TerminalText.state(ConnState.Detached, 0, null))
        assertEquals(TerminalText.ENDED, TerminalText.state(ConnState.Ended("bye"), 0, null))
    }

    @Test
    fun errorsArePlainSentencesWithoutServiceText() {
        val secret = "relay said: internal detail 1234"
        val sentences = listOf(
            CoreException.Invalid(secret), CoreException.Unreachable(secret), CoreException.Refused(secret),
            CoreException.KeyChanged("ab"), CoreException.Expired(secret), CoreException.Exists(secret),
            CoreException.Limited(secret), CoreException.ReadOnly(), CoreException.NotPaired("ab"),
            CoreException.Platform(secret), CoreException.Storage(secret), CoreException.NotImplemented(),
            CoreException.Internal(secret), IllegalStateException(secret),
        ).map { TerminalText.error(it) }
        for (s in sentences) {
            assertFalse(s, s.contains(secret))
            assertTrue(s, s.endsWith("."))
        }
    }

    @Test
    fun smallTexts() {
        assertEquals("Paste 1 line?", TerminalText.pasteLines(1u))
        assertEquals("Paste 3 lines?", TerminalText.pasteLines(3u))
        assertEquals(TerminalText.SEARCH_NONE, TerminalText.searchPosition(0u, 0u, true))
        assertEquals("2 of 7", TerminalText.searchPosition(2u, 7u, true))
        assertEquals("Tab 1", TerminalText.tabTitle(0u, " "))
        assertEquals("build", TerminalText.tabTitle(0u, "build"))
    }

    @Test
    fun newSessionArgument() {
        val fresh = TerminalArgs.of("h", io.zerkersec.hermitty.ui.app.TerminalTarget.New(null))
        assertTrue(fresh.isNew)
        assertEquals(io.zerkersec.hermitty.core.AttachTarget.New(null), fresh.target)
        assertEquals(
            io.zerkersec.hermitty.core.AttachTarget.New("build"),
            TerminalArgs.of("h", io.zerkersec.hermitty.ui.app.TerminalTarget.New("build")).target,
        )
        assertEquals(
            io.zerkersec.hermitty.core.AttachTarget.Existing("ab12"),
            TerminalArgs.of("h", io.zerkersec.hermitty.ui.app.TerminalTarget.Existing("ab12")).target,
        )
    }
}
