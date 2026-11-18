package io.zerkersec.hermitty.ui.settings

import io.zerkersec.hermitty.core.HardwareLevel
import io.zerkersec.hermitty.core.KeyRowItem
import io.zerkersec.hermitty.core.MobileCoreInterface
import io.zerkersec.hermitty.core.Osc52Policy
import io.zerkersec.hermitty.core.Settings
import io.zerkersec.hermitty.core.SyncInfo
import io.zerkersec.hermitty.core.ThemeInfo
import io.zerkersec.hermitty.ui.app.AppCore
import io.zerkersec.hermitty.ui.app.CoreSource
import io.zerkersec.hermitty.ui.app.CoreViewModel
import io.zerkersec.hermitty.ui.app.Outcome
import io.zerkersec.hermitty.ui.app.defaultWork
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val loading: Boolean = true,
    /** The core's settings; null when they could not be read ([problem] says why). */
    val settings: Settings? = null,
    val themes: List<ThemeInfo> = emptyList(),
    val sync: SyncInfo? = null,
    val hardware: HardwareLevel? = null,
    /** Whether the device key exists yet; null when that could not be read. */
    val keyExists: Boolean? = null,
    /** The device key fingerprint, read only on request ("Show"), since reading creates the key. */
    val fingerprint: String? = null,
    /** A call in progress (relay URL, sync, forget): its controls are disabled. */
    val busy: Boolean = false,
    val problem: String? = null,
    val message: String? = null,
    /** "Forget all hosts and keys" finished: the app returns to the host list. */
    val forgotten: Boolean = false,
)

/**
 * Settings (5.8) over `MobileCore::settings` / `update_settings` and the relay URL, sync and
 * device calls. Every change is applied at once and reverted when the core refuses it.
 */
class SettingsViewModel(
    core: CoreSource = AppCore,
    syncEvents: Flow<SyncInfo?> = AppCore.sync,
    private val onApplied: (Settings) -> Unit = AppCore::noteSettings,
    private val onHostsEdited: () -> Unit = AppCore::hostsEdited,
    private val onPushOff: () -> Unit = AppCore::pushTurnedOff,
    private val deviceKeyExists: () -> Boolean? = AppCore::deviceKeyExists,
    scope: CoroutineScope? = null,
    private val work: CoroutineDispatcher = defaultWork,
) : CoreViewModel(core, scope, work) {
    private val mutable = MutableStateFlow(SettingsUiState())
    val state: StateFlow<SettingsUiState> = mutable

    init {
        this.scope.launch { syncEvents.filterNotNull().collect { info -> mutable.update { it.copy(sync = info) } } }
        reload()
    }

    fun reload() {
        scope.launch {
            val settings = attempt { it.settings() }
            val themes = attempt { it.themes() }
            val sync = attempt { it.syncInfo() }
            val exists = keyExists()
            // Before the key exists the platform can only predict where it would go: not shown.
            val hardware = if (exists == true) attempt { it.deviceHardware() } else null
            mutable.update {
                it.copy(
                    loading = false,
                    settings = (settings as? Outcome.Ok)?.value,
                    themes = (themes as? Outcome.Ok)?.value ?: emptyList(),
                    sync = (sync as? Outcome.Ok)?.value ?: it.sync,
                    hardware = (hardware as? Outcome.Ok)?.value,
                    keyExists = exists,
                    problem = (settings as? Outcome.Failed)?.message,
                )
            }
        }
    }

    /** Re-reads when the screen comes back into view (not on its first showing). */
    fun refreshOnReturn() {
        if (!mutable.value.loading) reload()
    }

    // ------------------------------------------------------------------ plain settings

    /** Applies [change] to the settings record and saves it; reverts on failure. */
    fun update(change: (Settings) -> Settings) = update(change, saved = {})

    /** As [update]; [saved] runs once the core has stored the change. */
    private fun update(change: (Settings) -> Settings, saved: () -> Unit) {
        val old = mutable.value.settings ?: return
        val new = change(old)
        if (new == old) return
        mutable.update { it.copy(settings = new) }
        scope.launch {
            when (val r = attempt { it.updateSettings(new) }) {
                is Outcome.Ok -> {
                    onApplied(new)
                    saved()
                }
                is Outcome.Failed -> mutable.update {
                    // Revert only if nothing newer replaced it meanwhile.
                    if (it.settings == new) it.copy(settings = old, message = r.message) else it.copy(message = r.message)
                }
            }
        }
    }

    fun setTheme(name: String) = update { it.copy(theme = name) }

    fun setFontSize(points: Float) = update { it.copy(fontSize = points.coerceIn(FONT_MIN, FONT_MAX)) }

    fun setCursorBlock(block: Boolean) = update { it.copy(cursorBlock = block) }

    fun setSecureScreen(on: Boolean) = update { it.copy(secureScreen = on) }

    fun setAppLock(on: Boolean) = update { it.copy(appLock = on) }

    fun setAppLockAfter(seconds: Int) = update { it.copy(appLockAfterS = seconds.toUInt()) }

    fun setLockscreenDetails(on: Boolean) = update { it.copy(lockscreenDetails = on) }

    fun setClipboardClear(on: Boolean) = update { it.copy(clipboardClear = on) }

    fun setOsc52(policy: Osc52Policy) = update { it.copy(osc52 = policy) }

    /**
     * Notifications on or off (5.8). Off also clears the delivery choice and unregisters push
     * ([onPushOff]: `pushUnregister`), once the core has saved the switch.
     */
    fun setPushEnabled(on: Boolean) = update({ it.copy(pushEnabled = on) }, saved = { if (!on) onPushOff() })

    /** "Read new output" (14.4): the terminal screen announces new output to TalkBack. */
    fun setReadNewOutput(on: Boolean) = update { it.copy(readNewOutput = on) }

    /** The device name sent when pairing (5.3 item 5: at most 64 bytes; the core sanitises). */
    fun setDeviceName(name: String) {
        val clean = trimToBytes(name.trim(), 64)
        update { it.copy(deviceName = clean) }
    }

    // ------------------------------------------------------------------ key row

    fun keyRowAdd(item: KeyRowItem) = update { it.copy(keyRow = KeyRows.add(it.keyRow, item)) }

    fun keyRowRemove(index: Int) = update { it.copy(keyRow = KeyRows.remove(it.keyRow, index)) }

    fun keyRowMove(index: Int, delta: Int) = update { it.copy(keyRow = KeyRows.move(it.keyRow, index, delta)) }

    fun keyRowReset() = update { it.copy(keyRow = KeyRows.default) }

    // ------------------------------------------------------------------ relay URL

    /** Saves the relay URL (it may carry the access part, 5.8); the core validates it. */
    fun saveRelayUrl(url: String) {
        val clean = url.trim()
        if (clean.isEmpty()) {
            mutable.update { it.copy(message = "Type the relay URL first.") }
            return
        }
        busyCall(success = "Relay URL saved.") { it.setRelayUrl(clean) }
    }

    fun removeRelayUrl() = busyCall(success = "Relay URL removed.") { it.setRelayUrl(null) }

    // ------------------------------------------------------------------ theme sync (10)

    fun saveSyncUrl(url: String) {
        val clean = url.trim().takeIf { it.isNotEmpty() }
        busyCall(success = if (clean == null) "Sync URL removed." else "Sync URL saved.") { it.setSyncUrl(clean) }
    }

    fun joinSync(code: String) {
        val clean = code.trim()
        if (clean.isEmpty()) {
            mutable.update { it.copy(message = "Paste the join link first.") }
            return
        }
        busySync(success = "Joined theme sync.") { it.syncJoin(clean) }
    }

    fun syncNow() = busySync(success = null) { it.syncNow() }

    fun leaveSync() = busyCall(success = "Left theme sync.") { it.syncLeave() }

    // ------------------------------------------------------------------ this device

    fun showFingerprint() {
        scope.launch {
            when (val r = attempt { it.deviceFingerprint() }) {
                is Outcome.Ok -> {
                    // Reading the fingerprint creates the key: say where it went.
                    val exists = keyExists()
                    val hardware = if (exists == true) attempt { it.deviceHardware() } else null
                    mutable.update {
                        it.copy(fingerprint = r.value, keyExists = exists, hardware = (hardware as? Outcome.Ok)?.value)
                    }
                }
                is Outcome.Failed -> mutable.update { it.copy(message = r.message) }
            }
        }
    }

    private suspend fun keyExists(): Boolean? = withContext(work) {
        try {
            deviceKeyExists()
        } catch (e: Exception) {
            null
        }
    }

    /** "Forget all hosts and keys" (6.4). */
    fun forgetEverything() {
        mutable.update { it.copy(busy = true) }
        scope.launch {
            when (val r = attempt { it.forgetEverything() }) {
                is Outcome.Ok -> {
                    onHostsEdited()
                    mutable.update { it.copy(busy = false, forgotten = true, fingerprint = null) }
                    reload()
                }
                is Outcome.Failed -> mutable.update { it.copy(busy = false, message = r.message) }
            }
        }
    }

    fun messageShown() {
        mutable.update { it.copy(message = null) }
    }

    fun forgottenHandled() {
        mutable.update { it.copy(forgotten = false) }
    }

    private fun busyCall(success: String?, call: suspend (MobileCoreInterface) -> Unit) {
        mutable.update { it.copy(busy = true) }
        scope.launch {
            val r = attempt(call)
            mutable.update { it.copy(busy = false, message = if (r is Outcome.Failed) r.message else success) }
            if (r is Outcome.Ok) reload()
        }
    }

    private fun busySync(success: String?, call: suspend (MobileCoreInterface) -> SyncInfo) {
        mutable.update { it.copy(busy = true) }
        scope.launch {
            when (val r = attempt(call)) {
                is Outcome.Ok -> {
                    mutable.update { it.copy(busy = false, sync = r.value, message = success ?: r.value.error) }
                    reload()
                }
                is Outcome.Failed -> mutable.update { it.copy(busy = false, message = r.message) }
            }
        }
    }

    companion object {
        /** Font size range (5.5: 6 to 32 pt). */
        const val FONT_MIN = 6f
        const val FONT_MAX = 32f

        /** App lock timeouts (5.8): immediately, 1, 5 or 15 minutes. */
        val LOCK_AFTER_SECONDS = listOf(0, 60, 300, 900)

        /** Cuts [s] to at most [max] UTF-8 bytes without splitting a character. */
        fun trimToBytes(s: String, max: Int): String {
            var bytes = 0
            val out = StringBuilder()
            var i = 0
            while (i < s.length) {
                val cp = s.codePointAt(i)
                val n = when {
                    cp < 0x80 -> 1
                    cp < 0x800 -> 2
                    cp < 0x10000 -> 3
                    else -> 4
                }
                if (bytes + n > max) break
                bytes += n
                out.appendCodePoint(cp)
                i += Character.charCount(cp)
            }
            return out.toString()
        }
    }
}
