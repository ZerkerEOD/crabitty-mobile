package io.zerkersec.hermitty.platform.lock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM test of when the app lock covers the screens (mobile.md 5.8). */
class LockPolicyTest {
    private var settings = LockSettings(enabled = true, afterSeconds = 60)
    private val policy = LockPolicy { settings }

    @Test
    fun offNeverLocks() {
        settings = LockSettings.OFF
        assertFalse(policy.onForeground(0))
        policy.onBackground(1_000)
        assertFalse(policy.onForeground(10_000_000))
        policy.lockNow()
        assertFalse(policy.locked)
    }

    @Test
    fun locksOnOpen() {
        assertTrue(policy.onForeground(5))
        assertTrue(policy.beginAuth())
        policy.endAuth(success = true)
        assertFalse(policy.locked)
    }

    @Test
    fun locksAfterTheTimeoutOnly() {
        unlockedAt(0)
        policy.onBackground(1_000)
        assertFalse(policy.onForeground(1_000 + 59_999))
        policy.onBackground(100_000)
        assertTrue(policy.onForeground(100_000 + 60_000))
    }

    @Test
    fun immediatelyMeansAnyBackground() {
        settings = LockSettings(enabled = true, afterSeconds = 0)
        unlockedAt(0)
        policy.onBackground(10)
        assertTrue(policy.onForeground(10))
    }

    @Test
    fun aClockGoingBackwardsLocks() {
        unlockedAt(0)
        policy.onBackground(50_000)
        assertTrue(policy.onForeground(40_000))
    }

    @Test
    fun failedOrCancelledAuthenticationStaysLocked() {
        assertTrue(policy.onForeground(0))
        assertTrue(policy.beginAuth())
        assertFalse(policy.beginAuth()) // one prompt at a time
        policy.endAuth(success = false)
        assertTrue(policy.locked)
        assertTrue(policy.beginAuth())
    }

    @Test
    fun theCredentialScreenDoesNotRelock() {
        settings = LockSettings(enabled = true, afterSeconds = 0)
        assertTrue(policy.onForeground(0))
        assertTrue(policy.beginAuth())
        // Android 8 to 10: the device-credential activity stops ours and brings it back.
        policy.onBackground(100)
        policy.onForeground(5_000)
        policy.endAuth(success = true)
        assertFalse(policy.locked)
        assertFalse(policy.onForeground(6_000))
    }

    @Test
    fun turningTheLockOffUnlocksAndOnDoesNotLockAtOnce() {
        assertTrue(policy.onForeground(0))
        settings = LockSettings.OFF
        policy.settingsChanged()
        assertFalse(policy.locked)
        settings = LockSettings(enabled = true, afterSeconds = 300)
        policy.settingsChanged()
        assertFalse(policy.locked)
        policy.onBackground(1_000)
        assertTrue(policy.onForeground(1_000 + 300_000))
    }

    @Test
    fun noAuthenticationWhenUnlocked() {
        unlockedAt(0)
        assertFalse(policy.beginAuth())
    }

    private fun unlockedAt(now: Long) {
        policy.onForeground(now)
        if (policy.beginAuth()) policy.endAuth(success = true)
        assertFalse(policy.locked)
    }
}
