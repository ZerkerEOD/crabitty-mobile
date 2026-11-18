package io.zerkersec.hermitty.ui.agents

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import io.zerkersec.hermitty.brand.Brand
import io.zerkersec.hermitty.core.AgentSession
import io.zerkersec.hermitty.core.AgentState
import io.zerkersec.hermitty.core.CoreLibrary
import io.zerkersec.hermitty.core.MobileCoreInterface
import io.zerkersec.hermitty.core.PermissionRequest
import io.zerkersec.hermitty.core.TranscriptKind
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.delay
import io.zerkersec.hermitty.ui.app.SecureWhileShown

/** The app's dark palette (mobile.md 5.1) from the brand constants. */
private object Palette {
    val ink = Color(Brand.PALETTE_INK)
    val ink2 = Color(Brand.PALETTE_INK2)
    val ink3 = Color(Brand.PALETTE_INK3)
    val ink4 = Color(Brand.PALETTE_INK4)
    val chalk = Color(Brand.PALETTE_CHALK)
    val chalkDim = Color(Brand.PALETTE_CHALK_DIM)
    val crimson = Color(Brand.PALETTE_CRIMSON)
    val crimsonBright = Color(Brand.PALETTE_CRIMSON_BRIGHT)
    val crimsonDeep = Color(Brand.PALETTE_CRIMSON_DEEP)
}

// ==================================================================== entry points

/** The NavHost destination ([AgentsNav.pattern] with [AgentsNav.arguments]). */
@Composable
fun AgentsDestination(entry: NavBackStackEntry, core: MobileCoreInterface, onBack: () -> Unit) {
    val args = entry.arguments
    val link = AgentsNav.linkFrom(
        host = args?.getString(AgentsNav.ARG_HOST),
        agent = args?.getString(AgentsNav.ARG_AGENT),
        permission = args?.getBoolean(AgentsNav.ARG_PERMISSION, false) ?: false,
    )
    if (link == null) {
        // A malformed route (never produced by the app): nothing to show but the way back.
        LaunchedEffect(Unit) { onBack() }
        return
    }
    AgentsRoute(
        host = link.host,
        core = core,
        onBack = onBack,
        link = link.takeIf { it.agentSession != null || it.permission },
    )
}

/**
 * Host → Agents (mobile.md 5.6): the agent sessions of [host], their transcripts, permission
 * requests and the prompt field. [link] comes from a push notification (5.7), if any.
 */
@Composable
fun AgentsRoute(host: String, core: MobileCoreInterface, onBack: () -> Unit, link: AgentsDeepLink? = null) {
    val vm: AgentsViewModel = viewModel(key = "agents:$host", factory = AgentsViewModel.factory(host, core, link))
    val state by vm.state.collectAsStateWithLifecycle()
    // "Hide content in the app switcher and screenshots", default on (5.8, 15.2 P3).
    // Read off the main thread; protected until the read says otherwise.
    val secure by produceState(initialValue = true, core) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                CoreLibrary.ensureLoaded()
                core.settings().secureScreen
            }.getOrDefault(true)
        }
    }
    SecureWhileShown(secure)
    LifecycleStartEffect(vm) {
        vm.controller.onStart()
        onStopOrDispose { }
    }
    AgentsScreen(state = state, controller = vm.controller, onBack = onBack)
}

// ==================================================================== screen

@Composable
fun AgentsScreen(state: AgentsUiState, controller: AgentsController, onBack: () -> Unit) {
    BackHandler(enabled = state.selected != null) { controller.deselect() }
    val now = rememberNow(active = state.pending.isNotEmpty())
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.ink)
            .safeDrawingPadding(),
    ) {
        TopBar(
            title = state.selectedSession?.let { sessionTitle(it) } ?: AgentsText.TITLE,
            onBack = { if (state.selected != null) controller.deselect() else onBack() },
        )
        StatusBanner(state.status, onRetry = controller::open)
        state.notice?.let { Notice(it, onDismiss = controller::dismissNotice) }
        if (state.selected == null) {
            SessionList(state, now, controller)
        } else {
            TranscriptPane(state, now, controller)
        }
    }
}

@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Palette.ink2)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(AgentsText.BACK, color = Palette.crimsonBright)
        }
        Text(
            text = title,
            color = Palette.chalk,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp)
                .semantics { heading() },
        )
    }
}

@Composable
private fun StatusBanner(status: ChannelStatus, onRetry: () -> Unit) {
    when (status) {
        ChannelStatus.Open -> Unit
        ChannelStatus.Opening -> Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(color = Palette.crimsonBright, strokeWidth = 2.dp, modifier = Modifier.width(20.dp))
            Spacer(Modifier.width(12.dp))
            Text(AgentsText.OPENING, color = Palette.chalkDim, style = MaterialTheme.typography.bodyMedium)
        }
        is ChannelStatus.Failed -> ProblemBanner(status.message, AgentsText.RETRY, onRetry)
        is ChannelStatus.Closed -> ProblemBanner(status.message, AgentsText.RECONNECT, onRetry)
    }
}

@Composable
private fun ProblemBanner(message: String, action: String, onAction: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp)
            .background(Palette.ink3, RoundedCornerShape(8.dp))
            .border(1.dp, Palette.crimsonDeep, RoundedCornerShape(8.dp))
            .padding(12.dp),
    ) {
        Text(
            text = message,
            color = Palette.chalk,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Spacer(Modifier.heightIn(min = 8.dp))
        OutlinedButton(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(action, color = Palette.crimsonBright)
        }
    }
}

@Composable
private fun Notice(text: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .background(Palette.ink3, RoundedCornerShape(8.dp))
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            color = Palette.chalk,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 8.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(AgentsText.DISMISS, color = Palette.crimsonBright)
        }
    }
}

// ==================================================================== session list

@Composable
private fun SessionList(state: AgentsUiState, now: Long, controller: AgentsController) {
    val titles = remember(state.sessions) { state.sessions.associate { it.id to sessionTitle(it) } }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(12.dp),
    ) {
        // Waiting permission requests first (5.6: "a card at the top").
        items(state.pending, key = { "p:" + it.id }, contentType = { "permission" }) { request ->
            PermissionCard(
                request = request,
                sessionTitle = titles[request.agentSession],
                canDecide = state.canDecide,
                deciding = request.id in state.deciding,
                now = now,
                onDecide = { allow -> controller.decide(request.id, allow) },
                onOpen = { controller.select(request.agentSession) },
            )
        }
        if (state.sessions.isEmpty() && state.status == ChannelStatus.Open) {
            item(key = "empty", contentType = "empty") {
                Text(
                    text = AgentsText.EMPTY,
                    color = Palette.chalkDim,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            }
        }
        items(state.sessions, key = { "s:" + it.id }, contentType = { "session" }) { session ->
            SessionRow(session, state.pendingCount(session.id)) { controller.select(session.id) }
        }
    }
}

@Composable
private fun SessionRow(session: AgentSession, pending: Int, onOpen: () -> Unit) {
    val stateText = AgentsText.state(session.state)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .background(Palette.ink2, RoundedCornerShape(8.dp))
            .clickable(onClickLabel = AgentsText.OPEN_TRANSCRIPT, onClick = onOpen)
            .semantics(mergeDescendants = true) { }
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = sessionTitle(session),
                color = Palette.chalk,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            StateChip(session.state, stateText)
        }
        Text(
            text = session.agent,
            color = Palette.chalkDim,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (session.cwd.isNotEmpty()) {
            Text(
                text = session.cwd,
                color = Palette.chalkDim,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (pending > 0) {
            Text(
                text = AgentsText.pendingCount(pending),
                color = Palette.crimsonBright,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
private fun StateChip(state: AgentState, text: String) {
    val (fg, border) = when (state) {
        AgentState.ATTENTION -> Palette.chalk to Palette.crimsonBright
        AgentState.WAITING -> Palette.crimsonBright to Palette.crimsonDeep
        AgentState.WORKING -> Palette.chalk to Palette.ink4
        else -> Palette.chalkDim to Palette.ink4
    }
    Text(
        text = text,
        color = fg,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier
            .padding(start = 8.dp)
            .border(1.dp, border, RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .semantics { contentDescription = AgentsText.stateLabel(text) },
    )
}

// ==================================================================== permission card

@Composable
private fun PermissionCard(
    request: PermissionRequest,
    sessionTitle: String?,
    canDecide: Boolean,
    deciding: Boolean,
    now: Long,
    onDecide: (Boolean) -> Unit,
    onOpen: (() -> Unit)?,
) {
    val left = secondsLeft(request.expiresMs, now)
    var showAll by rememberSaveable(request.id) { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Palette.ink3, RoundedCornerShape(8.dp))
            .border(1.dp, Palette.crimson, RoundedCornerShape(8.dp))
            .padding(12.dp),
    ) {
        Text(
            text = AgentsText.requestTitle(request.tool),
            color = Palette.chalk,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { heading() },
        )
        if (sessionTitle != null && onOpen != null) {
            TextButton(onClick = onOpen, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(sessionTitle, color = Palette.crimsonBright, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(
            text = request.inputSummary,
            color = Palette.chalk,
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            maxLines = if (showAll) Int.MAX_VALUE else 8,
            overflow = TextOverflow.Ellipsis,
        )
        if (request.inputSummary.length > 300 || request.inputSummary.count { it == '\n' } >= 8) {
            TextButton(onClick = { showAll = !showAll }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (showAll) AgentsText.SHOW_LESS else AgentsText.SHOW_MORE, color = Palette.crimsonBright)
            }
        }
        Text(
            text = if (left > 0) AgentsText.endsIn(left) else AgentsText.EXPIRED,
            color = Palette.chalkDim,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(vertical = 4.dp),
        )
        if (mayDecide(canDecide, request)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = { onDecide(true) },
                    enabled = !deciding && left > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.crimson, contentColor = Palette.chalk),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = AgentsText.allow(request.tool) },
                ) { Text(AgentsText.ALLOW) }
                OutlinedButton(
                    onClick = { onDecide(false) },
                    enabled = !deciding && left > 0,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = AgentsText.deny(request.tool) },
                ) { Text(AgentsText.DENY, color = Palette.chalk) }
                if (deciding) Text(AgentsText.SENDING, color = Palette.chalkDim, style = MaterialTheme.typography.labelMedium)
            }
        } else {
            // Read-only: the interface says this device may not answer (9).
            Column(modifier = Modifier.semantics(mergeDescendants = true) { }) {
                Text(AgentsText.ADMIN_ONLY, color = Palette.chalk, style = MaterialTheme.typography.labelLarge)
                Text(AgentsText.ADMIN_ONLY_DETAIL, color = Palette.chalkDim, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ==================================================================== transcript

@Composable
private fun TranscriptPane(state: AgentsUiState, now: Long, controller: AgentsController) {
    val session = state.selectedSession
    val transcript = state.transcript
    val rows = transcript?.rows ?: emptyList()
    val older = transcript?.takeIf { it.more }
    val header = if (older != null) 1 else 0
    val listState = rememberLazyListState()
    var lastCount by remember(state.selected) { mutableIntStateOf(0) }
    var lastNewest by remember(state.selected) { mutableStateOf<String?>(null) }
    val newest = rows.lastOrNull()?.key

    // Follow streaming output while the newest row is in view; never jump while reading
    // older output, and stay put when an older page is put in front.
    LaunchedEffect(state.selected, rows.size, newest) {
        val appended = newest != lastNewest
        if (rows.isNotEmpty() && appended) {
            val lastVisible = (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) - header
            if (shouldFollow(lastVisible, lastCount)) listState.scrollToItem(header + rows.size - 1)
        }
        lastCount = rows.size
        lastNewest = newest
    }

    Column(modifier = Modifier.fillMaxSize().imePadding()) {
        if (session != null) SessionHeader(session)
        if (state.permissionLink != null && state.permissionLink == state.selected &&
            state.selectedPending.isEmpty() && state.status == ChannelStatus.Open
        ) {
            Text(
                text = AgentsText.REQUEST_GONE,
                color = Palette.chalkDim,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        for (request in state.selectedPending) {
            Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                PermissionCard(
                    request = request,
                    sessionTitle = null,
                    canDecide = state.canDecide,
                    deciding = request.id in state.deciding,
                    now = now,
                    onDecide = { allow -> controller.decide(request.id, allow) },
                    onOpen = null,
                )
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (older != null) {
                item(key = "older", contentType = "older") {
                    TextButton(
                        onClick = controller::loadOlder,
                        enabled = !older.loadingOlder,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text(
                            if (older.loadingOlder) AgentsText.LOADING_OLDER else AgentsText.LOAD_OLDER,
                            color = Palette.crimsonBright,
                        )
                    }
                }
            }
            if (rows.isEmpty()) {
                item(key = "none", contentType = "none") {
                    Text(AgentsText.NO_TRANSCRIPT, color = Palette.chalkDim, style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(rows, key = { it.key }, contentType = { it.kind }) { row ->
                TranscriptRowView(row, expanded = row.key in state.expanded) { controller.toggleExpanded(row.key) }
            }
        }
        PromptBar(state, controller)
    }
}

@Composable
private fun SessionHeader(session: AgentSession) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Palette.ink2)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics(mergeDescendants = true) { },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = session.agent,
                color = Palette.chalkDim,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Status changes arrive with on_sessions and are announced politely.
            Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                StateChip(session.state, AgentsText.state(session.state))
            }
        }
        if (session.cwd.isNotEmpty()) {
            Text(
                text = session.cwd,
                color = Palette.chalkDim,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TranscriptRowView(row: TranscriptRow, expanded: Boolean, onToggle: () -> Unit) {
    val accent = roleColor(row.role)
    val time = remember(row.timeMs) { formatTime(row.timeMs) }
    Row(modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }) {
        Box(
            Modifier
                .width(3.dp)
                .heightIn(min = 24.dp)
                .background(accent),
        )
        Column(modifier = Modifier.padding(start = 8.dp).weight(1f)) {
            Text(
                text = "${row.role} · ${AgentsText.kind(row.kind)} · $time",
                color = Palette.chalkDim,
                style = MaterialTheme.typography.labelSmall,
            )
            val thinking = row.kind == TranscriptKind.THINKING
            val body = if (row.collapsible && !expanded) row.preview else row.text
            Text(
                text = body,
                color = if (thinking) Palette.chalkDim else Palette.chalk,
                style = if (row.kind == TranscriptKind.TEXT) {
                    MaterialTheme.typography.bodyMedium
                } else {
                    MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontStyle = if (thinking) FontStyle.Italic else FontStyle.Normal,
                    )
                },
                maxLines = if (row.collapsible && !expanded) 1 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.collapsible && (row.text.length > row.preview.length || row.text.contains('\n'))) {
                TextButton(onClick = onToggle, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (expanded) AgentsText.SHOW_LESS else AgentsText.SHOW_MORE, color = Palette.crimsonBright)
                }
            }
        }
    }
}

@Composable
private fun PromptBar(state: AgentsUiState, controller: AgentsController) {
    val session = state.selectedSession ?: return
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Palette.ink2)
            .padding(8.dp),
    ) {
        when {
            session.readOnly -> Text(AgentsText.PROMPT_VIEW_ONLY, color = Palette.chalkDim, style = MaterialTheme.typography.bodySmall)
            session.state.isOver() -> Text(AgentsText.PROMPT_ENDED, color = Palette.chalkDim, style = MaterialTheme.typography.bodySmall)
            else -> Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.draft,
                    onValueChange = controller::setDraft,
                    enabled = state.canPrompt && !state.promptSending,
                    label = { Text(AgentsText.PROMPT_LABEL) },
                    modifier = Modifier.weight(1f),
                    maxLines = 5,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Palette.chalk,
                        unfocusedTextColor = Palette.chalk,
                        focusedBorderColor = Palette.crimsonBright,
                        unfocusedBorderColor = Palette.ink4,
                        focusedLabelColor = Palette.crimsonBright,
                        unfocusedLabelColor = Palette.chalkDim,
                        cursorColor = Palette.crimsonBright,
                    ),
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = controller::sendPrompt,
                    enabled = state.canPrompt && !state.promptSending && state.draft.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.crimson, contentColor = Palette.chalk),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(if (state.promptSending) AgentsText.SENDING else AgentsText.PROMPT_SEND) }
            }
        }
    }
}

// ==================================================================== helpers

/** A session's display title: its title, else the agent's name. */
internal fun sessionTitle(s: AgentSession): String = s.title.ifBlank { s.agent }

private fun roleColor(role: String): Color = when (role.lowercase()) {
    "user" -> Palette.crimsonBright
    "assistant", "agent" -> Palette.chalk
    else -> Palette.chalkDim
}

private fun formatTime(ms: ULong): String =
    if (ms == 0UL) "" else DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(ms.toLong()))

/** The wall clock, ticking once a second while [active] (permission countdowns). */
@Composable
private fun rememberNow(active: Boolean): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(active) {
        while (active) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    return now
}
