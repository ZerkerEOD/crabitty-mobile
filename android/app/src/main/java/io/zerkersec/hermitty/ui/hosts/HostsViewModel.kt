package io.zerkersec.hermitty.ui.hosts

import io.zerkersec.hermitty.core.MobileCoreInterface
import io.zerkersec.hermitty.core.RoutePref
import io.zerkersec.hermitty.ui.app.AppCore
import io.zerkersec.hermitty.ui.app.CoreSource
import io.zerkersec.hermitty.ui.app.CoreViewModel
import io.zerkersec.hermitty.ui.app.HostAlertEvent
import io.zerkersec.hermitty.ui.app.Outcome
import io.zerkersec.hermitty.ui.app.defaultWork
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HostsUiState(
    /** True until the first read finished. */
    val loading: Boolean = true,
    /** Pull to refresh in progress. */
    val refreshing: Boolean = false,
    val rows: List<HostRow> = emptyList(),
    /** The core could not be read at all (the list is unusable); a plain sentence. */
    val problem: String? = null,
    /** A one-shot message for a snackbar; cleared by [HostsViewModel.messageShown]. */
    val message: String? = null,
    /** A host forget in progress (its id). */
    val forgetting: String? = null,
)

/**
 * The host list (5.2) over `MobileCore::hosts` and the row actions. Pull to refresh re-reads
 * the core's state and reconnects nothing.
 */
class HostsViewModel(
    core: CoreSource = AppCore,
    hostsChanged: Flow<Unit> = AppCore.hostsChanged,
    alerts: Flow<HostAlertEvent> = AppCore.alerts,
    /** Hosts that refused this device as not paired (`HostAlert::Revoked`). */
    revokedHosts: Flow<Set<String>> = AppCore.revoked,
    private val now: () -> Long = System::currentTimeMillis,
    /** A host was forgotten (the ticket renewal follows the hosts, 7.4). */
    private val onHostsEdited: () -> Unit = AppCore::hostsEdited,
    scope: CoroutineScope? = null,
    work: CoroutineDispatcher = defaultWork,
) : CoreViewModel(core, scope, work) {
    private val mutable = MutableStateFlow(HostsUiState())
    val state: StateFlow<HostsUiState> = mutable

    /** The latest [revokedHosts] value; the rows carry it as a warning. */
    @Volatile
    private var revoked: Set<String> = emptySet()

    /** The host the pending alert [HostsUiState.message] is about; it is dropped with the host. */
    @Volatile
    private var messageHost: String? = null

    init {
        this.scope.launch {
            revokedHosts.collect { set ->
                revoked = set
                mutable.update { s -> s.copy(rows = s.rows.map { it.withRevoked(it.id in set) }) }
            }
        }
        this.scope.launch { hostsChanged.collect { reload() } }
        this.scope.launch {
            alerts.collect { event ->
                val row = mutable.value.rows.firstOrNull { it.id == event.host }
                if (row == null && !mutable.value.loading) return@collect
                messageHost = event.host
                mutable.update { it.copy(message = alertText(row?.title ?: "A host", event.alert)) }
            }
        }
        refresh()
    }

    /** Re-reads the host list (also pull to refresh). */
    fun refresh() {
        mutable.update { it.copy(refreshing = !it.loading) }
        scope.launch { reload() }
    }

    private suspend fun reload() {
        when (val r = attempt { it.hosts() }) {
            is Outcome.Ok -> {
                val t = now()
                val marked = revoked
                // Revoked = the core's persisted mark (from the start) or an alert in this process.
                val rows = r.value.map { HostRow.from(it, t, it.id in marked) }.sortedBy { it.title.lowercase() }
                // An alert about a host that is gone (forgotten meanwhile) is not shown any more.
                val stale = messageHost?.let { id -> rows.none { it.id == id } } == true
                if (stale) messageHost = null
                mutable.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        rows = rows,
                        problem = null,
                        message = if (stale) null else it.message,
                    )
                }
            }
            is Outcome.Failed -> mutable.update {
                it.copy(loading = false, refreshing = false, problem = r.message)
            }
        }
    }

    /** Renames locally; a blank [label] removes the local label. */
    fun rename(id: String, label: String) {
        val clean = label.trim().takeIf { it.isNotEmpty() }
        act { it.setHostLabel(id, clean) }
    }

    fun setRoutePref(id: String, pref: RoutePref) = act { it.setRoutePref(id, pref) }

    fun setNotifications(id: String, on: Boolean) = act { it.setHostPush(id, on) }

    /** Forgets the host (6.4); with [tellHost] the core first sends `DeviceLeave`. */
    fun forget(id: String, tellHost: Boolean) {
        mutable.update { it.copy(forgetting = id) }
        scope.launch {
            val r = attempt { it.forgetHost(id, tellHost) }
            mutable.update { it.copy(forgetting = null) }
            when (r) {
                is Outcome.Ok -> {
                    onHostsEdited()
                    reload()
                }
                is Outcome.Failed -> mutable.update { it.copy(message = r.message) }
            }
        }
    }

    fun messageShown() {
        messageHost = null
        mutable.update { it.copy(message = null) }
    }

    private fun act(call: suspend (MobileCoreInterface) -> Unit) {
        scope.launch {
            when (val r = attempt(call)) {
                is Outcome.Ok -> reload()
                is Outcome.Failed -> mutable.update { it.copy(message = r.message) }
            }
        }
    }
}
