package io.zerkersec.crabitty.ui.agents

import io.zerkersec.crabitty.core.AgentSession
import io.zerkersec.crabitty.core.AgentState
import io.zerkersec.crabitty.core.PermissionRequest
import io.zerkersec.crabitty.core.TranscriptEntry
import io.zerkersec.crabitty.core.TranscriptKind

/** The agents channel as the screens see it. */
sealed class ChannelStatus {
    data object Opening : ChannelStatus()
    data object Open : ChannelStatus()

    /** Opening failed; [message] is a plain sentence. */
    data class Failed(val message: String) : ChannelStatus()

    /** The channel closed after it was open (`on_closed`, or the app went to the background). */
    data class Closed(val message: String) : ChannelStatus()
}

/** One transcript entry prepared for display. */
data class TranscriptRow(
    /** Stable across refreshes and older pages (list keys, expanded state). */
    val key: String,
    val role: String,
    val kind: TranscriptKind,
    /** The full text exactly as the core delivered it (sanitised there). */
    val text: String,
    val timeMs: ULong,
    /** Tool calls and results are collapsed by default (5.6); so is thinking. */
    val collapsible: Boolean,
    /** The first line, shown while collapsed. */
    val preview: String,
)

data class TranscriptView(
    val agentSession: String,
    val rows: List<TranscriptRow>,
    /** Older entries exist (`on_transcript`'s `more`). */
    val more: Boolean,
    val loadingOlder: Boolean,
)

data class AgentsUiState(
    val host: String,
    val status: ChannelStatus = ChannelStatus.Opening,
    /** `AgentsChannel::can_decide`: this device is admin for the host (9). */
    val canDecide: Boolean = false,
    /** Ordered by [orderSessions]. */
    val sessions: List<AgentSession> = emptyList(),
    /** Ordered by [orderPending]. */
    val pending: List<PermissionRequest> = emptyList(),
    /** The agent session whose transcript is open, if any. */
    val selected: String? = null,
    val transcript: TranscriptView? = null,
    /** Keys of expanded transcript rows. */
    val expanded: Set<String> = emptySet(),
    /** Permission ids whose answer is on its way. */
    val deciding: Set<String> = emptySet(),
    val draft: String = "",
    val promptSending: Boolean = false,
    /** A one-off sentence (an outcome or a failed operation); dismissed by the user. */
    val notice: String? = null,
    /** Set when the screen was opened from a permission notification for this agent session. */
    val permissionLink: String? = null,
) {
    val selectedSession: AgentSession?
        get() = selected?.let { id -> sessions.firstOrNull { it.id == id } }

    /** Pending requests of the open transcript (shown as cards at its top). */
    val selectedPending: List<PermissionRequest>
        get() = selected?.let { id -> pending.filter { it.agentSession == id } } ?: emptyList()

    fun pendingCount(agentSession: String): Int = pending.count { it.agentSession == agentSession }

    /** The prompt field is usable: open channel, a live session, read-write or admin (5.6). */
    val canPrompt: Boolean
        get() {
            val s = selectedSession ?: return false
            return status == ChannelStatus.Open && !s.readOnly && !s.state.isOver()
        }
}

/** Entries kept for one transcript on the phone (the core's model keeps 2000, too). */
const val MAX_ROWS = 2000

/** Characters of a collapsed entry's preview. */
const val PREVIEW_CHARS = 160

fun AgentState.isOver(): Boolean = this == AgentState.FINISHED || this == AgentState.ENDED

/**
 * The may-decide rule of mobile.md 9: Allow and Deny are offered only when the channel says
 * this device is admin (`can_decide`) and the request says this device may answer it
 * (`can_answer`). Both come from the interface; the shell never decides it on its own.
 */
fun mayDecide(channelCanDecide: Boolean, request: PermissionRequest): Boolean =
    channelCanDecide && request.canAnswer

/** Whole seconds until [expiresMs]; 0 when it has passed. */
fun secondsLeft(expiresMs: ULong, nowMs: Long): Long {
    val left = expiresMs.toLong() - nowMs
    return if (left <= 0) 0 else (left + 999) / 1000
}

/** Rank of a state in the list: what needs the user first (our choice). */
internal fun stateRank(state: AgentState): Int = when (state) {
    AgentState.ATTENTION -> 0
    AgentState.WAITING -> 1
    AgentState.WORKING -> 2
    AgentState.UNKNOWN -> 3
    AgentState.FINISHED -> 4
    AgentState.ENDED -> 5
}

/**
 * Session list order: sessions with a waiting permission request first, then by state
 * (needs attention, waiting, working, unknown, finished, ended), then the most recently
 * updated, then by id so equal sessions never swap places between updates.
 */
fun orderSessions(sessions: List<AgentSession>, pending: List<PermissionRequest>): List<AgentSession> {
    val asking = pending.mapTo(HashSet()) { it.agentSession }
    val unique = LinkedHashMap<String, AgentSession>()
    for (s in sessions) unique[s.id] = s // a repeated id keeps its newest record
    return unique.values.sortedWith(
        compareBy<AgentSession> { if (it.id in asking) 0 else 1 }
            .thenBy { stateRank(it.state) }
            .thenByDescending { it.updatedMs }
            .thenBy { it.id },
    )
}

/** Permission requests: the one that runs out first on top; ties by id. Duplicates dropped. */
fun orderPending(requests: List<PermissionRequest>): List<PermissionRequest> {
    val unique = LinkedHashMap<String, PermissionRequest>()
    for (r in requests) unique[r.id] = r
    return unique.values.sortedWith(compareBy<PermissionRequest> { it.expiresMs }.thenBy { it.id })
}

/** Inserts or replaces [request] by id. */
fun upsertPending(pending: List<PermissionRequest>, request: PermissionRequest): List<PermissionRequest> =
    orderPending(pending.filter { it.id != request.id } + request)

/**
 * Builds display rows, oldest first, keeping at most [MAX_ROWS] (the newest). A row's key is
 * its time plus its position among the entries with the same time, so the keys of entries
 * already shown do not change when older entries are prepended or newer ones appended.
 */
fun buildRows(entries: List<TranscriptEntry>): List<TranscriptRow> {
    val kept = if (entries.size > MAX_ROWS) entries.subList(entries.size - MAX_ROWS, entries.size) else entries
    val seen = HashMap<ULong, Int>()
    return kept.map { e ->
        val n = seen.getOrDefault(e.timeMs, 0)
        seen[e.timeMs] = n + 1
        val collapsible = e.kind != TranscriptKind.TEXT
        TranscriptRow(
            key = "${e.timeMs}/$n",
            role = e.role,
            kind = e.kind,
            text = e.text,
            timeMs = e.timeMs,
            collapsible = collapsible,
            preview = preview(e.text),
        )
    }
}

/** The first non-blank line, cut to [PREVIEW_CHARS]. */
fun preview(text: String): String {
    val line = text.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: ""
    return if (line.length > PREVIEW_CHARS) line.take(PREVIEW_CHARS - 1) + "…" else line
}

/**
 * Appends a batch of `on_transcript` to [current]. The core delivers only entries not delivered
 * before, oldest first (mobile.md 11.2), so a batch normally goes on the end as it is. Entries
 * at or before the newest one held that are already present are skipped (a first page that
 * overlaps the snapshot read when the transcript was opened). Keeps at most [MAX_ROWS], the
 * newest.
 */
fun appendNew(current: List<TranscriptEntry>, batch: List<TranscriptEntry>): List<TranscriptEntry> {
    if (batch.isEmpty()) return current
    if (current.isEmpty()) return capEntries(batch)
    val newest = current.last().timeMs
    if (batch.first().timeMs > newest) return capEntries(current + batch)
    val tail = current.takeLastWhile { it.timeMs >= newest }.toMutableList()
    val out = ArrayList<TranscriptEntry>(current.size + batch.size)
    out.addAll(current)
    for (e in batch) {
        if (e.timeMs < newest) continue // older than what is held and not a page: a resend
        if (e.timeMs == newest && tail.remove(e)) continue // already held
        out.add(e)
    }
    return capEntries(out)
}

/**
 * Puts the older page that `load_more` brought (its own `on_transcript`, before any newer
 * entries) in front of [current]. Entries of the page already held are skipped. Keeps at most
 * [MAX_ROWS], the newest.
 */
fun prependOlder(current: List<TranscriptEntry>, page: List<TranscriptEntry>): List<TranscriptEntry> {
    if (page.isEmpty()) return current
    if (current.isEmpty()) return capEntries(page)
    val first = current.first().timeMs
    val head = current.takeWhile { it.timeMs <= first }.toMutableList()
    val older = page.filter { e -> e.timeMs < first || (e.timeMs == first && !head.remove(e)) }
    return capEntries(older + current)
}

/** Whether [batch] lies wholly before the first entry held: an older page. */
fun isOlderPage(current: List<TranscriptEntry>, batch: List<TranscriptEntry>): Boolean =
    current.isNotEmpty() && batch.isNotEmpty() && batch.last().timeMs < current.first().timeMs

private fun capEntries(entries: List<TranscriptEntry>): List<TranscriptEntry> =
    if (entries.size > MAX_ROWS) entries.subList(entries.size - MAX_ROWS, entries.size).toList() else entries

/**
 * Whether the transcript should follow new output: the user is looking at the newest row
 * (or within [slack] rows of it). Scrolled up to read, the list stays where it is.
 */
fun shouldFollow(lastVisibleIndex: Int, rowCountBefore: Int, slack: Int = 1): Boolean =
    rowCountBefore == 0 || lastVisibleIndex >= rowCountBefore - 1 - slack
