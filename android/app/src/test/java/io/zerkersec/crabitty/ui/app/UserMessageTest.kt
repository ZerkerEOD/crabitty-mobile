package io.zerkersec.crabitty.ui.app

import io.zerkersec.crabitty.core.CoreException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserMessageTest {
    @Test
    fun coreSentencesAreShownWithoutTheFieldName() {
        val e = CoreException.Unreachable("The host could not be reached.")
        assertEquals("The host could not be reached.", userMessage(e))
    }

    @Test
    fun coreTextIsTheVariantsDetailOnly() {
        assertEquals("Port 7443 = closed", coreText(CoreException.Refused("Port 7443 = closed")))
        // Not a core variant with a sentence: nothing of Throwable.message leaks through.
        assertEquals("", coreText(RuntimeException("detail=secret")))
        assertEquals("", coreText(CoreException.KeyChanged("0123456789abcdef0123456789abcdef")))
    }

    @Test
    fun variantsWithoutTextGetFixedSentences() {
        assertEquals("This is not available yet.", userMessage(CoreException.NotImplemented()))
        assertEquals("This pairing is view only.", userMessage(CoreException.ReadOnly()))
        assertEquals(
            "This host's key changed. Forget the host and pair it again to connect.",
            userMessage(CoreException.KeyChanged("0123456789abcdef0123456789abcdef")),
        )
    }

    @Test
    fun emptyCoreTextFallsBack() {
        assertEquals("Something went wrong inside the app.", userMessage(CoreException.Internal("")))
    }

    @Test
    fun coreSentencesReadAsSentences() {
        assertEquals("The host could not be reached.", userMessage(CoreException.Unreachable("the host could not be reached")))
        assertEquals("Is it on?", asSentence("is it on?"))
    }

    @Test
    fun aRevokedDeviceGetsTheAppsSentence() {
        val revoked = CoreException.Refused(HostRevoked.CORE_SENTENCE)
        assertEquals(HostRevoked.SENTENCE, userMessage(revoked))
        assertEquals(HostRevoked.SENTENCE, userMessage(CoreException.NotPaired("0123456789abcdef0123456789abcdef")))
        assertTrue(HostRevoked.isRevokedError(revoked))
        assertTrue(HostRevoked.matches("This device is no longer paired with this host: pair again or remove it."))
        assertFalse(HostRevoked.isRevokedError(CoreException.Refused("the host is busy")))
        assertEquals("The host is busy.", userMessage(CoreException.Refused("the host is busy")))
    }

    @Test
    fun otherFailuresAreGeneric() {
        assertEquals("Something went wrong.", userMessage(IllegalStateException("secret detail")))
        assertEquals("The core is missing.", userMessage(CoreUnavailableException("The core is missing.")))
    }
}
