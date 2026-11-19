package io.zerkersec.hermitty.ui.splash

import io.zerkersec.hermitty.ui.app.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SplashTimingTest {
    /** An in-memory flag with the platform preference's contract. */
    private class MemorySeen : SplashSeen {
        var seen = false
        override fun isSeen() = seen
        override fun markSeen() {
            seen = true
        }
    }

    @Test
    fun timingFollowsTheSpec() {
        assertEquals(900, SplashTiming.TEXT_IN_MS)
        assertEquals(2_800, SplashTiming.PROGRESS_MS)
        assertEquals(3_000L, SplashTiming.TOTAL_MS)
        assertEquals(450, SplashTiming.FADE_OUT_MS)
        assertTrue(SplashTiming.PROGRESS_MS < SplashTiming.TOTAL_MS)
    }

    @Test
    fun shownOnceThenTheHostList() {
        val flag = MemorySeen()
        assertEquals(Route.Splash, Route.start(flag.isSeen()))
        flag.markSeen()
        assertEquals(Route.Hosts, Route.start(flag.isSeen()))
    }

    @Test
    fun thePictureIsBundled() {
        // O9: the owner's animation ships as a raw resource (5.1).
        assertNotNull(SplashArt.avatar)
        assertEquals("splash.seen.v1", SplashSeenPrefs.KEY)
    }
}
