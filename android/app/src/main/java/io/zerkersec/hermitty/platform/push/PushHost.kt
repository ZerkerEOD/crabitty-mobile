package io.zerkersec.hermitty.platform.push

import io.zerkersec.hermitty.core.MobileCore
import io.zerkersec.hermitty.core.PlatformKeyStore

/**
 * The seam between this package and the app (defined here because the specification is
 * silent on who holds the core): the app's `Application` class implements it. Android creates
 * the `Application` before any service, receiver or worker, so the Firebase service, the
 * UnifiedPush receiver and the renewal worker reach the app's objects through
 * `context.applicationContext as? PushHost`, also when a push or the scheduled renewal starts
 * a cold process.
 *
 * The implementer calls [PushController.onAppStart] once from `Application.onCreate`.
 */
interface PushHost {
    /** `CoreConfig.stateDir`: the state directory `openPush` reads push.json from (6.3). */
    val pushStateDir: String

    /** The app's [PlatformKeyStore] (the one `MobileCore` was built with; ANDPLAT's). */
    val pushKeyStore: PlatformKeyStore

    /**
     * The app's core, created on first use; null when it cannot start (the app shows why on
     * its own screens). Called from background threads only.
     */
    fun pushCore(): MobileCore?
}

/**
 * Firebase Cloud Messaging as the `play` flavour provides it; the `foss` flavour has none
 * ([FlavorPush.fcm] returns null there). Implemented in `src/play/`.
 */
interface FcmBridge {
    /** True when Firebase is initialised (the owner's google-services.json was in the build, O4). */
    val available: Boolean

    /** Asks for the registration token; [done] gets it, or null when Firebase gave none. */
    fun requestToken(done: (String?) -> Unit)

    /** Deletes the token and stops automatic token generation (the user chose another delivery). */
    fun dropToken()
}
