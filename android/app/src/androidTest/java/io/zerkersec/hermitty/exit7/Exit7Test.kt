package io.zerkersec.hermitty.exit7

import androidx.test.platform.app.InstrumentationRegistry
import io.zerkersec.hermitty.core.AttachOptions
import io.zerkersec.hermitty.core.AttachTarget
import io.zerkersec.hermitty.core.ClipboardRequest
import io.zerkersec.hermitty.core.ConnState
import io.zerkersec.hermitty.core.CoreConfig
import io.zerkersec.hermitty.core.CoreEvents
import io.zerkersec.hermitty.core.CoreLibrary
import io.zerkersec.hermitty.core.HostAlert
import io.zerkersec.hermitty.core.LayoutSummary
import io.zerkersec.hermitty.core.LogLevel
import io.zerkersec.hermitty.core.MobileCore
import io.zerkersec.hermitty.core.MobilePlatform
import io.zerkersec.hermitty.core.PromptInfo
import io.zerkersec.hermitty.core.Rect
import io.zerkersec.hermitty.core.SelectionInfo
import io.zerkersec.hermitty.core.SyncInfo
import io.zerkersec.hermitty.core.TerminalEvents
import io.zerkersec.hermitty.core.TerminalSession
import io.zerkersec.hermitty.platform.keys.KeystoreSigner
import io.zerkersec.hermitty.platform.keys.WrappedKeyStore
import io.zerkersec.hermitty.platform.trust.SystemTrust
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.Collections

/**
 * Exit test E10 (mobile.md 20.4, 20.3), on the x86_64 API 35 emulator against a daemon on the
 * host (reached at 10.0.2.2): the real phone library on Android with the app's own platform
 * objects (KeystoreSigner, WrappedKeyStore, SystemTrust), real TLS over the emulator's network.
 *
 * - pair by the pasted pairing URI (`exit7PairUri`; `scripts/phase7/android.sh` passes it),
 * - list the sessions, attach to `exit7Session` (a real shell on the host), type a command and
 *   see the shell's echo and the command's output in the pane's text,
 * - background: after the grace (30 s on Android, 12.2) the session is detached; foreground:
 *   the core re-attaches by itself (12.3) and the session is live again,
 * - forget everything at the end (no key left in the keystore for the next run).
 *
 * Not here (device checklist M-items): the splash shown once, the paste screen's UI, the echo
 * drawn on the SurfaceView (a pixel probe needs the terminal screen and a GPU surface).
 *
 * Instrumentation arguments: `exit7PairUri` (required), `exit7Session` (default `exit7`).
 */
class Exit7Test {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var dir: File
    private lateinit var core: MobileCore

    private class Events : CoreEvents {
        val log: MutableList<String> = Collections.synchronizedList(mutableListOf())
        override fun onHostsChanged() {}
        override fun onHostAlert(host: String, alert: HostAlert) {
            log.add("alert $alert")
        }
        override fun onSync(info: SyncInfo) {}
        override fun onLog(level: LogLevel, message: String) {
            log.add("$level $message")
        }
    }

    private class Terminal : TerminalEvents {
        val states: MutableList<ConnState> = Collections.synchronizedList(mutableListOf())
        override fun onState(state: ConnState) {
            states.add(state)
        }
        override fun onLayout(layout: LayoutSummary) {}
        override fun onTitle(title: String) {}
        override fun onBell() {}
        override fun onCursor(rect: Rect) {}
        override fun onSelection(selection: SelectionInfo?) {}
        override fun onClipboard(request: ClipboardRequest) {}
        override fun onPrompt(prompt: PromptInfo) {}
        override fun onEnded(reason: String) {
            states.add(ConnState.Ended(reason))
        }
    }

    private val events = Events()

    @Before
    fun setUp() {
        CoreLibrary.ensureLoaded()
        dir = File(context.cacheDir, "exit7-${System.nanoTime()}")
        assertTrue(File(dir, "state").mkdirs())
        File(dir, "cache").mkdirs()
        File(dir, "fonts").mkdirs()
        core = MobileCore(
            CoreConfig(
                stateDir = File(dir, "state").absolutePath,
                cacheDir = File(dir, "cache").absolutePath,
                fontsDir = File(dir, "fonts").absolutePath,
                platform = MobilePlatform.ANDROID,
                deviceName = "exit7 emulator",
                appVersion = "exit7",
            ),
            KeystoreSigner(context),
            WrappedKeyStore(context),
            SystemTrust(),
            events,
        )
    }

    @After
    fun tearDown() {
        runCatching { runBlocking { core.forgetEverything() } }
        core.shutdown()
        core.close()
        dir.deleteRecursively()
    }

    private fun until(what: String, seconds: Long, f: () -> Boolean) {
        val end = System.nanoTime() + seconds * 1_000_000_000L
        while (!f()) {
            if (System.nanoTime() > end) fail("not within $seconds s: $what; log: ${events.log}")
            Thread.sleep(50)
        }
    }

    private fun live(t: TerminalSession) = t.state() is ConnState.Live

    @Test
    fun pairsAttachesTypesSeesTheEchoAndReattachesAfterTheBackground() {
        val args = InstrumentationRegistry.getArguments()
        val uri = args.getString("exit7PairUri")
            ?: return fail("pass -e exit7PairUri <pairing URI> (scripts/phase7/android.sh)")
        val name = args.getString("exit7Session") ?: "exit7"

        val host = runBlocking { core.pair(uri) }
        assertTrue("a direct route to the host", host.endpoints.isNotEmpty())
        val sessions = runBlocking { core.sessions(host.id) }
        val target = sessions.firstOrNull { it.name == name }
            ?.let { AttachTarget.Existing(it.id) }
            ?: AttachTarget.New(name)
        val ev = Terminal()
        val t = runBlocking {
            core.attach(host.id, AttachOptions(target, readOnly = false, follow = true, detachOthers = false), ev)
        }
        until("live", 30) { live(t) }

        val marker = "exit7-${System.nanoTime() % 100000}"
        until("the shell's prompt", 30) { t.visibleText().isNotBlank() }
        t.text("echo $marker-out\r")
        until("the echo and the output", 30) {
            val s = t.visibleText()
            s.contains("echo $marker-out") && s.lines().any { it.trim() == "$marker-out" }
        }

        // Background past the grace: detached; foreground: re-attached by the core.
        core.onBackground()
        until("detached after the grace", 60) { t.state() is ConnState.Detached }
        core.onForeground()
        until("re-attached", 60) { live(t) }
        t.text("echo $marker-again\r")
        until("typing after the re-attach", 30) { t.visibleText().contains("$marker-again") }
        assertTrue("never ended", ev.states.none { it is ConnState.Ended })
        t.detach()
        assertEquals(ConnState.Detached, t.state())
        assertNotNull(core.host(host.id))
    }
}
