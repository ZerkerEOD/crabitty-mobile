package io.zerkersec.hermitty.core

/**
 * The one hand-written JNI entry (mobile.md 11.4). The phone library registers both natives
 * in `JNI_OnLoad` on this class, whose name it builds at run time from the brand constant.
 *
 * `acquire` wraps `ANativeWindow_fromSurface` and returns 0 on failure; the handle goes to
 * `RenderSurface.android(window, ...)`, which takes its own reference, and the caller then
 * calls `release` on its handle (`ANativeWindow_release`).
 */
object NativeSurface {
    init {
        CoreLibrary.ensureLoaded()
    }

    external fun acquire(surface: android.view.Surface): Long

    external fun release(handle: Long)
}
