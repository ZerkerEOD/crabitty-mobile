package io.zerkersec.hermitty.ui.terminal

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import io.zerkersec.hermitty.core.CoreLibrary
import io.zerkersec.hermitty.core.NativeSurface
import io.zerkersec.hermitty.core.RenderSurface

/**
 * The terminal's drawing surface (mobile.md 5.5, 11.4, 13.2): a [SurfaceView] whose
 * `Surface` goes to the Rust renderer through [NativeSurface], with frame pacing by
 * [Choreographer] (`RenderSurface.vsync` on every frame while visible; the render thread
 * draws only when the session is dirty).
 *
 * Surface lifecycle (13.2): `surfaceCreated` makes a new [RenderSurface] (`acquire`, the
 * constructor takes its own reference, then this view `release`s its handle);
 * `surfaceChanged` resizes it; `surfaceDestroyed` stops the frame callbacks, tells the
 * listener (which detaches the session from it) and calls `RenderSurface.release` before
 * returning, as Android requires. Main thread only.
 */
class TerminalSurfaceView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Choreographer.FrameCallback {
    interface Listener {
        fun onSurfaceAvailable(surface: RenderSurface)
        fun onSurfaceLost(surface: RenderSurface)
        fun onSurfaceFailed(error: Throwable)
    }

    var listener: Listener? = null
        set(value) {
            field = value
            render?.let { value?.onSurfaceAvailable(it) }
        }

    private var render: RenderSurface? = null
    private var renderVisible = true
    private var ticking = false
    private var failed = false

    init {
        holder.addCallback(this)
        // Opaque surface (13.2): no blending with the window behind it.
        holder.setFormat(android.graphics.PixelFormat.OPAQUE)
    }

    /** The backend name for diagnostics ("vulkan" or "gles"), or null without a surface. */
    val backend: String? get() = render?.let { runCatching { it.backend() }.getOrNull() }

    override fun surfaceCreated(holder: SurfaceHolder) {
        val frame = holder.surfaceFrame
        val w = if (width > 0) width else frame.width()
        val h = if (height > 0) height else frame.height()
        create(holder.surface, w, h)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        val rs = render
        if (rs == null) {
            create(holder.surface, width, height)
            return
        }
        if (width <= 0 || height <= 0) return
        try {
            rs.resize(width.toUInt(), height.toUInt(), scale())
        } catch (e: Exception) {
            listener?.onSurfaceFailed(e)
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        stopTicking()
        val rs = render ?: return
        render = null
        listener?.onSurfaceLost(rs)
        try {
            rs.release()
        } catch (e: Exception) {
            // Released anyway when the object is destroyed below.
        }
        rs.destroy()
    }

    /** ON_START / ON_STOP of the screen (12.2): stop drawing in the background. */
    fun setRenderVisible(visible: Boolean) {
        renderVisible = visible
        render?.let { rs -> runCatching { rs.setVisible(visible) } }
        updateTicking()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!ticking) return
        val rs = render
        if (rs == null) {
            ticking = false
            return
        }
        try {
            rs.vsync(frameTimeNanos.toULong())
        } catch (e: Exception) {
            ticking = false
            listener?.onSurfaceFailed(e)
            return
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun onDetachedFromWindow() {
        stopTicking()
        super.onDetachedFromWindow()
    }

    private fun create(surface: Surface, w: Int, h: Int) {
        if (render != null || w <= 0 || h <= 0 || !surface.isValid) return
        try {
            CoreLibrary.ensureLoaded()
            val handle = NativeSurface.acquire(surface)
            check(handle != 0L) { "no native window" }
            val rs = try {
                RenderSurface.android(handle.toULong(), w.toUInt(), h.toUInt(), scale())
            } finally {
                NativeSurface.release(handle)
            }
            render = rs
            failed = false
            // The backend is chosen when a session first draws; the controller logs it then.
            if (debuggable()) Log.i(TAG, "renderer: surface ${w}x$h")
            runCatching { rs.setVisible(renderVisible) }
            listener?.onSurfaceAvailable(rs)
            updateTicking()
        } catch (e: Exception) {
            reportOnce(e)
        } catch (e: LinkageError) {
            // The native library is missing or lacks the natives (UnsatisfiedLinkError).
            reportOnce(e)
        }
    }

    private fun reportOnce(e: Throwable) {
        // Debug builds only: the core's detail names the failing step, never terminal content.
        if (debuggable()) Log.w(TAG, "renderer: surface failed: ${e.javaClass.simpleName}: ${e.message}")
        if (!failed) listener?.onSurfaceFailed(e)
        failed = true
    }

    private fun debuggable(): Boolean = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private fun scale(): Float = resources.displayMetrics.density

    private fun updateTicking() {
        if (render != null && renderVisible) {
            if (!ticking) {
                ticking = true
                Choreographer.getInstance().postFrameCallback(this)
            }
        } else {
            stopTicking()
        }
    }

    private fun stopTicking() {
        if (ticking) {
            ticking = false
            Choreographer.getInstance().removeFrameCallback(this)
        }
    }
}

private const val TAG = "core"
