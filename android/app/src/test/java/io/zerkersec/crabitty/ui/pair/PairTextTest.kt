package io.zerkersec.crabitty.ui.pair

import io.zerkersec.crabitty.core.CoreException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** JVM test of the pairing wording helpers (mobile.md 5.3) and error sentences. */
class PairTextTest {
    @Test
    fun countdown() {
        assertNull(PairText.countdown(null, 0))
        assertNull(PairText.countdown(1_000, 1_000))
        assertEquals("0:01", PairText.countdown(1_000, 1))
        assertEquals("10:00", PairText.countdown(600_000, 0))
        assertEquals("1:05", PairText.countdown(65_000, 0))
    }

    @Test
    fun fingerprintGroups() {
        assertEquals("SHA256: abcd efgh ijkl mnop qrst uv", PairText.fingerprintGroups("SHA256:abcdefghijklmnopqrstuv"))
        assertEquals("other", PairText.fingerprintGroups("other"))
    }

    @Test
    fun comparisonShowsTheHostNameAboveTheAddress() {
        assertEquals(listOf("desk", "10.0.2.2:47343"), PairText.hostLines("desk", "10.0.2.2:47343"))
        assertEquals(listOf("10.0.2.2:47343"), PairText.hostLines(null, "10.0.2.2:47343"))
        assertEquals(listOf("10.0.2.2:47343"), PairText.hostLines("  ", "10.0.2.2:47343"))
        assertEquals(listOf("10.0.2.2:47343"), PairText.hostLines("10.0.2.2:47343", "10.0.2.2:47343"))
    }

    @Test
    fun routesAndRoles() {
        val inv = Invitation(null, null, null, null, listOf("192.0.2.1:7300"), hosted = true, joinsSync = false)
        assertEquals(listOf("Direct: 192.0.2.1:7300", PairText.HOSTED_ROUTE), PairText.routes(inv))
        assertEquals(listOf(PairText.NO_ROUTE), PairText.routes(inv.copy(direct = emptyList(), hosted = false)))
        assertEquals("View only", PairText.role(PairRole.VIEW_ONLY))
        assertEquals("Admin", PairText.role(PairRole.ADMIN))
    }

    @Test
    fun bindingMessagesLoseTheirFieldPrefix() {
        assertEquals("invitation expired", ErrorText.detailText(CoreException.Expired(" invitation expired "), "x"))
        assertEquals("x", ErrorText.detailText(CoreException.Expired(""), "x"))
        assertEquals("x", ErrorText.detailText(CoreException.NotImplemented(), "x"))
        assertEquals("x", ErrorText.detailText(RuntimeException("detail=secret"), "x"))
        assertEquals("Host unreachable.", ErrorText.sentence("host unreachable"))
        assertEquals("Done!", ErrorText.sentence("Done!"))
        assertEquals(ErrorText.UNEXPECTED, ErrorText.sentence("  "))
    }
}
