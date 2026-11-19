package io.zerkersec.crabitty.ui.terminal

import io.zerkersec.crabitty.core.AttachOptions
import io.zerkersec.crabitty.core.AttachTarget
import io.zerkersec.crabitty.core.ClipboardRequest
import io.zerkersec.crabitty.core.ConnState
import io.zerkersec.crabitty.core.CoreException
import io.zerkersec.crabitty.core.DeviceRole
import io.zerkersec.crabitty.core.Disposable
import io.zerkersec.crabitty.core.KeyCode
import io.zerkersec.crabitty.core.KeyRowItem
import io.zerkersec.crabitty.core.LastView
import io.zerkersec.crabitty.core.LayoutSummary
import io.zerkersec.crabitty.core.LinkInfo
import io.zerkersec.crabitty.core.MobileCoreInterface
import io.zerkersec.crabitty.core.Modifiers
import io.zerkersec.crabitty.core.PasteOutcome
import io.zerkersec.crabitty.core.PromptInfo
import io.zerkersec.crabitty.core.Rect
import io.zerkersec.crabitty.core.RenderSurface
import io.zerkersec.crabitty.core.SearchState
import io.zerkersec.crabitty.core.SelectionInfo
import io.zerkersec.crabitty.core.TapOutcome
import io.zerkersec.crabitty.core.TerminalEvents
import io.zerkersec.crabitty.core.TerminalSessionInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import io.zerkersec.crabitty.core.KeyEvent as CoreKeyEvent

/**
 * What the terminal screen needs from `MobileCore` (mobile.md 11.2). A seam so the
 * controller's JVM tests run without the native library; [MobileCoreAccess] is the real one.
 */
interface TerminalCoreAccess {
    suspend fun attach(host: String, options: AttachOptions, events: TerminalEvents): TerminalSessionInterface
    fun role(host: String): DeviceRole?
    fun keyRow(): List<KeyRowItem>
    fun fontSize(): Float
    fun saveFontSize(points: Float)
    fun secureScreen(): Boolean
    fun clipboardClear(): Boolean
    fun lastView(): LastView?

    /** "Read new output" (14.4; `Settings.readNewOutput`, off by default). */
    fun readNewOutput(): Boolean
}

/** [TerminalCoreAccess] over the generated `MobileCore`. Reads never throw; a failed read gives the default. */
class MobileCoreAccess(private val core: MobileCoreInterface) : TerminalCoreAccess {
    override suspend fun attach(host: String, options: AttachOptions, events: TerminalEvents): TerminalSessionInterface =
        core.attach(host, options, events)

    override fun role(host: String): DeviceRole? = runCatching { core.host(host)?.role }.getOrNull()
    override fun keyRow(): List<KeyRowItem> = KeyRow.itemsOrDefault(runCatching { core.settings().keyRow }.getOrNull())
    override fun fontSize(): Float = runCatching { core.settings().fontSize }.getOrNull()?.let(FontSize::clamp) ?: FontSize.DEFAULT
    override fun secureScreen(): Boolean = runCatching { core.settings().secureScreen }.getOrNull() ?: true
    override fun clipboardClear(): Boolean = runCatching { core.settings().clipboardClear }.getOrNull() ?: true
    override fun lastView(): LastView? = runCatching { core.lastView() }.getOrNull()
    override fun readNewOutput(): Boolean = runCatching { core.settings().readNewOutput }.getOrNull() ?: false

    /** Persists the font size per device (5.5); may throw `CoreException`. */
    override fun saveFontSize(points: Float) {
        val settings = core.settings()
        core.updateSettings(settings.copy(fontSize = points))
    }
}

/** Font size bounds of 5.5 (6 to 32 pt) and the default of 13.2 (12 pt). */
object FontSize {
    const val MIN = 6f
    const val MAX = 32f
    const val DEFAULT = 12f

    /** Clamped and rounded to half points, so a pinch does not re-layout on every pixel. */
    fun clamp(points: Float): Float {
        if (points.isNaN()) return DEFAULT
        return (Math.round(points * 2f) / 2f).coerceIn(MIN, MAX)
    }
}

/** The link sheet's "Open": only schemes the desktop link policy opens (5.5), and only when the core says so. */
object LinkPolicy {
    private val OPENABLE = setOf("https", "http", "mailto")

    fun canOpen(link: LinkInfo): Boolean {
        if (!link.openable) return false
        val colon = link.url.indexOf(':')
        if (colon <= 0) return false
        return link.url.substring(0, colon).lowercase() in OPENABLE
    }
}

sealed interface TerminalPhase {
    data object Attaching : TerminalPhase
    data object Attached : TerminalPhase
    data class Failed(val message: String, val canRetry: Boolean) : TerminalPhase
    data class Ended(val reason: String) : TerminalPhase
}

data class PendingPaste(val text: String, val lines: UInt)

data class SearchUi(val query: String = "", val result: SearchState? = null)

data class TerminalUiState(
    val phase: TerminalPhase = TerminalPhase.Attaching,
    val conn: ConnState? = null,
    /** When the next reconnect attempt starts (clock of the controller), for the countdown. */
    val reconnectAtMs: Long? = null,
    val sessionName: String = "",
    val title: String = "",
    val layout: LayoutSummary? = null,
    val readOnly: Boolean = false,
    val admin: Boolean = false,
    val selection: SelectionInfo? = null,
    val prompt: PromptInfo? = null,
    val clipboardRequest: ClipboardRequest? = null,
    val pendingPaste: PendingPaste? = null,
    val link: LinkInfo? = null,
    val notice: String? = null,
    val search: SearchUi? = null,
    val pickerOpen: Boolean = false,
    val ctrl: StickyModifier.State = StickyModifier.State.OFF,
    val alt: StickyModifier.State = StickyModifier.State.OFF,
    val functionPage: Boolean = false,
    val keyRow: List<KeyRowItem> = KeyRow.DEFAULT,
    val fontSize: Float = FontSize.DEFAULT,
    val secure: Boolean = true,
    val clipboardClear: Boolean = true,
    /** "Read new output" (14.4): the screen polls [TerminalController.announceTick] once a second. */
    val readNewOutput: Boolean = false,
    /** The latest new output for TalkBack (a polite live region); null when nothing to say. */
    val announcement: String? = null,
)

/** One-shot requests to the screen (platform objects the controller does not own). */
sealed interface TerminalEffect {
    data object ShowKeyboard : TerminalEffect
    data object HideKeyboard : TerminalEffect
    data object RequestPaste : TerminalEffect
    data class Copy(val text: String) : TerminalEffect
    data class OpenUrl(val url: String) : TerminalEffect
    data object Bell : TerminalEffect
    data object LongPressFeedback : TerminalEffect
    data object InputModeChanged : TerminalEffect
}

/**
 * The terminal screen's logic (mobile.md 5.5, 12.2, 12.3, 14.1): one attachment, its events,
 * input, gestures, selection, paste, links, search, prompts, read-only and re-attach. Called
 * on the main thread only; core callbacks arrive on core threads and are moved there with
 * [post]. Every binding call is guarded: a failure becomes a plain sentence in
 * [TerminalUiState.notice] and the screen stays usable (the Rust side is stubs today).
 */
class TerminalController(
    private val args: TerminalArgs,
    private val core: TerminalCoreAccess,
    private val scope: CoroutineScope,
    private val post: (() -> Unit) -> Unit,
    private val clock: () -> Long,
    /** Debug builds: a line for the developer log (the failing step, never terminal content). */
    private val diagnostic: (String) -> Unit = {},
    /**
     * Where the blocking core reads run (settings, the host's role, the last view): a worker
     * dispatcher in the app, so the main thread never waits on the core; inline in the tests.
     */
    private val work: CoroutineContext = EmptyCoroutineContext,
) {
    private val _state = MutableStateFlow(TerminalUiState())
    val state: StateFlow<TerminalUiState> = _state.asStateFlow()

    private val _effects = MutableSharedFlow<TerminalEffect>(extraBufferCapacity = 32)
    val effects: SharedFlow<TerminalEffect> = _effects.asSharedFlow()

    /** The cursor for IME candidate placement (`on_cursor`), separate so it does not recompose the screen. */
    private val _cursor = MutableStateFlow<Rect?>(null)
    val cursor: StateFlow<Rect?> = _cursor.asStateFlow()

    private var session: TerminalSessionInterface? = null
    private var surface: RenderSurface? = null
    private var generation = 0
    private var closed = false
    private var started = false
    private var foreground = true
    private var pinchBase = FontSize.DEFAULT
    private val ctrl = StickyModifier()
    private val alt = StickyModifier()

    val hasSession: Boolean get() = session != null

    fun start() {
        if (started || closed) return
        started = true
        val gen = generation
        scope.launch {
            val first = withContext(work) {
                TerminalUiState(
                    keyRow = core.keyRow(), fontSize = core.fontSize(), secure = core.secureScreen(),
                    clipboardClear = core.clipboardClear(), readNewOutput = core.readNewOutput(),
                )
            }
            if (closed || gen != generation) return@launch
            _state.update {
                it.copy(
                    keyRow = first.keyRow, fontSize = first.fontSize, secure = first.secure,
                    clipboardClear = first.clipboardClear, readNewOutput = first.readNewOutput,
                )
            }
            attach(args.target, null)
        }
    }

    // ------------------------------------------------------------------ attachment

    private fun attach(target: AttachTarget, focusPane: ULong?) {
        val gen = ++generation
        announced = null
        _state.update {
            it.copy(phase = TerminalPhase.Attaching, conn = ConnState.Connecting, reconnectAtMs = null, selection = null)
        }
        scope.launch {
            // The role is the host's effective role (it can change without pairing): read it
            // afresh for every attach, so a raised role types again after a fresh attach.
            val role = withContext(work) { core.role(args.host) }
            if (gen != generation || closed) return@launch
            val readOnly = role == DeviceRole.READ_ONLY
            val before = _state.value.readOnly
            _state.update { it.copy(readOnly = readOnly, admin = role == DeviceRole.ADMIN) }
            if (before != readOnly) {
                _effects.tryEmit(TerminalEffect.InputModeChanged)
                if (readOnly) _effects.tryEmit(TerminalEffect.HideKeyboard)
            }
            // Never asked read-only from the stored role: it may be stale (raised on the host
            // since), and a read-only request pins the attachment. The core and the daemon apply
            // the effective role, and the layout ([applyLayout]) says which it is.
            val options = AttachOptions(target = target, readOnly = false, follow = true, detachOthers = false)
            val attached = try {
                core.attach(args.host, options, Events(gen))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gen == generation && !closed) {
                    _state.update { it.copy(phase = TerminalText.failure(e)) }
                }
                return@launch
            }
            onAttached(gen, attached, focusPane)
        }
    }

    private fun onAttached(gen: Int, s: TerminalSessionInterface, focusPane: ULong?) {
        if (closed || gen != generation) {
            release(s)
            return
        }
        session = s
        val layout = guarded(null) { s.layout() }
        val conn = guarded<ConnState?>(null) { s.state() }
        _state.update { it.copy(phase = TerminalPhase.Attached) }
        if (layout != null) applyLayout(layout)
        if (conn != null) applyState(conn)
        if (focusPane != null) guarded(Unit) { s.focusPane(focusPane) }
        bindSurface()
    }

    /** "Try again" after a failure, and "Reconnect" after a detach. */
    fun retry() {
        if (closed) return
        val phase = _state.value.phase
        if (phase is TerminalPhase.Failed && session == null) attach(args.target, null) else reattach()
    }

    /** Re-attach after a detach (12.3): the same session and pane, a fresh snapshot. */
    private fun reattach() {
        val gen = generation
        scope.launch {
            val last = withContext(work) { core.lastView() }
            if (closed || gen != generation) return@launch
            val (target, pane) = when {
                last != null && last.host == args.host && (args.isNew || last.session == args.session) ->
                    AttachTarget.Existing(last.session) to (last.pane ?: focusedPane())
                args.session != null -> AttachTarget.Existing(args.session) to focusedPane()
                else -> {
                    _state.update { it.copy(phase = TerminalPhase.Failed(TerminalText.SESSION_GONE, canRetry = false)) }
                    return@launch
                }
            }
            session?.let { release(it) }
            session = null
            attach(target, pane)
        }
    }

    private fun focusedPane(): ULong? = _state.value.layout?.tabs?.firstOrNull { it.active }?.panes?.firstOrNull { it.focused }?.id

    /** Detaches and frees the attachment (the screen is gone for good). */
    fun close() {
        if (closed) return
        closed = true
        generation++
        session?.let { release(it) }
        session = null
        surface = null
    }

    private fun release(s: TerminalSessionInterface) {
        guarded(Unit) { s.detachSurface() }
        guarded(Unit) { s.detach() }
        guarded(Unit) { (s as? Disposable)?.destroy() }
    }

    // ------------------------------------------------------------------ lifecycle (12.2)

    /**
     * ON_START of the screen. A session the core detached after the grace is re-attached by the
     * core itself on `on_foreground` (its lifecycle contract, item 1): this screen does not
     * re-attach too, which would detach the attachment the core is resuming and dial a second
     * one. "Reconnect" ([retry]) stays for a re-attach that failed.
     */
    fun onForeground() {
        foreground = true
        if (closed) return
        // The switch lives in Settings: pick up a change made there while this screen was away.
        scope.launch {
            val read = withContext(work) { core.readNewOutput() }
            if (closed || read == _state.value.readNewOutput) return@launch
            announced = null
            _state.update { it.copy(readNewOutput = read, announcement = null) }
        }
    }

    /** ON_STOP of the screen; the core runs the grace timer itself (`MobileCore.on_background`). */
    fun onBackground() {
        foreground = false
        announced = null // back on screen, the baseline is taken afresh (no read-out of a backlog)
        ctrl.reset()
        alt.reset()
        _state.update { it.copy(ctrl = ctrl.state, alt = alt.state) }
    }

    // ------------------------------------------------------------------ surface (13.2)

    /** A new render surface (from `surfaceCreated`). */
    fun surfaceAvailable(rs: RenderSurface) {
        surface = rs
        bindSurface()
    }

    /** The surface is going away (`surfaceDestroyed`): stop drawing before the view releases it. */
    fun surfaceLost(rs: RenderSurface) {
        if (surface !== rs) return // a stale view (rotation) must not detach the new surface
        surface = null
        session?.let { s -> guarded(Unit) { s.detachSurface() } }
    }

    fun surfaceFailed(e: Throwable) {
        notice(if (e is CoreException) TerminalText.error(e) else TerminalText.SURFACE_FAILED)
    }

    private fun bindSurface() {
        val s = session ?: return
        val rs = surface ?: return
        try {
            s.attachSurface(rs)
            val backend = guarded("") { rs.backend() }
            if (backend.isNotEmpty()) diagnostic("renderer: backend $backend")
        } catch (e: Exception) {
            diagnostic("renderer: attach failed: ${e.javaClass.simpleName}: ${e.message}")
            notice(TerminalText.error(e))
        }
    }

    // ------------------------------------------------------------------ core events

    private inner class Events(private val gen: Int) : TerminalEvents {
        private fun onMain(block: () -> Unit) = post {
            if (gen == generation && !closed) block()
        }

        override fun onState(state: ConnState) = onMain { applyState(state) }
        override fun onLayout(layout: LayoutSummary) = onMain { applyLayout(layout) }
        override fun onTitle(title: String) = onMain { _state.update { it.copy(title = title) } }
        override fun onBell() = onMain { _effects.tryEmit(TerminalEffect.Bell) }
        override fun onCursor(rect: Rect) = onMain { _cursor.value = rect }
        override fun onSelection(selection: SelectionInfo?) = onMain { _state.update { it.copy(selection = selection) } }
        override fun onClipboard(request: ClipboardRequest) = onMain { clipboardRequested(request) }
        override fun onPrompt(prompt: PromptInfo) = onMain { promptArrived(prompt) }
        override fun onEnded(reason: String) = onMain { ended(reason) }
    }

    private fun applyState(conn: ConnState) {
        if (conn is ConnState.Ended) {
            ended(conn.reason)
            return
        }
        val at = (conn as? ConnState.Reconnecting)?.let { clock() + it.nextInMs.toLong() }
        _state.update { it.copy(conn = conn, reconnectAtMs = at) }
        if (conn == ConnState.Detached && foreground) {
            // Detached while on screen (another device took over): the user picks "Reconnect".
            _effects.tryEmit(TerminalEffect.HideKeyboard)
        }
    }

    private fun applyLayout(layout: LayoutSummary) {
        val before = _state.value.readOnly
        val readOnly = layout.role == DeviceRole.READ_ONLY
        _state.update {
            it.copy(layout = layout, sessionName = layout.sessionName, readOnly = readOnly, admin = layout.role == DeviceRole.ADMIN)
        }
        if (before != readOnly) {
            _effects.tryEmit(TerminalEffect.InputModeChanged)
            if (readOnly) _effects.tryEmit(TerminalEffect.HideKeyboard)
        }
    }

    private fun ended(reason: String) {
        _state.update {
            it.copy(phase = TerminalText.ending(reason), conn = ConnState.Ended(reason), selection = null, search = null)
        }
        _effects.tryEmit(TerminalEffect.HideKeyboard)
    }

    /**
     * A program wrote the clipboard (OSC 52). The core applies the policy (11.2): it calls this
     * only under Allow (`allowed`: write at once, answer nothing) and Ask (ask the user, then
     * answer `allow_clipboard`); under Never nothing arrives.
     */
    private fun clipboardRequested(request: ClipboardRequest) {
        if (session == null) return
        if (request.allowed) {
            _effects.tryEmit(TerminalEffect.Copy(request.text))
        } else {
            _state.update { it.copy(clipboardRequest = request) }
        }
    }

    fun answerClipboard(allow: Boolean) {
        val request = _state.value.clipboardRequest ?: return
        _state.update { it.copy(clipboardRequest = null) }
        if (allow) _effects.tryEmit(TerminalEffect.Copy(request.text))
        session?.let { s -> guarded(Unit) { s.allowClipboard(allow) } }
    }

    /** Prompts are shown only on admin devices (5.5); anything else is declined at once. */
    private fun promptArrived(prompt: PromptInfo) {
        if (_state.value.admin) {
            _state.update { it.copy(prompt = prompt) }
        } else {
            session?.let { s -> guarded(Unit) { s.answerPrompt(prompt.id, false) } }
        }
    }

    fun answerPrompt(accept: Boolean) {
        val prompt = _state.value.prompt ?: return
        _state.update { it.copy(prompt = null) }
        session?.let { s -> guarded(Unit) { s.answerPrompt(prompt.id, accept) } }
    }

    // ------------------------------------------------------------------ keys and text (14.1)

    private val inputAllowed: Boolean get() = session != null && !_state.value.readOnly

    /**
     * Whether the soft keyboard was showing the last time the terminal had the focus of a
     * focused window ([keyboardVisibility]). Off at first: the keyboard waits for a tap (5.5).
     */
    private var keyboardUp = false

    /** The soft keyboard was seen shown or hidden while the terminal had the focus. */
    fun keyboardVisibility(visible: Boolean) {
        keyboardUp = visible
    }

    /**
     * The terminal got the focus back (the window came back, a dialog closed, the screen was
     * returned to): whether the keyboard should show. Hidden stays hidden; a keyboard the user
     * had open comes back, unless typing is no longer possible.
     */
    fun keyboardOnReturn(): Boolean = keyboardUp && inputAllowed

    private fun stickyModifiers(): Modifiers =
        Modifiers(shift = false, ctrl = ctrl.active, alt = alt.active, meta = false)

    private fun consumeSticky() {
        ctrl.consume()
        alt.consume()
        _state.update { it.copy(ctrl = ctrl.state, alt = alt.state) }
    }

    /**
     * A key from a hardware keyboard or from the IME's `sendKeyEvent`. The key row's sticky
     * modifiers are added to presses. Returns true when the core consumed it.
     */
    fun key(code: KeyCode, modifiers: Modifiers, repeat: Boolean, release: Boolean, hardware: Boolean): Boolean {
        val s = session ?: return false
        if (!inputAllowed) return false
        val mods = if (release) modifiers else modifiers.merged(stickyModifiers())
        val consumed = guarded(false) { s.key(CoreKeyEvent(code, mods, repeat, release, hardware)) }
        if (!release) consumeSticky()
        return consumed
    }

    /** Committed text (IME `commitText`, a key row text item, multi-character key events). */
    fun commitText(text: String) {
        val s = session ?: return
        if (!inputAllowed || text.isEmpty()) return
        val sticky = stickyModifiers()
        val locked = ctrl.state == StickyModifier.State.LOCKED || alt.state == StickyModifier.State.LOCKED
        for (cmd in TextRouting.route(text, sticky, onlyFirst = !locked)) {
            when (cmd) {
                is InputCommand.Key -> guarded(false) { s.key(CoreKeyEvent(cmd.code, cmd.modifiers, false, false, false)) }
                is InputCommand.Text -> guarded(Unit) { s.text(cmd.text) }
            }
        }
        if (sticky.any) consumeSticky()
    }

    /** IME marked text; empty ends the composition. */
    fun compose(preedit: String, cursor: Int) {
        val s = session ?: return
        if (!inputAllowed) return
        guarded(Unit) { s.compose(preedit, cursor.coerceAtLeast(0).toUInt()) }
    }

    fun deleteBackward(units: Int) {
        val s = session ?: return
        val n = ImeMath.clampDelete(units)
        if (!inputAllowed || n == 0) return
        guarded(Unit) { s.deleteBackward(n.toUInt()) }
    }

    fun keyRow(item: KeyRowItem) {
        when (val action = KeyRow.action(item)) {
            is KeyRowAction.SendKey -> key(action.code, NO_MODIFIERS, repeat = false, release = false, hardware = false)
            is KeyRowAction.SendText -> commitText(action.text)
            KeyRowAction.ToggleCtrl -> {
                ctrl.tap(clock())
                _state.update { it.copy(ctrl = ctrl.state) }
            }
            KeyRowAction.ToggleAlt -> {
                alt.tap(clock())
                _state.update { it.copy(alt = alt.state) }
            }
            KeyRowAction.ToggleFunctionPage -> _state.update { it.copy(functionPage = !it.functionPage) }
            KeyRowAction.Paste -> _effects.tryEmit(TerminalEffect.RequestPaste)
            KeyRowAction.HideKeyboard -> _effects.tryEmit(TerminalEffect.HideKeyboard)
        }
    }

    fun functionKey(code: KeyCode) {
        key(code, NO_MODIFIERS, repeat = false, release = false, hardware = false)
    }

    // ------------------------------------------------------------------ paste (5.5)

    /** Text read from the system clipboard by the screen (key row, menu, Ctrl+Shift+V). */
    fun paste(text: String?) {
        val s = session ?: return
        if (_state.value.readOnly) return
        if (text.isNullOrEmpty()) {
            notice(TerminalText.PASTE_NOTHING)
            return
        }
        when (val outcome = guarded<PasteOutcome?>(null) { s.paste(text) }) {
            null, PasteOutcome.Sent -> Unit
            is PasteOutcome.NeedsConfirm -> _state.update { it.copy(pendingPaste = PendingPaste(text, outcome.lines)) }
            is PasteOutcome.Refused -> notice(outcome.reason)
        }
    }

    fun confirmPaste(confirm: Boolean) {
        val pending = _state.value.pendingPaste ?: return
        _state.update { it.copy(pendingPaste = null) }
        if (confirm) session?.let { s -> guarded(Unit) { s.pasteConfirmed(pending.text) } }
    }

    // ------------------------------------------------------------------ gestures (5.5)

    fun gesture(g: Gesture) {
        val s = session ?: return
        when (g) {
            is Gesture.Tap -> tap(s, g)
            is Gesture.DoubleTap -> guarded(Unit) { s.doubleTap(g.at) }
            is Gesture.LongPress -> {
                guarded(Unit) { s.longPress(g.at) }
                _effects.tryEmit(TerminalEffect.LongPressFeedback)
            }
            is Gesture.Scroll -> guarded(Unit) { s.scroll(g.pixels) }
            Gesture.PinchStart -> pinchBase = _state.value.fontSize
            is Gesture.Pinch -> {
                val size = FontSize.clamp(pinchBase * g.scale)
                if (size != _state.value.fontSize) {
                    _state.update { it.copy(fontSize = size) }
                    guarded(Unit) { s.setFontSize(size) }
                }
            }
            Gesture.PinchEnd -> {
                val size = _state.value.fontSize
                if (size != pinchBase) {
                    scope.launch {
                        val failed = withContext(work) { runCatching { core.saveFontSize(size) }.exceptionOrNull() }
                        if (failed is Exception && !closed) notice(TerminalText.error(failed))
                    }
                }
            }
            is Gesture.Swipe -> guarded(Unit) { s.nextPane(g.forward) }
            is Gesture.DragHandle -> guarded(Unit) { s.moveHandle(g.handle, g.to) }
            Gesture.DragEnd -> Unit
        }
    }

    private fun tap(s: TerminalSessionInterface, g: Gesture.Tap) {
        if (_state.value.selection != null) {
            guarded(Unit) { s.clearSelection() }
            return
        }
        when (val outcome = guarded<TapOutcome>(TapOutcome.Nothing) { s.tap(g.at) }) {
            TapOutcome.ShowKeyboard -> if (!_state.value.readOnly) _effects.tryEmit(TerminalEffect.ShowKeyboard)
            is TapOutcome.Link -> _state.update { it.copy(link = outcome.link) }
            TapOutcome.Nothing, TapOutcome.SentToProgram -> Unit
        }
    }

    /** Accessibility click (TalkBack double tap on the terminal): show the keyboard. */
    fun accessibilityClick() {
        if (inputAllowed) _effects.tryEmit(TerminalEffect.ShowKeyboard)
    }

    // ------------------------------------------------------------------ selection (5.5)

    fun copySelection() {
        val s = session ?: return
        val text = guarded<String?>(null) { s.selectionText() }
        if (!text.isNullOrEmpty()) {
            _effects.tryEmit(TerminalEffect.Copy(text))
            notice(TerminalText.COPIED)
        }
        guarded(Unit) { s.clearSelection() }
    }

    fun selectAll() {
        session?.let { s -> guarded(Unit) { s.selectAll() } }
    }

    fun searchSelection() {
        val s = session ?: return
        val text = guarded<String?>(null) { s.selectionText() }?.lineSequence()?.firstOrNull()?.trim().orEmpty()
        guarded(Unit) { s.clearSelection() }
        openSearch(text)
    }

    // ------------------------------------------------------------------ links (5.5)

    fun dismissLink() = _state.update { it.copy(link = null) }

    fun openLink() {
        val link = _state.value.link ?: return
        _state.update { it.copy(link = null) }
        if (LinkPolicy.canOpen(link)) _effects.tryEmit(TerminalEffect.OpenUrl(link.url)) else notice(TerminalText.LINK_COPY_ONLY)
    }

    fun copyLink() {
        val link = _state.value.link ?: return
        _state.update { it.copy(link = null) }
        _effects.tryEmit(TerminalEffect.Copy(link.url))
        notice(TerminalText.COPIED)
    }

    // ------------------------------------------------------------------ search (5.5)

    fun openSearch(initial: String = "") {
        _state.update { it.copy(search = SearchUi(query = initial)) }
        if (initial.isNotBlank()) runSearch(initial, backwards = true)
    }

    fun searchQuery(query: String) {
        _state.update { it.copy(search = SearchUi(query = query)) }
        if (query.isNotEmpty()) runSearch(query, backwards = true)
    }

    /** Next (older, `backwards = true`) or previous match of the current query. */
    fun searchStep(backwards: Boolean) {
        val query = _state.value.search?.query ?: return
        if (query.isNotEmpty()) runSearch(query, backwards)
    }

    private fun runSearch(query: String, backwards: Boolean) {
        val s = session ?: return
        val result = guarded<SearchState?>(null) { s.search(query, backwards) }
        _state.update { st -> st.copy(search = st.search?.copy(result = result)) }
    }

    fun closeSearch() {
        if (_state.value.search == null) return
        _state.update { it.copy(search = null) }
        session?.let { s -> guarded(Unit) { s.searchEnd() } }
    }

    // ------------------------------------------------------------------ tabs and panes (5.5)

    fun openPicker(open: Boolean) = _state.update { it.copy(pickerOpen = open) }

    fun selectTab(index: UInt) {
        session?.let { s -> guarded(Unit) { s.selectTab(index) } }
        openPicker(false)
    }

    fun focusPane(pane: ULong) {
        session?.let { s -> guarded(Unit) { s.focusPane(pane) } }
        openPicker(false)
    }

    // ------------------------------------------------------------------ read new output (14.4)

    /** The visible text at the last [announceTick]; null before the first one. */
    private var announced: String? = null

    /**
     * Called by the screen once a second while "Read new output" is on: what appeared since the
     * last call becomes [TerminalUiState.announcement] (at most one announcement a second). The
     * first call only takes the baseline: the screen is not read out on arrival.
     */
    fun announceTick() {
        val s = session ?: return
        if (closed || !foreground || !_state.value.readNewOutput) return
        if (_state.value.phase != TerminalPhase.Attached) return
        val now = try {
            s.visibleText()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return // a failed read is not worth a notice every second
        }
        val before = announced
        announced = now
        if (before == null) return
        val fresh = OutputDiff.newText(before, now)
        if (fresh.isNotEmpty()) _state.update { it.copy(announcement = fresh) }
    }

    // ------------------------------------------------------------------ misc

    fun visibleText(): String = session?.let { s -> guarded("") { s.visibleText() } } ?: ""

    fun notice(text: String) = _state.update { it.copy(notice = text) }

    fun dismissNotice() = _state.update { it.copy(notice = null) }

    private inline fun <T> guarded(default: T, block: () -> T): T = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        notice(TerminalText.error(e))
        default
    }
}
