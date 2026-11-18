package io.zerkersec.hermitty.ui.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import java.util.WeakHashMap

/**
 * The one owner of `FLAG_SECURE` (mobile.md 15.2 P3): the terminal and agents screens hold it
 * while the "hide content in the app switcher and screenshots" setting is on (default on), the
 * pairing screens always (the QR, the pasted invitation and the short code are secrets).
 *
 * Reference-counted per window: two holders overlapping during a navigation do not clear the
 * flag under each other, and the flag is cleared when the last holder lets go. A flag someone
 * else set before the first hold is left set. Main thread only (Compose effects).
 */
object SecureWindow {
    private class Hold(var count: Int, val presetByOthers: Boolean)

    private val holds = WeakHashMap<Window, Hold>()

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

    fun release(window: Window) {
        val hold = holds[window] ?: return
        hold.count--
        if (hold.count > 0) return
        holds.remove(window)
        if (!hold.presetByOthers) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
}

/** Holds [SecureWindow] on the hosting activity's window while shown and [enabled]. */
@Composable
fun SecureWhileShown(enabled: Boolean) {
    val context = LocalContext.current
    DisposableEffect(enabled, context) {
        val window = if (enabled) context.findActivity()?.window else null
        window?.let(SecureWindow::acquire)
        onDispose { window?.let(SecureWindow::release) }
    }
}

/** The activity behind a (possibly wrapped) context. */
fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
