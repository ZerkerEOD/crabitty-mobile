package io.zerkersec.hermitty.ui.terminal

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Window
import android.view.WindowManager
import java.util.WeakHashMap

/**
 * `FLAG_SECURE` for screens that show terminal content (mobile.md 15.2 P3; the terminal and
 * agents screens, setting "hide content in the app switcher and screenshots", default on).
 * Reference-counted per window so two such screens overlapping during a navigation do not
 * clear each other's flag. Main thread only. The agents screen may use it too.
 */
object SecureWindow {
    private val holders = WeakHashMap<Window, Int>()

    fun acquire(window: Window) {
        val n = (holders[window] ?: 0) + 1
        holders[window] = n
        if (n == 1) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun release(window: Window) {
        val n = (holders[window] ?: return) - 1
        if (n <= 0) {
            holders.remove(window)
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            holders[window] = n
        }
    }

    fun activityOf(context: Context): Activity? {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }
}
