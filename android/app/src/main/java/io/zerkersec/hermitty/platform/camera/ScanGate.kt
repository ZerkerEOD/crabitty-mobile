package io.zerkersec.hermitty.platform.camera

/**
 * Turns the stream of decoded QR texts (several per second while a code is in view) into
 * single events: the first text passes and the gate closes until [resume]; after a resume the
 * same text passes again only once it has been out of view for [repeatAfterMs] (so dismissing
 * "This is not a pairing code" does not reopen it at once while the code is still in view).
 * Thread-safe; pure JVM code.
 */
class ScanGate(private val repeatAfterMs: Long = 2_500) {
    private var paused = false
    private var last: String? = null
    private var lastSeenAt = 0L

    /** Whether [text], decoded at [nowMs], is a new scan to act on. */
    @Synchronized
    fun offer(text: String, nowMs: Long): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.length > MAX_TEXT) return false
        if (paused) return false
        if (t == last && nowMs - lastSeenAt < repeatAfterMs && nowMs >= lastSeenAt) {
            lastSeenAt = nowMs
            return false
        }
        last = t
        lastSeenAt = nowMs
        paused = true
        return true
    }

    /** Lets the next scan through (the sheet for the last one was dismissed). */
    @Synchronized
    fun resume(nowMs: Long) {
        paused = false
        lastSeenAt = nowMs
    }

    /** Forgets the last text (it is a secret: an invitation URI). */
    @Synchronized
    fun clear() {
        last = null
        paused = false
    }

    companion object {
        /** Longest text accepted (a QR code holds at most 2,953 bytes in byte mode). */
        const val MAX_TEXT = 4096
    }
}
