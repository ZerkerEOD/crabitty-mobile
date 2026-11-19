package io.zerkersec.crabitty.ui.sessions

import io.zerkersec.crabitty.core.DeviceRole
import io.zerkersec.crabitty.core.HostSummary
import io.zerkersec.crabitty.core.SessionSummary
import io.zerkersec.crabitty.ui.app.AppCore
import io.zerkersec.crabitty.ui.app.CoreSource
import io.zerkersec.crabitty.ui.app.CoreViewModel
import io.zerkersec.crabitty.ui.app.HostRevoked
import io.zerkersec.crabitty.ui.app.Outcome
import io.zerkersec.crabitty.ui.app.defaultWork
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One row of the session list (5.4). */
data class SessionRow(
    val id: String,
    val name: String,
    /** "2 tabs, 3 panes, 120 x 40". */
    val layout: String,
    /** "2 attached", or null when nobody is attached. */
    val clients: String?,
    /** "Last attached 5 minutes ago", or null when never. */
    val lastAttached: String?,
    val dormant: Boolean,
    val tmux: Boolean,
)

data class SessionsUiState(
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    /** The host's title (local label or name); empty until read. */
    val hostTitle: String = "",
    val role: DeviceRole? = null,
    /** 5.4: a pairing with `key_changed` refuses to connect. */
    val keyChanged: Boolean = false,
    /** The host no longer knows this device: pair again or remove it ([HostRevoked]). */
    val revoked: Boolean = false,
    val sessions: List<SessionRow> = emptyList(),
    /** The list could not be read; a plain sentence. */
    val problem: String? = null,
    val message: String? = null,
    /** The host is gone (forgotten here or elsewhere): the screen goes back. */
    val gone: Boolean = false,
) {
    /** "New session" is offered to read-write and admin roles only (5.4). */
    val canCreate: Boolean get() = role != null && role != DeviceRole.READ_ONLY && !keyChanged && !revoked
}

/** The session list of one host (5.4) over `MobileCore::host` and `MobileCore::sessions`. */
class SessionsViewModel(
    private val hostId: String,
    core: CoreSource = AppCore,
    hostsChanged: Flow<Unit> = AppCore.hostsChanged,
    /** Hosts that refused this device as not paired (`HostAlert::Revoked`). */
    revokedHosts: Flow<Set<String>> = AppCore.revoked,
    private val now: () -> Long = System::currentTimeMillis,
    /** The host was forgotten (the ticket renewal follows the hosts, 7.4). */
    private val onHostsEdited: () -> Unit = AppCore::hostsEdited,
    scope: CoroutineScope? = null,
    work: CoroutineDispatcher = defaultWork,
) : CoreViewModel(core, scope, work) {
    private val mutable = MutableStateFlow(SessionsUiState())
    val state: StateFlow<SessionsUiState> = mutable

    /** The core's persisted mark (`HostSummary.revoked`), from the last read of the host. */
    @Volatile
    private var revokedOnHost = false

    /** The latest in-memory mark (`HostAlert::Revoked` in this process). */
    @Volatile
    private var revokedNow = false

    init {
        this.scope.launch {
            hostsChanged.collect {
                val was = mutable.value.revoked
                readHost()
                // Paired again (the core's mark is gone): read the sessions.
                if (was && !mutable.value.revoked) refresh()
            }
        }
        this.scope.launch {
            revokedHosts.collect { set ->
                revokedNow = hostId in set
                val isRevoked = revokedNow || revokedOnHost
                val was = mutable.value.revoked
                mutable.update { it.copy(revoked = isRevoked) }
                // Paired again (the mark is gone): read the sessions.
                if (was && !isRevoked) refresh()
            }
        }
        refresh()
    }

    fun refresh() {
        mutable.update { it.copy(refreshing = !it.loading) }
        scope.launch {
            val host = readHost() ?: return@launch
            if (host.revoked) {
                // Marked by the core (kept across restarts): it does not dial the host.
                mutable.update { it.copy(loading = false, refreshing = false, sessions = emptyList(), problem = null) }
                return@launch
            }
            if (host.keyChanged) {
                // Refuses to connect (6.5); the screen shows how to pair again.
                mutable.update { it.copy(loading = false, refreshing = false, sessions = emptyList(), problem = null) }
                return@launch
            }
            when (val r = attempt { it.sessions(hostId) }) {
                is Outcome.Ok -> {
                    val t = now()
                    val rows = sortSessions(r.value).map { describe(it, t) }
                    mutable.update {
                        it.copy(loading = false, refreshing = false, sessions = rows, problem = null, revoked = false)
                    }
                }
                is Outcome.Failed -> mutable.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        problem = r.message,
                        sessions = if (r.revoked) emptyList() else it.sessions,
                        revoked = it.revoked || r.revoked,
                    )
                }
            }
        }
    }

    /** Reads the host's summary; marks the screen gone when the host no longer exists. */
    private suspend fun readHost(): HostSummary? {
        return when (val r = attempt { it.host(hostId) }) {
            is Outcome.Ok -> {
                val host = r.value
                if (host == null) {
                    mutable.update { it.copy(loading = false, refreshing = false, gone = true) }
                    null
                } else {
                    revokedOnHost = host.revoked
                    val revoked = host.revoked || revokedNow
                    mutable.update {
                        it.copy(
                            hostTitle = host.label?.takeIf { l -> l.isNotBlank() } ?: host.name,
                            // The effective role: it can change on the host without pairing.
                            role = host.role,
                            keyChanged = host.keyChanged,
                            revoked = revoked,
                        )
                    }
                    host
                }
            }
            is Outcome.Failed -> {
                mutable.update { it.copy(loading = false, refreshing = false, problem = r.message) }
                null
            }
        }
    }

    /** "Forget host" from the key-changed notice (6.5: forget, then pair again), and "Remove" of a revoked host. */
    fun forgetHost() {
        scope.launch {
            when (val r = attempt { it.forgetHost(hostId, false) }) {
                is Outcome.Ok -> {
                    onHostsEdited()
                    mutable.update { it.copy(gone = true) }
                }
                is Outcome.Failed -> mutable.update { it.copy(message = r.message) }
            }
        }
    }

    fun messageShown() {
        mutable.update { it.copy(message = null) }
    }

    companion object {
        /** Most recently attached first, then the newest; never attached sessions last. */
        fun sortSessions(list: List<SessionSummary>): List<SessionSummary> =
            list.sortedWith(
                compareByDescending<SessionSummary> { it.lastAttachedMs?.toLong() ?: Long.MIN_VALUE }
                    .thenByDescending { it.createdMs.toLong() }
                    .thenBy { it.name },
            )

        fun describe(s: SessionSummary, nowMs: Long): SessionRow {
            val tabs = s.tabs.toInt()
            val panes = s.panes.toInt()
            val layout = buildString {
                append(plural(tabs, "tab"))
                append(", ")
                append(plural(panes, "pane"))
                append(", ")
                append(s.cols.toInt()).append(" x ").append(s.rows.toInt())
            }
            val clients = s.clients.toInt().takeIf { it > 0 }?.let { "$it attached" }
            val last = s.lastAttachedMs?.let { "Last attached " + ago(nowMs - it.toLong()) }
            return SessionRow(s.id, s.name, layout, clients, last, s.dormant, s.tmux)
        }

        private fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

        /** A coarse relative time: "just now", "5 minutes ago", "3 hours ago", "2 days ago". */
        fun ago(deltaMs: Long): String {
            val s = (deltaMs.coerceAtLeast(0)) / 1000
            return when {
                s < 60 -> "just now"
                s < 3_600 -> plural((s / 60).toInt(), "minute") + " ago"
                s < 86_400 -> plural((s / 3_600).toInt(), "hour") + " ago"
                else -> plural((s / 86_400).toInt(), "day") + " ago"
            }
        }
    }
}
