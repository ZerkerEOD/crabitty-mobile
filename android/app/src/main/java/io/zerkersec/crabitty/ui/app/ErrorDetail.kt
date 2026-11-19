package io.zerkersec.crabitty.ui.app

import io.zerkersec.crabitty.core.CoreException
import io.zerkersec.crabitty.core.PlatformException

/**
 * The core's own sentence carried by an error variant (`detail`), or null when the variant has
 * none (KeyChanged and NotPaired carry a host id, ReadOnly, Cancelled and NotImplemented
 * nothing). Never the `Throwable.message` rendering (`detail=...`): the variants share no base
 * type that carries `detail`, so this one function dispatches over them.
 */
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
