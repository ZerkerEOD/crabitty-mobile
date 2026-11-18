package io.zerkersec.hermitty.ui.agents

import io.zerkersec.hermitty.core.AgentsChannelInterface
import io.zerkersec.hermitty.core.AgentsEvents
import io.zerkersec.hermitty.core.CoreLibrary
import io.zerkersec.hermitty.core.Disposable
import io.zerkersec.hermitty.core.MobileCoreInterface
import io.zerkersec.hermitty.ui.app.closeAgentsChannel

/**
 * The seams of the agents screens (mobile.md 5.6, 9). The view model talks to the core only
 * through these, so the JVM unit tests run it against fakes without loading the native library.
 */

/** Opens a host's agents channel. Production: [CoreAgentsOpener]. */
fun interface AgentsOpener {
    /** Throws the interface's `CoreException` when the core refuses or is a stub. */
    suspend fun open(host: String, events: AgentsEvents): AgentsChannelInterface
}

/**
 * Runs a block on the UI thread. Callbacks of [AgentsEvents] arrive on core threads
 * (mobile.md 11.1) and are handed over through this; tests run blocks at once.
 */
fun interface UiPoster {
    fun post(block: () -> Unit)
}

/** The real opener: `MobileCore::agents` (a connection without an attachment, 18.1). */
class CoreAgentsOpener(private val core: MobileCoreInterface) : AgentsOpener {
    override suspend fun open(host: String, events: AgentsEvents): AgentsChannelInterface {
        CoreLibrary.ensureLoaded()
        return core.agents(host, events)
    }
}

/**
 * Closes a channel on the Rust side and then frees its handle. Never throws: closing happens
 * on teardown paths where an error has nobody to show it to.
 */
internal fun releaseChannel(channel: AgentsChannelInterface) {
    runCatching { closeAgentsChannel(channel) }
    if (channel is Disposable) runCatching { channel.destroy() }
}
