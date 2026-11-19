package io.zerkersec.crabitty.ui.terminal

import io.zerkersec.crabitty.core.AgentsChannel
import io.zerkersec.crabitty.core.AgentsEvents
import io.zerkersec.crabitty.core.AttachOptions
import io.zerkersec.crabitty.core.AttachTarget
import io.zerkersec.crabitty.core.ClipboardRequest
import io.zerkersec.crabitty.core.ConnState
import io.zerkersec.crabitty.core.CoreException
import io.zerkersec.crabitty.ui.app.HostRevoked
import io.zerkersec.crabitty.core.DeviceRole
import io.zerkersec.crabitty.core.KeyCode
import io.zerkersec.crabitty.core.KeyRowItem
import io.zerkersec.crabitty.core.LastView
import io.zerkersec.crabitty.core.LayoutSummary
import io.zerkersec.crabitty.core.LinkInfo
import io.zerkersec.crabitty.core.Modifiers
import io.zerkersec.crabitty.core.PaneSummary
import io.zerkersec.crabitty.core.PasteOutcome
import io.zerkersec.crabitty.core.Point
import io.zerkersec.crabitty.core.PromptInfo
import io.zerkersec.crabitty.core.RenderSurface
import io.zerkersec.crabitty.core.RouteKind
import io.zerkersec.crabitty.core.SearchState
import io.zerkersec.crabitty.core.SelectionHandle
import io.zerkersec.crabitty.core.SelectionInfo
import io.zerkersec.crabitty.core.TabSummary
import io.zerkersec.crabitty.core.TapOutcome
import io.zerkersec.crabitty.core.TerminalEvents
import io.zerkersec.crabitty.core.TerminalSessionInterface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import io.zerkersec.crabitty.core.KeyEvent as CoreKeyEvent

/** The terminal screen's logic against a fake core and a fake session (mobile.md 5.5, 12, 14.1). */
class TerminalControllerTest {
    private val host = "0123456789abcdef0123456789abcdef"
    private val none = Modifiers(shift = false, ctrl = false, alt = false, meta = false)

    private class FakeSession(var role: DeviceRole = DeviceRole.READ_WRITE) : TerminalSessionInterface {
        val calls = mutableListOf<String>()
        val keys = mutableListOf<CoreKeyEvent>()
        val texts = mutableListOf<String>()
        var tapOutcome: TapOutcome = TapOutcome.Nothing
        var pasteOutcome: PasteOutcome = PasteOutcome.Sent
        var selection: String? = null
        var attachSurfaceError: Exception? = null

        override fun allowClipboard(allow: Boolean) { calls += "allowClipboard $allow" }
        override fun answerPrompt(id: ULong, accept: Boolean) { calls += "answerPrompt $id $accept" }
        override fun attachSurface(surface: RenderSurface) {
            attachSurfaceError?.let { throw it }
            calls += "attachSurface"
        }
        override fun clearSelection() { calls += "clearSelection" }
        override fun compose(preedit: String, cursor: UInt) { calls += "compose $preedit $cursor" }
        override fun deleteBackward(chars: UInt) { calls += "deleteBackward $chars" }
        override fun detach() { calls += "detach" }
        override fun detachSurface() { calls += "detachSurface" }
        override fun doubleTap(at: Point) { calls += "doubleTap" }
        override fun focusPane(pane: ULong) { calls += "focusPane $pane" }
        override fun key(event: CoreKeyEvent): Boolean {
            keys += event
            return true
        }
        override fun layout(): LayoutSummary = LayoutSummary(
            sessionName = "work",
            role = role,
            tabs = listOf(
                TabSummary(0u, "one", active = true, panes = listOf(PaneSummary(7u, "sh", 80u, 24u, focused = true, exited = false))),
            ),
        )
        override fun linkAt(at: Point): LinkInfo? = null
        override fun longPress(at: Point) { calls += "longPress" }
        override fun moveHandle(handle: SelectionHandle, to: Point) { calls += "moveHandle $handle" }
        override fun nextPane(forward: Boolean) { calls += "nextPane $forward" }
        override fun openAgents(events: AgentsEvents): AgentsChannel = throw CoreException.NotImplemented()
        override fun paste(text: String): PasteOutcome {
            calls += "paste $text"
            return pasteOutcome
        }
        override fun pasteConfirmed(text: String) { calls += "pasteConfirmed $text" }
        override fun scroll(pixels: Float) { calls += "scroll $pixels" }
        override fun search(query: String, backwards: Boolean): SearchState {
            calls += "search $query $backwards"
            return SearchState(1u, 3u, true)
        }
        override fun searchEnd() { calls += "searchEnd" }
        override fun selectAll() { calls += "selectAll" }
        override fun selectTab(index: UInt) { calls += "selectTab $index" }
        override fun selectionText(): String? = selection
        override fun setFollow(follow: Boolean) { calls += "setFollow $follow" }
        override fun setFontSize(points: Float) { calls += "setFontSize $points" }
        override fun state(): ConnState = ConnState.Live(RouteKind.DIRECT)
        override fun tap(at: Point): TapOutcome = tapOutcome
        override fun text(text: String) { texts += text }
        var screen = "screen"
        override fun visibleText(): String = screen
    }

    private class FakeCore : TerminalCoreAccess {
        var role: DeviceRole? = DeviceRole.READ_WRITE
        var failWith: Exception? = null
        var lastView: LastView? = null
        var readNewOutput = false
        val attaches = mutableListOf<Pair<AttachOptions, TerminalEvents>>()
        val sessions = mutableListOf<FakeSession>()
        val savedFontSizes = mutableListOf<Float>()

        override suspend fun attach(host: String, options: AttachOptions, events: TerminalEvents): TerminalSessionInterface {
            failWith?.let { throw it }
            attaches += options to events
            return FakeSession(role ?: DeviceRole.READ_WRITE).also { sessions += it }
        }

        override fun role(host: String): DeviceRole? = role
        override fun keyRow(): List<KeyRowItem> = KeyRow.DEFAULT
        override fun fontSize(): Float = 12f
        override fun saveFontSize(points: Float) { savedFontSizes += points }
        override fun secureScreen(): Boolean = true
        override fun clipboardClear(): Boolean = true
        override fun lastView(): LastView? = lastView
        override fun readNewOutput(): Boolean = readNewOutput
    }

    private val core = FakeCore()
    private lateinit var scope: CoroutineScope
    private val effects = mutableListOf<TerminalEffect>()
    private var now = 0L

    /** [session] null: a new session. */
    private fun controller(session: String? = "ab12"): TerminalController {
        val c = TerminalController(TerminalArgs(host, session), core, scope, post = { it() }, clock = { now })
        scope.launch { c.effects.collect { effects += it } }
        c.start()
        return c
    }

    private val TerminalController.fake: FakeSession get() = core.sessions.last()
    private val events: TerminalEvents get() = core.attaches.last().second

    @Before
    fun setUp() {
        scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun attachesExistingSessionAndShowsLayout() {
        val c = controller()
        val options = core.attaches.single().first
        assertEquals(AttachTarget.Existing("ab12"), options.target)
        assertFalse(options.readOnly)
        assertTrue(options.follow)
        assertFalse(options.detachOthers)
        val st = c.state.value
        assertEquals(TerminalPhase.Attached, st.phase)
        assertEquals("work", st.sessionName)
        assertEquals(ConnState.Live(RouteKind.DIRECT), st.conn)
        assertFalse(st.readOnly)
    }

    @Test
    fun newSessionTarget() {
        controller(null)
        assertEquals(AttachTarget.New(null), core.attaches.single().first.target)
    }

    @Test
    fun stubCoreGivesAPlainSentenceAndRetry() {
        core.failWith = CoreException.NotImplemented()
        val c = controller()
        val phase = c.state.value.phase
        assertTrue(phase is TerminalPhase.Failed)
        phase as TerminalPhase.Failed
        assertEquals(TerminalText.error(CoreException.NotImplemented()), phase.message)
        assertTrue(phase.canRetry)
        // Input and gestures without a session do nothing and do not throw.
        assertFalse(c.key(KeyCode.Enter, none, repeat = false, release = false, hardware = true))
        c.commitText("x")
        c.gesture(Gesture.Tap(Point(1f, 1f)))
        core.failWith = null
        c.retry()
        assertEquals(TerminalPhase.Attached, c.state.value.phase)
    }

    @Test
    fun keyboardComesBackOnlyIfItWasShowingWhenTheUserLeft() {
        val c = controller()
        // Never shown: returning keeps it hidden (5.5: the keyboard waits for a tap).
        assertFalse(c.keyboardOnReturn())
        c.keyboardVisibility(true)
        assertTrue(c.keyboardOnReturn())
        // The user closed it before leaving: hidden stays hidden.
        c.keyboardVisibility(false)
        assertFalse(c.keyboardOnReturn())
    }

    @Test
    fun keyboardDoesNotComeBackWhenTypingIsNotAllowed() {
        core.role = DeviceRole.READ_ONLY
        val c = controller()
        c.keyboardVisibility(true)
        assertFalse(c.keyboardOnReturn())
    }

    @Test
    fun readOnlyRoleRefusesInputLocally() {
        core.role = DeviceRole.READ_ONLY
        val c = controller()
        // The stored role is only a hint: the attach does not pin read-only (the core decides).
        assertFalse(core.attaches.single().first.readOnly)
        assertTrue(c.state.value.readOnly)
        assertFalse(c.key(KeyCode.Character("a"), none, repeat = false, release = false, hardware = true))
        c.commitText("rm -rf")
        c.compose("x", 1)
        c.deleteBackward(1)
        c.paste("text")
        c.fake.tapOutcome = TapOutcome.ShowKeyboard
        c.gesture(Gesture.Tap(Point(1f, 1f)))
        assertTrue(c.fake.keys.isEmpty())
        assertTrue(c.fake.texts.isEmpty())
        assertTrue(c.fake.calls.none { it.startsWith("paste") || it.startsWith("compose") || it.startsWith("delete") })
        assertFalse(TerminalEffect.ShowKeyboard in effects)
        // Scrolling and selection stay available.
        c.gesture(Gesture.Scroll(10f))
        assertTrue("scroll 10.0" in c.fake.calls)
    }

    @Test
    fun layoutTurningReadOnlyHidesTheKeyboard() {
        val c = controller()
        events.onLayout(c.fake.layout().copy(role = DeviceRole.READ_ONLY))
        assertTrue(c.state.value.readOnly)
        assertTrue(TerminalEffect.InputModeChanged in effects)
        assertTrue(TerminalEffect.HideKeyboard in effects)
    }

    @Test
    fun aRoleRaisedAgainTypesAfterAFreshAttach() {
        core.lastView = LastView(host, "ab12", null)
        val c = controller()
        events.onLayout(c.fake.layout().copy(role = DeviceRole.READ_ONLY))
        assertTrue(c.state.value.readOnly)
        assertFalse(c.key(KeyCode.Character("a"), none, repeat = false, release = false, hardware = true))
        // Raised on the host: the next attach reads the role afresh and asks for full access.
        events.onState(ConnState.Detached)
        c.retry()
        assertFalse(core.attaches.last().first.readOnly)
        assertFalse(c.state.value.readOnly)
        assertTrue(c.key(KeyCode.Character("a"), none, repeat = false, release = false, hardware = true))
    }

    @Test
    fun hardwareKeyGoesToTheCore() {
        val c = controller()
        val ctrl = none.copy(ctrl = true)
        assertTrue(c.key(KeyCode.Character("c"), ctrl, repeat = false, release = false, hardware = true))
        assertEquals(CoreKeyEvent(KeyCode.Character("c"), ctrl, false, false, true), c.fake.keys.single())
    }

    @Test
    fun stickyCtrlFromTheKeyRowAppliesToTheNextCharacter() {
        val c = controller()
        c.keyRow(KeyRowItem.Ctrl)
        assertEquals(StickyModifier.State.ONCE, c.state.value.ctrl)
        c.commitText("cd")
        assertEquals(CoreKeyEvent(KeyCode.Character("c"), none.copy(ctrl = true), false, false, false), c.fake.keys.single())
        assertEquals(listOf("d"), c.fake.texts)
        assertEquals(StickyModifier.State.OFF, c.state.value.ctrl)
    }

    @Test
    fun doubleTappedCtrlStaysLocked() {
        val c = controller()
        c.keyRow(KeyRowItem.Ctrl)
        now = 100
        c.keyRow(KeyRowItem.Ctrl)
        assertEquals(StickyModifier.State.LOCKED, c.state.value.ctrl)
        c.commitText("ab")
        c.keyRow(KeyRowItem.Esc)
        assertEquals(3, c.fake.keys.size)
        assertTrue(c.fake.keys.all { it.modifiers.ctrl })
        assertEquals(StickyModifier.State.LOCKED, c.state.value.ctrl)
    }

    @Test
    fun keyRowKeysAndTextItems() {
        val c = controller()
        c.keyRow(KeyRowItem.Up)
        c.keyRow(KeyRowItem.Text("|"))
        assertEquals(KeyCode.Up, c.fake.keys.single().code)
        assertFalse(c.fake.keys.single().hardware)
        assertEquals(listOf("|"), c.fake.texts)
        c.keyRow(KeyRowItem.FunctionPage)
        assertTrue(c.state.value.functionPage)
        c.functionKey(KeyCode.F(5u))
        assertEquals(KeyCode.F(5u), c.fake.keys.last().code)
        c.keyRow(KeyRowItem.Paste)
        c.keyRow(KeyRowItem.HideKeyboard)
        assertTrue(TerminalEffect.RequestPaste in effects)
        assertTrue(TerminalEffect.HideKeyboard in effects)
    }

    @Test
    fun imeCompositionAndDeletion() {
        val c = controller()
        c.compose("ni", 2)
        c.compose("", 0)
        c.commitText("你")
        c.deleteBackward(2)
        c.deleteBackward(0)
        assertEquals(listOf("compose ni 2", "compose  0", "deleteBackward 2"), c.fake.calls.filter { it.startsWith("compose") || it.startsWith("delete") })
        assertEquals(listOf("你"), c.fake.texts)
    }

    @Test
    fun enterFromTheImeIsAKey() {
        val c = controller()
        c.commitText("ls\n")
        assertEquals(listOf("ls"), c.fake.texts)
        assertEquals(KeyCode.Enter, c.fake.keys.single().code)
    }

    @Test
    fun tapOutcomes() {
        val c = controller()
        c.fake.tapOutcome = TapOutcome.ShowKeyboard
        c.gesture(Gesture.Tap(Point(5f, 5f)))
        assertTrue(TerminalEffect.ShowKeyboard in effects)

        val link = LinkInfo("https://example.org/x", openable = true, explicit = true)
        c.fake.tapOutcome = TapOutcome.Link(link)
        c.gesture(Gesture.Tap(Point(5f, 5f)))
        assertEquals(link, c.state.value.link)
        c.openLink()
        assertNull(c.state.value.link)
        assertTrue(TerminalEffect.OpenUrl("https://example.org/x") in effects)
    }

    @Test
    fun copyOnlyLinksDoNotOpen() {
        val c = controller()
        c.fake.tapOutcome = TapOutcome.Link(LinkInfo("ftp://example.org", openable = true, explicit = true))
        c.gesture(Gesture.Tap(Point(5f, 5f)))
        c.openLink()
        assertTrue(effects.none { it is TerminalEffect.OpenUrl })
        assertEquals(TerminalText.LINK_COPY_ONLY, c.state.value.notice)
        c.fake.tapOutcome = TapOutcome.Link(LinkInfo("ftp://example.org", openable = true, explicit = true))
        c.gesture(Gesture.Tap(Point(5f, 5f)))
        c.copyLink()
        assertTrue(TerminalEffect.Copy("ftp://example.org") in effects)
    }

    @Test
    fun tapWithASelectionClearsIt() {
        val c = controller()
        events.onSelection(SelectionInfo(Point(1f, 2f), Point(30f, 2f), 5u))
        assertNotNull(c.state.value.selection)
        c.fake.tapOutcome = TapOutcome.ShowKeyboard
        c.gesture(Gesture.Tap(Point(5f, 5f)))
        assertTrue("clearSelection" in c.fake.calls)
        assertFalse(TerminalEffect.ShowKeyboard in effects)
        events.onSelection(null)
        assertNull(c.state.value.selection)
    }

    @Test
    fun selectionGesturesAndCopy() {
        val c = controller()
        c.gesture(Gesture.LongPress(Point(1f, 1f)))
        c.gesture(Gesture.DragHandle(SelectionHandle.END, Point(9f, 9f)))
        c.gesture(Gesture.DoubleTap(Point(1f, 1f)))
        assertTrue("longPress" in c.fake.calls)
        assertTrue("moveHandle END" in c.fake.calls)
        assertTrue("doubleTap" in c.fake.calls)
        assertTrue(TerminalEffect.LongPressFeedback in effects)
        c.fake.selection = "hello"
        c.copySelection()
        assertTrue(TerminalEffect.Copy("hello") in effects)
        assertEquals(TerminalText.COPIED, c.state.value.notice)
    }

    @Test
    fun pasteAsksForManyLines() {
        val c = controller()
        c.fake.pasteOutcome = PasteOutcome.NeedsConfirm(3u)
        c.paste("a\nb\nc")
        assertEquals(PendingPaste("a\nb\nc", 3u), c.state.value.pendingPaste)
        c.confirmPaste(true)
        assertNull(c.state.value.pendingPaste)
        assertTrue("pasteConfirmed a\nb\nc" in c.fake.calls)
    }

    @Test
    fun pasteRefusedAndEmpty() {
        val c = controller()
        c.paste(null)
        assertEquals(TerminalText.PASTE_NOTHING, c.state.value.notice)
        c.fake.pasteOutcome = PasteOutcome.Refused("Too much text to paste at once.")
        c.paste("x")
        assertEquals("Too much text to paste at once.", c.state.value.notice)
    }

    @Test
    fun pinchChangesAndPersistsTheFontSize() {
        val c = controller()
        c.gesture(Gesture.PinchStart)
        c.gesture(Gesture.Pinch(2f))
        assertEquals(24f, c.state.value.fontSize)
        c.gesture(Gesture.Pinch(5f))
        assertEquals(32f, c.state.value.fontSize)
        c.gesture(Gesture.PinchEnd)
        assertEquals(listOf(32f), core.savedFontSizes)
        assertEquals(listOf("setFontSize 24.0", "setFontSize 32.0"), c.fake.calls.filter { it.startsWith("setFontSize") })
    }

    @Test
    fun swipeAndScroll() {
        val c = controller()
        c.gesture(Gesture.Swipe(forward = true))
        c.gesture(Gesture.Scroll(-12f))
        assertTrue("nextPane true" in c.fake.calls)
        assertTrue("scroll -12.0" in c.fake.calls)
    }

    @Test
    fun promptsOnlyForAdmins() {
        val c = controller()
        events.onPrompt(PromptInfo(9u, "Grant?", "detail", "Grant"))
        assertNull(c.state.value.prompt)
        assertTrue("answerPrompt 9 false" in c.fake.calls)

        core.role = DeviceRole.ADMIN
        val a = controller()
        events.onPrompt(PromptInfo(10u, "Grant?", "detail", "Grant"))
        assertEquals(10uL, a.state.value.prompt?.id)
        a.answerPrompt(true)
        assertTrue("answerPrompt 10 true" in a.fake.calls)
        assertNull(a.state.value.prompt)
    }

    @Test
    fun clipboardRequestUnderAskAsksAndAnswers() {
        val c = controller()
        events.onClipboard(ClipboardRequest("secret", allowed = false))
        assertEquals(ClipboardRequest("secret", allowed = false), c.state.value.clipboardRequest)
        assertFalse(TerminalEffect.Copy("secret") in effects)
        c.answerClipboard(true)
        assertTrue(TerminalEffect.Copy("secret") in effects)
        assertTrue("allowClipboard true" in c.fake.calls)

        events.onClipboard(ClipboardRequest("other", allowed = false))
        c.answerClipboard(false)
        assertNull(c.state.value.clipboardRequest)
        assertTrue("allowClipboard false" in c.fake.calls)
        assertFalse(TerminalEffect.Copy("other") in effects)
    }

    @Test
    fun clipboardRequestUnderAllowWritesAtOnceAndAnswersNothing() {
        val c = controller()
        events.onClipboard(ClipboardRequest("granted", allowed = true))
        assertTrue(TerminalEffect.Copy("granted") in effects)
        assertNull(c.state.value.clipboardRequest)
        assertTrue(c.fake.calls.none { it.startsWith("allowClipboard") })
    }

    @Test
    fun readNewOutputFollowsTheCoreSetting() {
        val c = controller()
        assertFalse(c.state.value.readNewOutput)
        c.fake.screen = "a"
        c.announceTick()
        c.fake.screen = "a\nb"
        c.announceTick()
        assertNull(c.state.value.announcement) // off: nothing is read

        // Turned on in Settings; picked up when the screen comes back.
        core.readNewOutput = true
        c.onBackground()
        c.onForeground()
        assertTrue(c.state.value.readNewOutput)
        c.announceTick() // baseline: the screen is not read out on arrival
        assertNull(c.state.value.announcement)
        c.fake.screen = "a\nb\nnew line"
        c.announceTick()
        assertEquals("new line", c.state.value.announcement)
        c.announceTick() // nothing new: the last announcement stays, nothing repeats
        assertEquals("new line", c.state.value.announcement)

        // In the background nothing is read.
        c.onBackground()
        c.fake.screen = "a\nb\nnew line\nhidden"
        c.announceTick()
        assertEquals("new line", c.state.value.announcement)
    }

    @Test
    fun reconnectCountdownAndEnd() {
        val c = controller()
        now = 1000
        events.onState(ConnState.Reconnecting(1u, 4000u))
        assertEquals(5000L, c.state.value.reconnectAtMs)
        events.onState(ConnState.Live(RouteKind.HOSTED))
        assertNull(c.state.value.reconnectAtMs)
        events.onEnded("the session was closed")
        assertEquals(TerminalPhase.Ended("the session was closed"), c.state.value.phase)
    }

    @Test
    fun aRevokedDeviceIsNotAnEndedSessionAndCannotRetry() {
        val c = controller()
        events.onEnded(HostRevoked.CORE_SENTENCE)
        assertEquals(TerminalPhase.Failed(TerminalText.REVOKED, canRetry = false), c.state.value.phase)
        assertEquals(TerminalText.NOT_PAIRED, TerminalText.state(c.state.value.conn, now, null))
    }

    @Test
    fun anAttachRefusedAsNotPairedCannotRetry() {
        core.failWith = CoreException.Refused(HostRevoked.CORE_SENTENCE)
        val c = controller()
        assertEquals(TerminalPhase.Failed(TerminalText.REVOKED, canRetry = false), c.state.value.phase)
    }

    @Test
    fun foregroundLeavesTheReattachToTheCore() {
        // The core re-attaches a grace-detached session on `on_foreground` (its lifecycle
        // contract); the screen must not detach it and dial a second attachment.
        core.lastView = LastView(host, "ab12", 7u)
        val c = controller()
        c.onBackground()
        val old = c.fake
        events.onState(ConnState.Detached)
        c.onForeground()
        assertEquals(1, core.attaches.size)
        assertTrue("detach" !in old.calls)
        // The core's re-attach reports through the same attachment's events.
        events.onState(ConnState.Live(RouteKind.DIRECT))
        assertEquals(ConnState.Live(RouteKind.DIRECT), c.state.value.conn)
    }

    @Test
    fun reconnectAfterAFailedReattachUsesTheLastView() {
        core.lastView = LastView(host, "ab12", 7u)
        val c = controller()
        val old = c.fake
        val oldEvents = events
        oldEvents.onState(ConnState.Detached)
        c.retry()
        assertEquals(2, core.attaches.size)
        assertEquals(AttachTarget.Existing("ab12"), core.attaches.last().first.target)
        assertTrue("detach" in old.calls)
        assertTrue("focusPane 7" in c.fake.calls)
        // Late events of the old attachment are ignored.
        oldEvents.onTitle("stale")
        assertEquals("", c.state.value.title)
        events.onTitle("fresh")
        assertEquals("fresh", c.state.value.title)
    }

    @Test
    fun foregroundWhileLiveDoesNothing() {
        val c = controller()
        c.onBackground()
        c.onForeground()
        assertEquals(1, core.attaches.size)
        assertEquals(TerminalPhase.Attached, c.state.value.phase)
    }

    @Test
    fun newSessionWithoutLastViewCannotBeReopened() {
        val c = controller(null)
        events.onState(ConnState.Detached)
        c.retry()
        val phase = c.state.value.phase
        assertTrue(phase is TerminalPhase.Failed && !phase.canRetry)
    }

    @Test
    fun searchRunsAndEnds() {
        val c = controller()
        c.openSearch()
        c.searchQuery("err")
        assertEquals(SearchState(1u, 3u, true), c.state.value.search?.result)
        c.searchStep(backwards = false)
        c.closeSearch()
        assertNull(c.state.value.search)
        assertEquals(
            listOf("search err true", "search err false", "searchEnd"),
            c.fake.calls.filter { it.startsWith("search") },
        )
    }

    @Test
    fun pickerSelectsTabsAndPanes() {
        val c = controller()
        c.openPicker(true)
        c.focusPane(7u)
        assertFalse(c.state.value.pickerOpen)
        c.selectTab(0u)
        assertTrue("focusPane 7" in c.fake.calls)
        assertTrue("selectTab 0" in c.fake.calls)
    }

    @Test
    fun surfaceErrorBecomesANotice() {
        val c = controller()
        c.surfaceFailed(IllegalStateException("no native window"))
        assertEquals(TerminalText.SURFACE_FAILED, c.state.value.notice)
    }

    @Test
    fun closeDetachesAndIgnoresLaterEvents() {
        val c = controller()
        val s = c.fake
        c.close()
        assertTrue("detachSurface" in s.calls)
        assertTrue("detach" in s.calls)
        events.onTitle("late")
        assertEquals("", c.state.value.title)
        c.close() // idempotent
        assertEquals(1, s.calls.count { it == "detach" })
    }
}
