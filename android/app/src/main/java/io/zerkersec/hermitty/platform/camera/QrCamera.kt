package io.zerkersec.hermitty.platform.camera

import android.content.Context
import android.content.res.Configuration
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * CameraX for QR reading (mobile.md 5.3): `Preview` into [surfaceView] and `ImageAnalysis`
 * (keep only the latest frame) running [QrAnalyzer] on its own thread, bound to [owner]'s
 * lifecycle, the back camera (the front one on a phone without it). [onText] gets decoded texts
 * on the main thread; [onError] a plain sentence when the camera cannot be used; [onAspect] the
 * preview's width over height as shown. Main thread only; [start] once, [stop] once.
 *
 * The preview draws into a plain `SurfaceView` through [SurfaceViewProvider], because
 * `camera-view` (`PreviewView`) is not in the offline cache (version catalog: O6, optional).
 */
class QrCamera(
    private val context: Context,
    private val surfaceView: SurfaceView,
    private val onText: (String) -> Unit,
    private val onError: (String) -> Unit,
    private val onAspect: (Float) -> Unit,
) {
    private val main = ContextCompat.getMainExecutor(context)
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val analyzer = QrAnalyzer { onText(it) }
    private val preview = Preview.Builder().build()
    private val analysis = ImageAnalysis.Builder()
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()
    private var provider: ProcessCameraProvider? = null
    private var stopped = false

    fun start(owner: LifecycleOwner) {
        preview.setSurfaceProvider(main, SurfaceViewProvider(surfaceView) { w, h -> onAspect(displayAspect(context, w, h)) })
        analysis.setAnalyzer(analysisExecutor, analyzer)
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            if (stopped) return@addListener
            try {
                val p = future.get()
                provider = p
                val selector = when {
                    p.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                    p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                    else -> null
                }
                if (selector == null) {
                    onError(TEXT_NO_CAMERA)
                } else {
                    p.unbind(preview, analysis)
                    p.bindToLifecycle(owner, selector, preview, analysis)
                }
            } catch (e: Exception) {
                // ExecutionException, CameraInfoUnavailableException, IllegalStateException,
                // IllegalArgumentException: the camera is busy, missing or refused.
                onError(TEXT_CAMERA_FAILED)
            }
        }, main)
    }

    fun stop() {
        if (stopped) return
        stopped = true
        provider?.unbind(preview, analysis)
        analysis.clearAnalyzer()
        analyzer.close()
        analysisExecutor.shutdown()
    }

    companion object {
        const val TEXT_NO_CAMERA = "This phone has no camera. Paste the pairing text or type the short code instead."
        const val TEXT_CAMERA_FAILED = "The camera could not be opened. Paste the pairing text or type the short code instead."

        /** Width over height of the preview as shown: buffers are landscape, the screen usually portrait. */
        fun displayAspect(context: Context, width: Int, height: Int): Float {
            if (width <= 0 || height <= 0) return 3f / 4f
            val portrait = context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            val landscapeBuffer = width >= height
            return if (portrait == landscapeBuffer) height.toFloat() / width else width.toFloat() / height
        }
    }
}

/**
 * Hands a `SurfaceView`'s surface to CameraX at the requested resolution (what `PreviewView`
 * does in its `SurfaceView` mode): set the buffer size, wait for `surfaceChanged` at that size,
 * then provide the surface; the request is withdrawn if CameraX cancels it. The camera
 * framework rotates buffers for a `SurfaceView`, so the preview is upright in the phone's
 * natural orientation (Unverified on devices; landscape may show a rotated preview).
 */
internal class SurfaceViewProvider(
    private val view: SurfaceView,
    private val onSize: (Int, Int) -> Unit,
) : Preview.SurfaceProvider {
    override fun onSurfaceRequested(request: SurfaceRequest) {
        val size = request.resolution
        val main = ContextCompat.getMainExecutor(view.context)
        onSize(size.width, size.height)
        val holder = view.holder
        var provided = false
        fun provide(surface: Surface) {
            if (provided) return
            provided = true
            request.provideSurface(surface, main) { /* the view owns the surface: nothing to release */ }
        }
        val callback = object : SurfaceHolder.Callback {
            override fun surfaceCreated(h: SurfaceHolder) = Unit

            override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {
                if (width == size.width && height == size.height) {
                    h.removeCallback(this)
                    provide(h.surface)
                }
            }

            override fun surfaceDestroyed(h: SurfaceHolder) {
                h.removeCallback(this)
                if (!provided) request.willNotProvideSurface()
            }
        }
        request.addRequestCancellationListener(main) { holder.removeCallback(callback) }
        holder.addCallback(callback)
        holder.setFixedSize(size.width, size.height)
        val frame = holder.surfaceFrame
        if (holder.surface?.isValid == true && frame.width() == size.width && frame.height() == size.height) {
            holder.removeCallback(callback)
            provide(holder.surface)
        }
    }
}
