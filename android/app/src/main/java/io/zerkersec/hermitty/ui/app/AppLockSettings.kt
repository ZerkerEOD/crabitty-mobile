package io.zerkersec.hermitty.ui.app

import android.content.Context
import io.zerkersec.hermitty.core.Settings
import io.zerkersec.hermitty.platform.lock.LockSettings

/**
 * The app lock's settings source (5.8). The lock decides on the main thread at the process's
 * ON_START, usually before anything has started the core (the splash shows first, 5.1), so it
 * keeps a copy of the core's two lock settings in app-private preferences, refreshed whenever
 * the core's settings are read or saved ([AppCore.noteSettings]). A running core is asked
 * directly. The copy holds no secret, only "lock on/off" and the timeout.
 */
class AppLockSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** For [io.zerkersec.hermitty.platform.lock.AppLock]'s constructor; main thread. */
    fun current(): LockSettings {
        val running = AppCore.startedOrNull()
        if (running != null) {
            val s = try {
                running.settings()
            } catch (e: Exception) {
                null
            }
            if (s != null) {
                remember(s)
                return of(s)
            }
        }
        return LockSettings(
            enabled = prefs.getBoolean(K_ENABLED, false),
            afterSeconds = prefs.getLong(K_AFTER, 0L),
        )
    }

    fun remember(settings: Settings) {
        val lock = of(settings)
        if (prefs.getBoolean(K_ENABLED, false) == lock.enabled && prefs.getLong(K_AFTER, -1L) == lock.afterSeconds) return
        prefs.edit().putBoolean(K_ENABLED, lock.enabled).putLong(K_AFTER, lock.afterSeconds).apply()
    }

    companion object {
        private const val PREFS = "app.lock"
        private const val K_ENABLED = "enabled"
        private const val K_AFTER = "after_s"

        fun of(settings: Settings) = LockSettings(settings.appLock, settings.appLockAfterS.toLong())
    }
}
