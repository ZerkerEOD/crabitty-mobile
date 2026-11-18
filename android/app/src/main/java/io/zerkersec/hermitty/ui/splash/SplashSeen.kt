package io.zerkersec.hermitty.ui.splash

import android.content.Context

/** The seen-once flag of the first-open splash (5.1). */
interface SplashSeen {
    fun isSeen(): Boolean
    fun markSeen()
}

/**
 * The flag as a platform preference (`SharedPreferences`, key `splash.seen.v1`, value true),
 * written when the splash ends. Not a secret and not in the core's state directory, so the
 * splash shows before the core starts; a reinstall shows it again (backups are off, 6.3).
 */
class SplashSeenPrefs(context: Context) : SplashSeen {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun isSeen(): Boolean = prefs.getBoolean(KEY, false)

    override fun markSeen() {
        prefs.edit().putBoolean(KEY, true).apply()
    }

    companion object {
        const val FILE = "app"
        const val KEY = "splash.seen.v1"
    }
}
