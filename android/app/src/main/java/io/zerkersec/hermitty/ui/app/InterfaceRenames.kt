package io.zerkersec.hermitty.ui.app

import io.zerkersec.hermitty.core.AgentsChannelInterface
import io.zerkersec.hermitty.core.CoreException
import io.zerkersec.hermitty.core.PlatformException

/*
 * The two interface names the generated Kotlin bindings could not compile with (see the header
 * of android/bindings-shim.patch): the error field `message` (renamed `detail`) and
 * `AgentsChannel.close` (renamed `close_channel`, Kotlin `closeChannel`). App code reaches them
 * only through the two functions below, so the regenerated bindings change nothing else.
 */

/**
 * The core's own sentence carried by an error variant (`detail`), or null when the variant has
 * none (KeyChanged and NotPaired carry a host id, ReadOnly, Cancelled and NotImplemented
 * nothing). Never the `Throwable.message` rendering (`detail=...`).
 */
// INTERFACE-RENAME
fun errorDetail(e: Throwable): String? = when (e) {
    is CoreException.Invalid -> e.detail
    is CoreException.Unreachable -> e.detail
    is CoreException.Refused -> e.detail
    is CoreException.Expired -> e.detail
    is CoreException.Exists -> e.detail
    is CoreException.Limited -> e.detail
    is CoreException.Platform -> e.detail
    is CoreException.Storage -> e.detail
    is CoreException.Internal -> e.detail
    is PlatformException.Unavailable -> e.detail
    is PlatformException.Denied -> e.detail
    is PlatformException.Failed -> e.detail
    else -> null
}

/** Closes an agents channel on the Rust side (`AgentsChannel::close_channel`). */
// INTERFACE-RENAME
fun closeAgentsChannel(channel: AgentsChannelInterface) {
    channel.closeChannel()
}
