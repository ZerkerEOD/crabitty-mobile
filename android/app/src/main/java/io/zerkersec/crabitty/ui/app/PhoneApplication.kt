package io.zerkersec.crabitty.ui.app

import android.app.Application
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import io.zerkersec.crabitty.core.MobileCore
import io.zerkersec.crabitty.core.PlatformKeyStore
import io.zerkersec.crabitty.platform.keys.WrappedKeyStore
import io.zerkersec.crabitty.platform.lock.AppLock
import io.zerkersec.crabitty.platform.push.PushHost

/**
 * The application object (`android:name=".ui.app.PhoneApplication"` in the manifest). It owns
 * the process-wide objects ([keyStore], [lock]) and registers the rest ([FeatureWiring]). It
 * does not start the core on the main thread: the splash shows before the core starts (5.1);
 * the first screen that needs the core starts it off the main thread, and the push start-up
 * ([io.zerkersec.crabitty.platform.push.PushController.onAppStart]) may start it in the
 * background.
 *
 * It is ANDPUSH's [PushHost]: the Firebase service, the UnifiedPush receiver and the renewal
 * worker reach the core and the key store through it, also in a cold process started by a push.
 */
class PhoneApplication : Application(), PushHost {
    /** The one key store of the process: `MobileCore`'s and push's (6.2, 6.3). */
    val keyStore: WrappedKeyStore by lazy { WrappedKeyStore(this) }

    /** The app lock's settings source (5.8). */
    val lockSettings: AppLockSettings by lazy { AppLockSettings(this) }

    /** The one app lock of the process (5.8, 15.2 P1). */
    lateinit var lock: AppLock
        private set

    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate() {
        super.onCreate()
        // Compose's semantic autofill marks its view important for autofill and reports every
        // focused text field to the autofill service, past any window-level opt-out
        // ([PrivateInput]); the short code and the access codes in URLs must never reach it. The
        // app has no field that autofill could help with, so it is off before any screen exists.
        ComposeUiFlags.isSemanticAutofillEnabled = false
        AppCore.init(this)
        lock = AppLock(settings = { lockSettings.current() })
        FeatureWiring.install(this)
    }

    override val pushStateDir: String get() = AppCore.stateDir(this)

    override val pushKeyStore: PlatformKeyStore get() = keyStore

    override fun pushCore(): MobileCore? = try {
        AppCore.core()
    } catch (e: CoreUnavailableException) {
        null
    }
}
