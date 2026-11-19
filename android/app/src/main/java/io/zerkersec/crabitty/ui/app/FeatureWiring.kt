package io.zerkersec.crabitty.ui.app

import android.content.Context
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import io.zerkersec.crabitty.core.PlatformKeyStore
import io.zerkersec.crabitty.core.PlatformSigner
import io.zerkersec.crabitty.core.PlatformTrust
import io.zerkersec.crabitty.platform.keys.KeystoreSigner
import io.zerkersec.crabitty.platform.push.PushController
import io.zerkersec.crabitty.platform.trust.SystemTrust

/**
 * What the app registers at start (from [PhoneApplication.onCreate], main thread): the
 * platform objects of the core, the app lock and the push start-up. The screens of the other
 * packages are called directly by the navigation graph ([AppNavHost]).
 */
internal object FeatureWiring {
    fun install(app: PhoneApplication) {
        // ANDPLAT: the device key signer, the shared key store and the system trust (11.2).
        AppCore.platform = { ctx -> DevicePlatform(ctx, app.keyStore) }

        // ANDPLAT: one app lock per process, on the process lifecycle.
        app.lock.install()

        // ANDPUSH: channels, registration refresh and the renewal schedule; then missed
        // alerts on every foreground (8.3, 12.2). A build without its native library still
        // starts (the screens say what is missing).
        try {
            PushController.onAppStart(app)
        } catch (e: LinkageError) {
            Log.w(TAG, "push start skipped: core library missing")
        } catch (e: RuntimeException) {
            Log.w(TAG, "push start failed: ${e.javaClass.simpleName}")
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                PushController.get(app).showMissedAlerts()
            }
        })
    }

    private const val TAG = "app"
}

/** ANDPLAT's implementations of the core's platform interfaces. */
private class DevicePlatform(private val context: Context, private val store: PlatformKeyStore) : PlatformServices {
    override fun signer(): PlatformSigner = KeystoreSigner(context)
    override fun keyStore(): PlatformKeyStore = store
    override fun trust(): PlatformTrust = SystemTrust()
}
