package io.zerkersec.hermitty.ui.app

import io.zerkersec.hermitty.core.CoreException
import org.junit.Assert.assertEquals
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
    fun otherFailuresAreGeneric() {
        assertEquals("Something went wrong.", userMessage(IllegalStateException("secret detail")))
        assertEquals("The core is missing.", userMessage(CoreUnavailableException("The core is missing.")))
    }
}
