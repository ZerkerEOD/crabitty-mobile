package io.zerkersec.hermitty.platform.push

import android.content.Context

/**
 * The `foss` flavour's push pieces (mobile.md 8.1): no Google library, UnifiedPush only. The
 * `play` flavour has a class of the same name that adds Firebase.
 */
object FlavorPush {
    @Suppress("UNUSED_PARAMETER")
    fun fcm(context: Context): FcmBridge? = null
}
