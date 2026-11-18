package io.zerkersec.hermitty.platform.lock

/**
 * The app-lock settings (mobile.md 5.8: app lock with biometrics or the device passcode,
 * default off; timeout immediately, 1, 5 or 15 minutes in the background). From the core's
 * `Settings.appLock` and `Settings.appLockAfterS`.
 */
data class LockSettings(val enabled: Boolean, val afterSeconds: Long) {
    companion object {
        val OFF = LockSettings(enabled = false, afterSeconds = 0)

        /** The timeouts settings offers, in seconds (5.8). */
        val TIMEOUTS_S: List<Long> = listOf(0, 60, 300, 900)
    }
}

/**
 * When the app is locked (mobile.md 5.8, 15.2 P1). Pure state machine, driven on the main
 * thread by [AppLock]; times are a monotonic clock in milliseconds.
 *
 * - On open (the first foreground of the process) the app is locked when the lock is on.
 * - Back in the foreground after at least the timeout in the background, it is locked; a
 *   clock that went backwards locks too.
 * - Once locked it stays locked until an authentication succeeds ([endAuth] with true).
 * - While an authentication runs, foreground and background changes are ignored: on Android 8
 *   to 10 the device-credential screen is another activity, and its coming and going must not
 *   lock the app again.
 * - Turning the lock off unlocks ([settingsChanged]).
 */
class LockPolicy(private val settings: () -> LockSettings) {
    /** Whether the app's screens are covered. */
    var locked: Boolean = false
        private set

    /** Whether an authentication prompt is up. */
    var authenticating: Boolean = false
        private set

    private var started = false
    private var backgroundAt: Long? = null

    /** The process (or the app) came to the foreground at [nowMs]; returns [locked]. */
    fun onForeground(nowMs: Long): Boolean {
        if (authenticating) return locked
        val s = settings()
        if (!s.enabled) {
            locked = false
        } else {
            val since = backgroundAt
            locked = when {
                !started -> true
                locked -> true
                since == null -> false
                nowMs < since -> true
                else -> nowMs - since >= s.afterSeconds * 1000
            }
        }
        started = true
        backgroundAt = null
        return locked
    }

    /** The app went to the background at [nowMs]. */
    fun onBackground(nowMs: Long) {
        if (authenticating) return
        if (backgroundAt == null) backgroundAt = nowMs
    }

    /** Starts an authentication; false when none is needed or one is already running. */
    fun beginAuth(): Boolean {
        if (!locked || authenticating) return false
        authenticating = true
        return true
    }

    /** The authentication ended; [success] unlocks. */
    fun endAuth(success: Boolean) {
        authenticating = false
        if (success) {
            locked = false
            backgroundAt = null
        }
    }

    /** The settings changed: turning the lock off unlocks; turning it on does not lock now. */
    fun settingsChanged() {
        if (!settings().enabled) {
            locked = false
            authenticating = false
        }
    }

    /** Locks at once (for a "lock now" action); nothing when the lock is off. */
    fun lockNow() {
        if (settings().enabled) locked = true
    }
}
