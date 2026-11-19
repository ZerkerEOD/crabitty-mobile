package io.zerkersec.crabitty.ui.app

import io.zerkersec.crabitty.core.AgentsChannel
import io.zerkersec.crabitty.core.AgentsEvents
import io.zerkersec.crabitty.core.AttachOptions
import io.zerkersec.crabitty.core.CoreException
import io.zerkersec.crabitty.core.DeviceRole
import io.zerkersec.crabitty.core.FingerprintCheck
import io.zerkersec.crabitty.core.HardwareLevel
import io.zerkersec.crabitty.core.HostSummary
import io.zerkersec.crabitty.core.KeyRowItem
import io.zerkersec.crabitty.core.LastView
import io.zerkersec.crabitty.core.MobileCoreInterface
import io.zerkersec.crabitty.core.NetworkKind
import io.zerkersec.crabitty.core.Osc52Policy
import io.zerkersec.crabitty.core.PushRegistration
import io.zerkersec.crabitty.core.PushState
import io.zerkersec.crabitty.core.RelayPushInfo
import io.zerkersec.crabitty.core.RenewReport
import io.zerkersec.crabitty.core.RoutePref
import io.zerkersec.crabitty.core.SessionSummary
import io.zerkersec.crabitty.core.Settings
import io.zerkersec.crabitty.core.SyncInfo
import io.zerkersec.crabitty.core.TerminalEvents
import io.zerkersec.crabitty.core.TerminalSession
import io.zerkersec.crabitty.core.ThemeInfo
import io.zerkersec.crabitty.core.ThemeSource
import io.zerkersec.crabitty.core.WebPushKeys
import io.zerkersec.crabitty.push.NotificationContent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job

/**
 * An in-memory [MobileCoreInterface] for view-model tests (no native library). Every call is
 * recorded in [calls]; a call whose name is in [failing] throws the mapped exception.
 */
class FakeCore : MobileCoreInterface {
    val calls = mutableListOf<String>()
    val failing = mutableMapOf<String, Exception>()

    var hostList: MutableList<HostSummary> = mutableListOf()
    var sessionList: List<SessionSummary> = emptyList()
    var settingsValue: Settings = Companion.settings()
    var themeList: List<ThemeInfo> = listOf(ThemeInfo("Default", ThemeSource.BUNDLED))
    var syncValue = SyncInfo(joined = false, lastRoundMs = null, themes = 0u, error = null)
    var relayUrl: String? = null

    private fun <T> call(name: String, block: () -> T): T {
        calls += name
        failing[name]?.let { throw it }
        return block()
    }

    override suspend fun agents(host: String, events: AgentsEvents): AgentsChannel =
        call("agents") { throw CoreException.NotImplemented() }

    override suspend fun attach(host: String, options: AttachOptions, events: TerminalEvents): TerminalSession =
        call("attach") { throw CoreException.NotImplemented() }

    override fun deviceFingerprint(): String = call("deviceFingerprint") { "SHA256:abcdefghijklmnopqrstuv" }

    override fun deviceHardware(): HardwareLevel = call("deviceHardware") { HardwareLevel.TEE }

    override fun diagnostics(): String = call("diagnostics") { "hosts 1\n" }

    override suspend fun forgetEverything() = call("forgetEverything") { hostList.clear() }

    override suspend fun forgetHost(id: String, tellHost: Boolean) = call("forgetHost:$id:$tellHost") {
        hostList.removeAll { it.id == id }
        Unit
    }

    override fun host(id: String): HostSummary? = call("host") { hostList.firstOrNull { it.id == id } }

    override fun hosts(): List<HostSummary> = call("hosts") { hostList.toList() }

    override fun lastView(): LastView? = call("lastView") { null }

    override suspend fun missedAlerts(): List<NotificationContent> = call("missedAlerts") { emptyList() }

    override fun onBackground() = call("onBackground") {}

    override fun onForeground() = call("onForeground") {}

    override fun onMemoryWarning() = call("onMemoryWarning") {}

    override fun onNetworkChanged(kind: NetworkKind) = call("onNetworkChanged") {}

    override suspend fun pair(uri: String): HostSummary = call("pair") { throw CoreException.NotImplemented() }

    override suspend fun pairCheck(endpoint: String, shortCode: String): FingerprintCheck =
        call("pairCheck") { throw CoreException.NotImplemented() }

    override suspend fun pairConfirmed(endpoint: String, shortCode: String, keyId: String): HostSummary =
        call("pairConfirmed") { throw CoreException.NotImplemented() }

    override suspend fun pushRegister(registration: PushRegistration) = call("pushRegister") {}

    override suspend fun pushUnregister() = call("pushUnregister") {}

    override fun pushVapidKey(host: String): String? = call("pushVapidKey") { null }

    override suspend fun relayPushInfo(): RelayPushInfo =
        call("relayPushInfo") { RelayPushInfo(providers = null, vapidKey = null) }

    override suspend fun renewTickets(): RenewReport = call("renewTickets") { RenewReport(0u, 0u, 0u) }

    override suspend fun sessions(host: String): List<SessionSummary> = call("sessions") { sessionList }

    override fun setHostLabel(id: String, label: String?) = call("setHostLabel:$id:$label") {
        replaceHost(id) { it.copy(label = label) }
    }

    override fun setHostPush(host: String, on: Boolean) = call("setHostPush:$host:$on") {
        replaceHost(host) { it.copy(push = if (on) PushState.Pending else PushState.Off) }
    }

    override suspend fun setRelayUrl(url: String?) = call("setRelayUrl:$url") {
        relayUrl = url
        settingsValue = settingsValue.copy(relayUrlRedacted = url?.let { "https://••••@relay" })
    }

    override fun setRoutePref(id: String, pref: RoutePref) = call("setRoutePref:$id:$pref") {
        replaceHost(id) { it.copy(routePref = pref) }
    }

    override suspend fun setSyncUrl(url: String?) = call("setSyncUrl:$url") {}

    override fun settings(): Settings = call("settings") { settingsValue }

    override fun shutdown() = call("shutdown") {}

    override fun syncInfo(): SyncInfo = call("syncInfo") { syncValue }

    override suspend fun syncJoin(uri: String): SyncInfo = call("syncJoin:$uri") {
        syncValue = SyncInfo(joined = true, lastRoundMs = null, themes = 2u, error = null)
        syncValue
    }

    override fun syncLeave() = call("syncLeave") {
        syncValue = SyncInfo(joined = false, lastRoundMs = null, themes = 0u, error = null)
    }

    override suspend fun syncNow(): SyncInfo = call("syncNow") { syncValue }

    override fun themes(): List<ThemeInfo> = call("themes") { themeList }

    override fun updateSettings(settings: Settings) = call("updateSettings") { settingsValue = settings }

    override fun webpushKeys(): WebPushKeys = call("webpushKeys") { throw CoreException.NotImplemented() }

    private fun replaceHost(id: String, change: (HostSummary) -> HostSummary) {
        val i = hostList.indexOfFirst { it.id == id }
        if (i >= 0) hostList[i] = change(hostList[i])
    }

    companion object {
        const val HOST_A = "0123456789abcdef0123456789abcdef"
        const val HOST_B = "fedcba9876543210fedcba9876543210"

        fun host(
            id: String = HOST_A,
            name: String = "workstation",
            label: String? = null,
            role: DeviceRole = DeviceRole.READ_WRITE,
            endpoints: List<String> = listOf("10.0.0.2:7443"),
            hosted: Boolean = false,
            ticketExpiresMs: ULong? = null,
            keyChanged: Boolean = false,
            push: PushState = PushState.Off,
            routePref: RoutePref = RoutePref.AUTO,
            revoked: Boolean = false,
        ) = HostSummary(
            id = id,
            name = name,
            label = label,
            fingerprint = "SHA256:abcdefghijklmnopqrstuv",
            role = role,
            endpoints = endpoints,
            hosted = hosted,
            routePref = routePref,
            ticketExpiresMs = ticketExpiresMs,
            keyChanged = keyChanged,
            rotating = false,
            push = push,
            lastConnectedMs = null,
            revoked = revoked,
        )

        fun session(
            id: String = "ab12",
            name: String = "main",
            tabs: UInt = 1u,
            panes: UInt = 2u,
            clients: UInt = 0u,
            createdMs: ULong = 1_000u,
            lastAttachedMs: ULong? = null,
            dormant: Boolean = false,
            tmux: Boolean = false,
        ) = SessionSummary(
            id = id,
            name = name,
            tabs = tabs,
            panes = panes,
            cols = 120u,
            rows = 40u,
            clients = clients,
            createdMs = createdMs,
            lastAttachedMs = lastAttachedMs,
            dormant = dormant,
            tmux = tmux,
        )

        fun settings() = Settings(
            relayUrlRedacted = null,
            syncUrlRedacted = null,
            theme = "Default",
            fontSize = 14f,
            cursorBlock = true,
            keyRow = listOf(KeyRowItem.Esc, KeyRowItem.Tab),
            secureScreen = true,
            appLock = false,
            appLockAfterS = 60u,
            lockscreenDetails = false,
            clipboardClear = true,
            osc52 = Osc52Policy.ASK,
            pushEnabled = false,
            deviceName = "Pixel",
            readNewOutput = false,
        )

        /** A scope and dispatcher that run every launch inline (no Android main thread here). */
        fun inlineScope(): CoroutineScope = CoroutineScope(Dispatchers.Unconfined + Job())
    }
}
