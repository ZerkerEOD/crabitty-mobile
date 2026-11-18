package io.zerkersec.hermitty.ui.terminal

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle

/**
 * The system clipboard for terminal content (mobile.md 5.5, 5.8, 15.2 P4): copies only on an
 * explicit action, marks the clip sensitive on Android 13 and later
 * (`ClipDescription.EXTRA_IS_SENSITIVE`), and clears it after two minutes when the setting
 * asks and the clip is still ours. Main thread only.
 *
 * "Still ours" is the clip's label and timestamp as read right after copying. Android 10 and
 * later hide the clipboard from apps without focus; a clear that falls due in the background
 * is done at the next [onForeground] (a process killed in between does not clear: noted).
 */
object TerminalClipboard {
    const val CLEAR_AFTER_MS = 2 * 60 * 1000L
    private const val LABEL = "terminal"

    private val handler = Handler(Looper.getMainLooper())
    private var ourStamp: Long? = null
    private var clearDue = false
    private var pending: Runnable? = null

    fun copy(context: Context, text: String, clearLater: Boolean) {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText(LABEL, text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        cm.setPrimaryClip(clip)
        pending?.let { handler.removeCallbacks(it) }
        pending = null
        clearDue = false
        ourStamp = null
        if (!clearLater) return
        ourStamp = cm.primaryClipDescription?.takeIf { it.label == LABEL }?.timestamp
        val app = context.applicationContext
        val r = Runnable {
            pending = null
            clearDue = true
            clearIfOurs(app)
        }
        pending = r
        handler.postDelayed(r, CLEAR_AFTER_MS)
    }

    /** The app came to the foreground: a clear that fell due in the background happens now. */
    fun onForeground(context: Context) {
        if (clearDue) clearIfOurs(context.applicationContext)
    }

    /** The clipboard's text for a paste, or null. */
    fun readText(context: Context): String? {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return null
        val clip = cm.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).coerceToText(context)?.toString()
    }

    private fun clearIfOurs(context: Context) {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        val stamp = ourStamp ?: run {
            clearDue = false
            return
        }
        // Null while the app has no focus (Android 10+): try again at the next foreground.
        val desc = cm.primaryClipDescription ?: return
        clearDue = false
        ourStamp = null
        if (desc.label != LABEL || desc.timestamp != stamp) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            cm.clearPrimaryClip()
        } else {
            cm.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }
}
