package io.zerkersec.hermitty.ui.settings

import io.zerkersec.hermitty.core.HardwareLevel
import io.zerkersec.hermitty.core.Osc52Policy
import io.zerkersec.hermitty.core.SyncInfo
import io.zerkersec.hermitty.core.ThemeInfo
import io.zerkersec.hermitty.core.ThemeSource
import io.zerkersec.hermitty.ui.sessions.SessionsViewModel

/** Plain texts of the settings screen that depend on values. Pure, for tests. */
object SettingsTexts {
    const val NO_KEY = "No key yet"

    /**
     * Where the device key is (5.8 "This device"). [exists] false: the key is made at the first
     * pairing (or by "Show fingerprint"), and before that the platform can only guess where a
     * new key would go, so nothing is claimed. Null: neither is known, nothing is shown.
     */
    fun hardware(level: HardwareLevel?, exists: Boolean?): String? = when {
        exists == false -> NO_KEY
        exists == null || level == null -> null
        else -> when (level) {
            HardwareLevel.STRONG_BOX -> "Stored in StrongBox"
            HardwareLevel.TEE -> "Stored in the phone's secure hardware"
            HardwareLevel.SECURE_ENCLAVE -> "Stored in the Secure Enclave"
            HardwareLevel.SOFTWARE -> "Stored in software, not in secure hardware"
        }
    }

    fun osc52(policy: Osc52Policy): String = when (policy) {
        Osc52Policy.ASK -> "Ask each time"
        Osc52Policy.ALLOW -> "Allow"
        Osc52Policy.NEVER -> "Block"
    }

    fun lockAfter(seconds: Int): String = when (seconds) {
        0 -> "Immediately"
        60 -> "1 minute"
        else -> "${seconds / 60} minutes"
    }

    fun theme(info: ThemeInfo): String = when (info.source) {
        ThemeSource.BUNDLED -> info.name
        ThemeSource.SYNCED -> "${info.name} (synced)"
    }

    fun fontSize(points: Float): String = "${points.toInt()} pt"

    /** The theme sync status line (10). */
    fun sync(info: SyncInfo?, nowMs: Long): String {
        if (info == null || !info.joined) return "Not joined"
        info.error?.let { return "Joined. Last round failed: $it" }
        val themes = if (info.themes.toInt() == 1) "1 theme" else "${info.themes} themes"
        val last = info.lastRoundMs?.let { " Last synced " + SessionsViewModel.ago(nowMs - it.toLong()) + "." } ?: ""
        return "Joined, $themes.$last"
    }
}
