package io.zerkersec.hermitty.ui.agents

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import java.util.WeakHashMap

/**
 * Screenshot and app-switcher protection for the agents screens (mobile.md 15.2 P3:
 * `FLAG_SECURE` on the terminal and agents screens while the "hide content" setting is on,
 * default on). Counted per window, so two screens holding it at once (a navigation
 * transition) do not clear it under each other, and a flag set by someone else before the
 * first hold is left set.
 */
object SecureWindow {
    private class Hold(var count: Int, val presetByOthers: Boolean)

    private val holds = WeakHashMap<Window, Hold>()

    @Synchronized
    fun acquire(window: Window) {
        val hold = holds[window]
        if (hold != null) {
            hold.count++
            return
        }
        val preset = (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        holds[window] = Hold(1, preset)
        if (!preset) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    @Synchronized
    fun release(window: Window) {
        val hold = holds[window] ?: return
        hold.count--
        if (hold.count > 0) return
        holds.remove(window)
        if (!hold.presetByOthers) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

/** Holds [SecureWindow] while this composable is shown and [enabled] is true. */
@Composable
fun SecureWhileShown(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(enabled, view) {
        val window = if (enabled) view.context.findActivity()?.window else null
        if (window != null) SecureWindow.acquire(window)
        onDispose { if (window != null) SecureWindow.release(window) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
