package io.zerkersec.hermitty.ui.app

import android.app.Application
import io.zerkersec.hermitty.core.MobileCore
import io.zerkersec.hermitty.core.PlatformKeyStore
import io.zerkersec.hermitty.platform.keys.WrappedKeyStore
import io.zerkersec.hermitty.platform.lock.AppLock
import io.zerkersec.hermitty.platform.push.PushHost

/**
 * The application object (`android:name=".ui.app.PhoneApplication"` in the manifest). It owns
 * the process-wide objects ([keyStore], [lock]) and registers the rest ([FeatureWiring]). It
 * does not start the core on the main thread: the splash shows before the core starts (5.1);
 * the first screen that needs the core starts it off the main thread, and the push start-up
 * ([io.zerkersec.hermitty.platform.push.PushController.onAppStart]) may start it in the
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

    override fun onCreate() {
        super.onCreate()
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
