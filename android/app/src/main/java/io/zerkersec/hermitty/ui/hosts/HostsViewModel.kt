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
    private val now: () -> Long = System::currentTimeMillis,
    /** A host was forgotten (the ticket renewal follows the hosts, 7.4). */
    private val onHostsEdited: () -> Unit = AppCore::hostsEdited,
    scope: CoroutineScope? = null,
    work: CoroutineDispatcher = defaultWork,
) : CoreViewModel(core, scope, work) {
    private val mutable = MutableStateFlow(HostsUiState())
    val state: StateFlow<HostsUiState> = mutable

    init {
        this.scope.launch { hostsChanged.collect { reload() } }
        this.scope.launch {
            alerts.collect { event ->
                val name = mutable.value.rows.firstOrNull { it.id == event.host }?.title ?: "A host"
                mutable.update { it.copy(message = alertText(name, event.alert)) }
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
                val rows = r.value.map { HostRow.from(it, t) }.sortedBy { it.title.lowercase() }
                mutable.update { it.copy(loading = false, refreshing = false, rows = rows, problem = null) }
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
