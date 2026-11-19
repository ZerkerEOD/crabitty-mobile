package io.zerkersec.crabitty.ui.agents

import io.zerkersec.crabitty.core.AgentSession
import io.zerkersec.crabitty.core.AgentsChannelInterface
import io.zerkersec.crabitty.core.AgentsEvents
import io.zerkersec.crabitty.core.PermissionOutcome
import io.zerkersec.crabitty.core.PermissionRequest
import io.zerkersec.crabitty.core.TranscriptEntry
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The logic of the agents screens (mobile.md 5.6, 9), free of Android classes so it runs in
 * JVM unit tests. Every method is called on the UI thread; callbacks from the core arrive on
 * core threads and are moved to the UI thread through [post] before they touch [state].
 *
 * Transcript handling (mobile.md 11.2): opening a transcript reads `AgentsChannel::transcript`
 * ("the transcript loaded so far") once. After that `on_transcript` carries only entries not
 * delivered before, oldest first: they are appended ([appendNew]). After `load_more` the older
 * page arrives first, in a callback of its own: it goes in front ([prependOlder]). A burst of
 * callbacks while one hand-over to the UI thread is queued costs one update (streaming).
 *
 * Stale callbacks: every open gets a generation number; callbacks of an older channel (one
 * closed or replaced by a reconnect) are dropped.
 */
class AgentsController(
    private val host: String,
    private val opener: AgentsOpener,
    private val scope: CoroutineScope,
    private val post: UiPoster,
    link: AgentsDeepLink? = null,
) {
    private val _state = MutableStateFlow(
        AgentsUiState(host = host, permissionLink = link?.takeIf { it.permission }?.agentSession),
    )
    val state: StateFlow<AgentsUiState> = _state.asStateFlow()

    private var channel: AgentsChannelInterface? = null
    private var generation = 0
    private var closedForGood = false

    /** The agent session a deep link asked for, until the session list shows it or not. */
    private var focusRequest: String? = link?.agentSession

    /** Entries of the open transcript, oldest first (at most [MAX_ROWS]). */
    private var held: List<TranscriptEntry> = emptyList()

    /** Tool names of requests, kept to word their outcome after they leave [state]. */
    private val toolOf = HashMap<String, String>()

    // ---------------------------------------------------------------- channel lifecycle

    /** Opens (or reopens) the channel. Safe to call again at any time. */
    fun open() {
        if (closedForGood) return
        val gen = ++generation
        dropChannel()
        update { it.copy(status = ChannelStatus.Opening, deciding = emptySet(), promptSending = false) }
        val events = Events(gen)
        scope.launch {
            val result = try {
                Result.success(opener.open(host, events))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Result.failure(e)
            }
            post.post { opened(gen, result) }
        }
    }

    private fun opened(gen: Int, result: Result<AgentsChannelInterface>) {
        val ch = result.getOrNull()
        if (gen != generation || closedForGood) {
            ch?.let(::releaseChannel)
            return
        }
        if (ch == null) {
            val error = result.exceptionOrNull() ?: IllegalStateException()
            update { it.copy(status = ChannelStatus.Failed(AgentsText.error(error))) }
            return
        }
        channel = ch
        val canDecide = runCatching { ch.canDecide() }.getOrDefault(false)
        val sessions = runCatching { ch.sessions() }.getOrDefault(emptyList())
        val pending = runCatching { ch.pending() }.getOrDefault(emptyList())
        pending.forEach { toolOf[it.id] = it.tool }
        update {
            it.copy(
                status = ChannelStatus.Open,
                canDecide = canDecide,
                pending = orderPending(pending),
            )
        }
        applySessions(sessions)
        // A reconnect keeps the open transcript: follow it again on the new channel.
        _state.value.selected?.let { follow(ch, it) }
    }

    /** The app came back to the foreground: reopen a channel the core closed meanwhile (12.2). */
    fun onStart() {
        when (_state.value.status) {
            is ChannelStatus.Closed, is ChannelStatus.Failed -> open()
            else -> Unit
        }
    }

    /** The screen is gone for good (the view model is cleared). */
    fun close() {
        closedForGood = true
        generation++
        dropChannel()
    }

    private fun dropChannel() {
        val ch = channel ?: return
        channel = null
        _state.value.selected?.let { id -> runCatching { ch.unsubscribe(id) } }
        releaseChannel(ch)
    }

    // ---------------------------------------------------------------- sessions and transcript

    private fun applySessions(sessions: List<AgentSession>) {
        update { it.copy(sessions = orderSessions(sessions, it.pending)) }
        val want = focusRequest ?: return
        if (sessions.any { it.id == want }) {
            focusRequest = null
            select(want)
        } else if (sessions.isNotEmpty()) {
            // The list arrived without it: the session from the notification has gone.
            focusRequest = null
            update { it.copy(notice = AgentsText.SESSION_GONE, permissionLink = null) }
        }
    }

    /** Opens the transcript of [agentSession]. */
    fun select(agentSession: String) {
        val previous = _state.value.selected
        if (previous == agentSession) return
        val ch = channel
        if (previous != null && ch != null) runCatching { ch.unsubscribe(previous) }
        held = emptyList()
        update {
            it.copy(
                selected = agentSession,
                transcript = TranscriptView(agentSession, emptyList(), more = false, loadingOlder = false),
                expanded = emptySet(),
                draft = "",
                promptSending = false,
            )
        }
        if (ch != null) follow(ch, agentSession)
    }

    /** Back from the transcript to the list. */
    fun deselect() {
        val previous = _state.value.selected ?: return
        channel?.let { ch -> runCatching { ch.unsubscribe(previous) } }
        held = emptyList()
        update { it.copy(selected = null, transcript = null, expanded = emptySet(), draft = "", promptSending = false) }
    }

    /** Subscribes and reads the transcript loaded so far, once; later entries come as batches. */
    private fun follow(ch: AgentsChannelInterface, agentSession: String) {
        runCatching { ch.subscribe(agentSession) }
        val snapshot = runCatching { ch.transcript(agentSession) }.getOrDefault(emptyList())
        // A reconnect re-reads: the new channel's snapshot replaces what was held, unless it is
        // empty (the entries then arrive as batches and are merged with what is shown).
        if (snapshot.isNotEmpty()) held = appendNew(emptyList(), snapshot)
        showHeld(agentSession, more = null, olderArrived = false)
    }

    /** Asks for older entries (pagination, 5.6 "large transcripts"). */
    fun loadOlder() {
        val ch = channel ?: return
        val t = _state.value.transcript ?: return
        if (!t.more || t.loadingOlder) return
        val ok = runCatching { ch.loadMore(t.agentSession) }
        update {
            it.copy(
                transcript = it.transcript?.copy(loadingOlder = ok.isSuccess),
                notice = ok.exceptionOrNull()?.let(AgentsText::error) ?: it.notice,
            )
        }
    }

    fun toggleExpanded(key: String) {
        update { it.copy(expanded = if (key in it.expanded) it.expanded - key else it.expanded + key) }
    }

    private class Batch(val gen: Int, val agentSession: String, val entries: List<TranscriptEntry>, val more: Boolean)

    private val queuedBatches = ConcurrentLinkedQueue<Batch>()
    private val refreshQueued = ConcurrentHashMap.newKeySet<Int>()

    /** On a core thread: queue the batch and at most one refresh per generation. */
    private fun transcriptArrived(gen: Int, batch: Batch) {
        queuedBatches.add(batch)
        if (refreshQueued.add(gen)) {
            post.post {
                refreshQueued.remove(gen)
                val drained = ArrayList<Batch>()
                while (true) drained.add(queuedBatches.poll() ?: break)
                val selected = _state.value.selected ?: return@post
                val mine = drained.filter { it.gen == generation && it.agentSession == selected }
                if (mine.isEmpty()) return@post
                var waitingOlder = _state.value.transcript?.loadingOlder == true
                var olderArrived = false
                for (b in mine) {
                    if (waitingOlder || isOlderPage(held, b.entries)) {
                        // The first callback after load_more is the older page (11.2).
                        held = prependOlder(held, b.entries)
                        if (waitingOlder) olderArrived = true
                        waitingOlder = false
                    } else {
                        held = appendNew(held, b.entries)
                    }
                }
                showHeld(selected, mine.last().more, olderArrived)
            }
        }
    }

    /** Shows [held] as the open transcript's rows. */
    private fun showHeld(agentSession: String, more: Boolean?, olderArrived: Boolean) {
        val entries = held
        update {
            val old = it.transcript
            if (it.selected != agentSession) return@update it
            it.copy(
                transcript = TranscriptView(
                    agentSession = agentSession,
                    rows = buildRows(entries),
                    // The phone keeps MAX_ROWS entries: with that many held, it asks for no more.
                    more = entries.size < MAX_ROWS && (more ?: old?.more ?: false),
                    loadingOlder = (old?.loadingOlder ?: false) && !olderArrived,
                ),
            )
        }
    }

    // ---------------------------------------------------------------- permissions

    /**
     * Answers a permission request. Refused here unless [mayDecide] holds; the core refuses too
     * (`decide` fails unless `can_decide`), and so do the plugin and the daemon (9, P11).
     */
    fun decide(id: String, allow: Boolean) {
        val s = _state.value
        val request = s.pending.firstOrNull { it.id == id } ?: return
        if (id in s.deciding) return
        if (!mayDecide(s.canDecide, request)) {
            update { it.copy(notice = AgentsText.ADMIN_ONLY) }
            return
        }
        val ch = channel ?: return
        update { it.copy(deciding = it.deciding + id) }
        try {
            ch.decide(id, allow)
            // Stays "sending" until on_permission_closed or a failed on_result.
        } catch (e: Throwable) {
            update { it.copy(deciding = it.deciding - id, notice = AgentsText.error(e)) }
        }
    }

    private fun permissionArrived(request: PermissionRequest) {
        toolOf[request.id] = request.tool
        update {
            val pending = upsertPending(it.pending, request)
            it.copy(pending = pending, sessions = orderSessions(it.sessions, pending))
        }
    }

    private fun permissionClosed(id: String, outcome: PermissionOutcome) {
        val tool = toolOf.remove(id)
        update {
            val pending = it.pending.filter { r -> r.id != id }
            it.copy(
                pending = pending,
                sessions = orderSessions(it.sessions, pending),
                deciding = it.deciding - id,
                notice = if (tool != null) AgentsText.outcome(tool, outcome) else it.notice,
            )
        }
    }

    // ---------------------------------------------------------------- prompt

    fun setDraft(text: String) {
        update { it.copy(draft = text) }
    }

    /** Sends the draft to the open agent session (read-write and admin devices, 5.6). */
    fun sendPrompt() {
        val s = _state.value
        val id = s.selected ?: return
        val text = s.draft.trim()
        if (text.isEmpty() || s.promptSending || !s.canPrompt) return
        val ch = channel ?: return
        update { it.copy(promptSending = true) }
        try {
            ch.prompt(id, text)
            update { it.copy(promptSending = false, draft = "") }
        } catch (e: Throwable) {
            update { it.copy(promptSending = false, notice = AgentsText.error(e)) }
        }
    }

    // ---------------------------------------------------------------- results and closing

    /** `on_result`: `op` is exactly "decide" or "prompt" (11.2); anything else is ignored. */
    private fun result(op: String, ok: Boolean, message: String) {
        if (ok) return
        val notice = AgentsText.operationFailed(op, message) ?: return
        update {
            it.copy(
                notice = notice,
                // The failed answer does not say which request: let the user try again.
                deciding = if (op == AgentsText.OP_DECIDE) emptySet() else it.deciding,
            )
        }
    }

    private fun closedByCore(reason: String) {
        val ch = channel
        channel = null
        ch?.let(::releaseChannel)
        update {
            it.copy(
                status = ChannelStatus.Closed(AgentsText.channelClosed(reason)),
                pending = emptyList(),
                deciding = emptySet(),
                promptSending = false,
                sessions = orderSessions(it.sessions, emptyList()),
            )
        }
    }

    fun dismissNotice() {
        update { it.copy(notice = null) }
    }

    private inline fun update(f: (AgentsUiState) -> AgentsUiState) {
        _state.value = f(_state.value)
    }

    /** The callback object of one channel generation. Methods run on core threads. */
    private inner class Events(private val gen: Int) : AgentsEvents {
        private fun onUi(block: () -> Unit) = post.post { if (gen == generation) block() }

        override fun onSessions(sessions: List<AgentSession>) = onUi { applySessions(sessions) }

        override fun onTranscript(agentSession: String, entries: List<TranscriptEntry>, more: Boolean) =
            transcriptArrived(gen, Batch(gen, agentSession, entries, more))

        override fun onPermission(request: PermissionRequest) = onUi { permissionArrived(request) }

        override fun onPermissionClosed(id: String, outcome: PermissionOutcome) =
            onUi { permissionClosed(id, outcome) }

        override fun onResult(op: String, ok: Boolean, message: String) = onUi { result(op, ok, message) }

        override fun onClosed(reason: String) = onUi { closedByCore(reason) }
    }
}
