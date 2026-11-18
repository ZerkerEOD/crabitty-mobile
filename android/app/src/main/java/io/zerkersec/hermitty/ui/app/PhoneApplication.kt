package io.zerkersec.hermitty.ui.app

import android.app.Application
import android.content.ComponentCallbacks2

/**
 * The application object (needs `android:name=".ui.app.PhoneApplication"` in the manifest;
 * integration diff). It registers the other packages' screens and platform objects
 * ([FeatureWiring]) and the process lifecycle hooks ([AppCore.init]). It does not start the
 * core: the splash shows before the core starts (5.1), and the first screen that needs the
 * core starts it.
 */
class PhoneApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        FeatureWiring.install()
        AppCore.init(this)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // 12.2: TRIM_MEMORY_RUNNING_LOW (and the stronger levels) -> on_memory_warning.
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        ) {
            AppCore.onMemoryWarning()
        }
    }
}
