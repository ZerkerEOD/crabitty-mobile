package io.zerkersec.crabitty.ui.terminal

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.zerkersec.crabitty.brand.Brand
import io.zerkersec.crabitty.core.ConnState
import io.zerkersec.crabitty.ui.app.asSentence
import io.zerkersec.crabitty.core.LayoutSummary
import io.zerkersec.crabitty.core.LinkInfo
import io.zerkersec.crabitty.core.MobileCoreInterface
import io.zerkersec.crabitty.core.SelectionInfo
import kotlinx.coroutines.delay
import io.zerkersec.crabitty.ui.app.SecureWhileShown
import io.zerkersec.crabitty.ui.app.TerminalTarget

private val Ink = Color(Brand.PALETTE_INK)
private val Ink1 = Color(Brand.PALETTE_INK1)
private val Ink2 = Color(Brand.PALETTE_INK2)
private val Ink3 = Color(Brand.PALETTE_INK3)
private val Chalk = Color(Brand.PALETTE_CHALK)
private val ChalkDim = Color(Brand.PALETTE_CHALK_DIM)
private val CrimsonBright = Color(Brand.PALETTE_CRIMSON_BRIGHT)
private val CrimsonDeep = Color(Brand.PALETTE_CRIMSON_DEEP)

/**
 * The terminal screen (mobile.md 5.5): the destination of `Route.Terminal` (an existing
 * session) and `Route.TerminalNew` (a new one), with the app's started `MobileCore`. The
 * process-wide lifecycle calls are [CoreLifecycleHooks]' (installed by the app when the core
 * starts); this screen adds only its per-screen hooks.
 */
@Composable
fun TerminalScreen(
    core: MobileCoreInterface,
    host: String,
    target: TerminalTarget,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val args = remember(host, target) { TerminalArgs.of(host, target) }
    val vm: TerminalViewModel = viewModel(
        key = args.key,
        factory = TerminalViewModel.factory(core, args),
    )
    TerminalContent(vm.controller, onBack, modifier)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TerminalContent(controller: TerminalController, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by controller.state.collectAsState()
    val context = LocalContext.current
    var viewport by remember { mutableStateOf<TerminalViewport?>(null) }

    SecureWhileShown(state.secure)
    LifecycleHooks(controller) { viewport }
    Effects(controller, context, { viewport }, state.clipboardClear)

    LaunchedEffect(viewport, controller) {
        val vp = viewport ?: return@LaunchedEffect
        controller.cursor.collect { vp.inputView.setCursor(it) }
    }
    LaunchedEffect(viewport, state.phase, state.readOnly) {
        // Focus for hardware keyboards; the soft keyboard waits for a tap (5.5). A view-only
        // session keeps the focus too: typing there is swallowed, and must not reach the
        // top bar's buttons (Enter would press "Back").
        if (state.phase == TerminalPhase.Attached) viewport?.inputView?.requestFocus()
    }
    // The soft keyboard's state while the terminal has the focus of a focused window, so that
    // returning restores it (hidden stays hidden). Changes while the window is unfocused (going
    // to the background, a dialog on top) are the system's, not the user's: not recorded.
    val imeVisible = WindowInsets.isImeVisible
    LaunchedEffect(imeVisible, viewport, controller) {
        val input = viewport?.inputView ?: return@LaunchedEffect
        if (input.hasWindowFocus() && input.isFocused) controller.keyboardVisibility(imeVisible)
    }
    LaunchedEffect(state.readNewOutput, controller) {
        // "Read new output" (14.4): at most one announcement a second.
        if (!state.readNewOutput) return@LaunchedEffect
        while (true) {
            delay(1000)
            controller.announceTick()
        }
    }
    LaunchedEffect(state.notice) {
        if (state.notice != null) {
            delay(3000)
            controller.dismissNotice()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ink)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        TopBar(state, onBack, controller)
        if (state.readOnly) ViewOnlyBanner()
        state.search?.let { SearchBar(it, controller) }
        Box(modifier = Modifier.weight(1f).fillMaxWidth().background(Ink)) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TerminalViewport(ctx).also {
                        it.bind(controller)
                        viewport = it
                    }
                },
                update = { vp ->
                    vp.inputView.readOnly = state.readOnly
                    vp.inputView.selection = state.selection
                },
            )
            if (state.readNewOutput) NewOutputRegion(state.announcement)
            state.selection?.let { SelectionMenu(it, controller) }
            PhaseOverlay(state, controller, onBack)
            state.notice?.let { Notice(it, Modifier.align(Alignment.BottomCenter)) }
        }
        if (!state.readOnly && state.phase == TerminalPhase.Attached) {
            KeyRowBar(
                items = state.keyRow,
                ctrl = state.ctrl,
                alt = state.alt,
                functionPage = state.functionPage,
                onItem = controller::keyRow,
                onFunctionKey = controller::functionKey,
            )
        }
    }

    state.pendingPaste?.let { pending ->
        AlertDialog(
            onDismissRequest = { controller.confirmPaste(false) },
            title = { Text(TerminalText.pasteLines(pending.lines)) },
            confirmButton = { TextButton(onClick = { controller.confirmPaste(true) }) { Text(TerminalText.PASTE) } },
            dismissButton = { TextButton(onClick = { controller.confirmPaste(false) }) { Text(TerminalText.CANCEL) } },
        )
    }
    state.clipboardRequest?.let { request ->
        AlertDialog(
            onDismissRequest = { controller.answerClipboard(false) },
            title = { Text(TerminalText.CLIPBOARD_TITLE) },
            text = {
                Column {
                    Text(TerminalText.CLIPBOARD_DETAIL)
                    Text(
                        text = request.text.take(400),
                        fontFamily = FontFamily.Monospace,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { controller.answerClipboard(true) }) { Text(TerminalText.ALLOW) } },
            dismissButton = { TextButton(onClick = { controller.answerClipboard(false) }) { Text(TerminalText.DENY) } },
        )
    }
    state.prompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = { controller.answerPrompt(false) },
            title = { Text(prompt.title) },
            text = { Text(prompt.detail) },
            confirmButton = { TextButton(onClick = { controller.answerPrompt(true) }) { Text(prompt.accept) } },
            dismissButton = { TextButton(onClick = { controller.answerPrompt(false) }) { Text(TerminalText.DECLINE) } },
        )
    }
    state.link?.let { LinkSheet(it, controller) }
    if (state.pickerOpen) state.layout?.let { PanePicker(it, controller) }
}

// ---------------------------------------------------------------------- platform glue


/** Per-screen lifecycle (12.2): drawing stops on ON_STOP; ON_START re-attaches a session detached after the grace. */
@Composable
private fun LifecycleHooks(controller: TerminalController, viewport: () -> TerminalViewport?) {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    DisposableEffect(owner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    viewport()?.setRenderVisible(true)
                    controller.onForeground()
                    TerminalClipboard.onForeground(context)
                }
                Lifecycle.Event.ON_STOP -> {
                    viewport()?.setRenderVisible(false)
                    controller.onBackground()
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
}

@Composable
private fun Effects(
    controller: TerminalController,
    context: Context,
    viewport: () -> TerminalViewport?,
    clipboardClear: Boolean,
) {
    val clear by rememberUpdatedState(clipboardClear)
    LaunchedEffect(controller) {
        controller.effects.collect { effect ->
            val input = viewport()?.inputView
            when (effect) {
                TerminalEffect.ShowKeyboard -> input?.showKeyboard()
                TerminalEffect.HideKeyboard -> input?.hideKeyboard()
                TerminalEffect.RequestPaste -> controller.paste(TerminalClipboard.readText(context))
                is TerminalEffect.Copy -> TerminalClipboard.copy(context, effect.text, clearLater = clear)
                is TerminalEffect.OpenUrl -> openUrl(context, effect.url) { controller.notice(TerminalText.LINK_NO_APP) }
                TerminalEffect.Bell -> input?.bellFeedback()
                TerminalEffect.LongPressFeedback -> input?.longPressFeedback()
                TerminalEffect.InputModeChanged -> input?.restartInput()
            }
        }
    }
}

private fun openUrl(context: Context, url: String, onFailure: () -> Unit) {
    val uri = Uri.parse(url)
    val intent = Intent(Intent.ACTION_VIEW, uri)
    if (uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true)) {
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
    }
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        onFailure()
    } catch (e: SecurityException) {
        onFailure()
    }
}

// ---------------------------------------------------------------------- chrome

@Composable
private fun TopBar(state: TerminalUiState, onBack: () -> Unit, controller: TerminalController) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.reconnectAtMs) {
        val at = state.reconnectAtMs ?: return@LaunchedEffect
        while (true) {
            now = SystemClock.elapsedRealtime()
            if (now >= at) break
            delay(250)
        }
    }
    val stateLine = TerminalText.state(state.conn, now, state.reconnectAtMs)
    val title = state.title.ifBlank { state.sessionName }
    Row(
        modifier = Modifier.fillMaxWidth().background(Ink1).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarButton(TerminalText.BACK, onBack)
        Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
            if (title.isNotBlank()) {
                Text(
                    text = title,
                    color = Chalk,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
            }
            Text(
                text = stateLine,
                color = if (state.conn is ConnState.Live) ChalkDim else CrimsonBright,
                fontSize = 12.sp,
                maxLines = 1,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (state.phase == TerminalPhase.Attached) {
            BarButton(TerminalText.FIND) { controller.openSearch() }
            if (state.layout != null) BarButton(TerminalText.PANES) { controller.openPicker(true) }
        }
    }
}

@Composable
private fun BarButton(label: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)) {
        Text(label, color = Chalk)
    }
}

@Composable
private fun ViewOnlyBanner() {
    Row(
        modifier = Modifier.fillMaxWidth().background(CrimsonDeep).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(TerminalText.VIEW_ONLY, color = Chalk, fontWeight = FontWeight.Bold, fontSize = 13.sp)
        Text(
            TerminalText.VIEW_ONLY_DETAIL,
            color = Chalk,
            fontSize = 12.sp,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun SearchBar(search: SearchUi, controller: TerminalController) {
    Row(
        modifier = Modifier.fillMaxWidth().background(Ink2).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            value = search.query,
            onValueChange = controller::searchQuery,
            singleLine = true,
            placeholder = { Text(TerminalText.SEARCH_HINT) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
            modifier = Modifier.weight(1f).semantics { contentDescription = TerminalText.SEARCH_HINT },
        )
        search.result?.let {
            Text(
                TerminalText.searchPosition(it.current, it.matches, it.complete),
                color = ChalkDim,
                fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }
        IconText("↑", TerminalText.SEARCH_PREVIOUS) { controller.searchStep(backwards = true) }
        IconText("↓", TerminalText.SEARCH_NEXT) { controller.searchStep(backwards = false) }
        IconText("×", TerminalText.SEARCH_CLOSE) { controller.closeSearch() }
    }
}

@Composable
private fun IconText(glyph: String, description: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = description },
    ) {
        Text(glyph, color = Chalk, fontSize = 18.sp)
    }
}

/**
 * "Read new output" (14.4): an empty, undrawn node whose description is the latest new output;
 * as a polite live region TalkBack reads each change of it once.
 */
@Composable
private fun NewOutputRegion(announcement: String?) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = announcement.orEmpty()
            },
    )
}

/** Copy, Select all, Search above the selection (5.5). */
@Composable
private fun SelectionMenu(selection: SelectionInfo, controller: TerminalController) {
    val density = LocalDensity.current
    // Above the start handle, which hangs above the top of the first selected cell.
    val lift = with(density) { 80.dp.toPx() }
    val drop = with(density) { 40.dp.toPx() }
    val y = (selection.start.y - lift).let { if (it < 0f) selection.end.y + drop else it }
    val x = (minOf(selection.start.x, selection.end.x) - with(density) { 16.dp.toPx() }).coerceAtLeast(0f)
    Row(
        modifier = Modifier
            .offset { IntOffset(x.toInt(), y.toInt()) }
            .background(Ink3, RoundedCornerShape(8.dp))
            .padding(horizontal = 4.dp),
    ) {
        BarButton(TerminalText.COPY) { controller.copySelection() }
        BarButton(TerminalText.SELECT_ALL) { controller.selectAll() }
        BarButton(TerminalText.SEARCH) { controller.searchSelection() }
    }
}

@Composable
private fun Notice(text: String, modifier: Modifier) {
    Box(
        modifier = modifier
            .padding(12.dp)
            .background(Ink3, RoundedCornerShape(8.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Text(text, color = Chalk, fontSize = 14.sp)
    }
}

/** Attaching, failed, detached and ended states over the surface; the surface stays below. */
@Composable
private fun PhaseOverlay(state: TerminalUiState, controller: TerminalController, onBack: () -> Unit) {
    val content: Pair<String, List<Pair<String, () -> Unit>>> = when (val phase = state.phase) {
        TerminalPhase.Attaching -> TerminalText.ATTACHING to emptyList()
        is TerminalPhase.Failed ->
            phase.message to listOfNotNull(
                if (phase.canRetry) TerminalText.TRY_AGAIN to controller::retry else null,
                TerminalText.BACK to onBack,
            )
        is TerminalPhase.Ended ->
            // The top bar already says "Session ended": the overlay gives the reason alone.
            (if (phase.reason.isBlank()) TerminalText.ENDED else asSentence(phase.reason)) to
                listOf(TerminalText.BACK to onBack)
        TerminalPhase.Attached ->
            if (state.conn == ConnState.Detached) {
                TerminalText.DETACHED to listOf(TerminalText.RECONNECT to controller::retry, TerminalText.BACK to onBack)
            } else {
                return
            }
    }
    val (message, actions) = content
    Box(modifier = Modifier.fillMaxSize().background(Ink.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
            Text(
                message,
                color = Chalk,
                fontSize = 16.sp,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            if (actions.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 16.dp)) {
                    for ((label, action) in actions) BarButton(label) { action() }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- sheets

/** The link sheet (5.5): the full URL, never only the link text; "Open" and "Copy". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LinkSheet(link: LinkInfo, controller: TerminalController) {
    val canOpen = LinkPolicy.canOpen(link)
    ModalBottomSheet(onDismissRequest = controller::dismissLink, containerColor = Ink2) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text(TerminalText.LINK_TITLE, color = ChalkDim, fontSize = 13.sp, modifier = Modifier.semantics { heading() })
            Text(
                text = link.url,
                color = Chalk,
                fontFamily = FontFamily.Monospace,
                fontSize = 14.sp,
                modifier = Modifier.padding(vertical = 12.dp),
            )
            if (!canOpen) Text(TerminalText.LINK_COPY_ONLY, color = ChalkDim, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
                if (canOpen) BarButton(TerminalText.OPEN) { controller.openLink() }
                BarButton(TerminalText.COPY) { controller.copyLink() }
                BarButton(TerminalText.CLOSE) { controller.dismissLink() }
            }
        }
    }
}

/** The tab and pane picker (5.5). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PanePicker(layout: LayoutSummary, controller: TerminalController) {
    ModalBottomSheet(onDismissRequest = { controller.openPicker(false) }, containerColor = Ink2) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            Text(
                TerminalText.TABS_AND_PANES,
                color = ChalkDim,
                fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp).semantics { heading() },
            )
            for (tab in layout.tabs) {
                PickerRow(
                    text = TerminalText.tabTitle(tab.index, tab.title),
                    detail = null,
                    marked = tab.active,
                    indent = 0,
                ) { controller.selectTab(tab.index) }
                for (pane in tab.panes) {
                    val detail = buildList {
                        add("${pane.cols}×${pane.rows}")
                        if (pane.focused) add(TerminalText.FOCUSED)
                        if (pane.exited) add(TerminalText.PANE_EXITED)
                    }.joinToString(" · ")
                    PickerRow(
                        text = pane.title.ifBlank { "${TerminalText.PANE} ${pane.id}" },
                        detail = detail,
                        marked = pane.focused && tab.active,
                        indent = 1,
                    ) { controller.focusPane(pane.id) }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(text: String, detail: String?, marked: Boolean, indent: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .clickable(onClick = onClick)
            .background(if (marked) Ink3 else Ink2)
            .padding(start = (20 + 20 * indent).dp, end = 20.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text, color = if (marked) CrimsonBright else Chalk, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrEmpty()) Text(detail, color = ChalkDim, fontSize = 12.sp)
        }
    }
}
