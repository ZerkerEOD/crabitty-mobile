package io.zerkersec.crabitty.core

import io.zerkersec.crabitty.brand.Brand

/**
 * Loads the phone library with `System.loadLibrary` before JNA does (mobile.md 11.4), so the
 * library's `JNI_OnLoad` runs and registers NativeSurface's natives. Call it once at process
 * start (Application.onCreate, the push receivers) before any generated binding is used.
 */
object CoreLibrary {
    @Volatile
    private var loaded = false

    fun ensureLoaded() {
        if (loaded) return
        synchronized(this) {
            if (!loaded) {
                System.loadLibrary(Brand.CORE_LIBRARY)
                loaded = true
            }
        }
    }
}
