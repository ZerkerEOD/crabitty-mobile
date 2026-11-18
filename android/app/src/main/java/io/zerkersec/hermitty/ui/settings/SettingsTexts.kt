package io.zerkersec.hermitty.ui.settings

import io.zerkersec.hermitty.core.HardwareLevel
import io.zerkersec.hermitty.core.Osc52Policy
import io.zerkersec.hermitty.core.SyncInfo
import io.zerkersec.hermitty.core.ThemeInfo
import io.zerkersec.hermitty.core.ThemeSource
import io.zerkersec.hermitty.ui.sessions.SessionsViewModel

/** Plain texts of the settings screen that depend on values. Pure, for tests. */
object SettingsTexts {
    fun hardware(level: HardwareLevel?): String = when (level) {
        HardwareLevel.STRONG_BOX -> "Hardware-backed (StrongBox)"
        HardwareLevel.TEE -> "Hardware-backed (secure environment)"
        HardwareLevel.SECURE_ENCLAVE -> "Hardware-backed (Secure Enclave)"
        HardwareLevel.SOFTWARE -> "Stored in software"
        null -> "Unknown"
    }

    fun osc52(policy: Osc52Policy): String = when (policy) {
        Osc52Policy.ASK -> "Ask each time"
        Osc52Policy.ALLOW -> "Allow"
        Osc52Policy.NEVER -> "Never"
    }

    fun lockAfter(seconds: Int): String = when (seconds) {
        0 -> "Immediately"
        60 -> "After 1 minute"
        else -> "After ${seconds / 60} minutes"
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
