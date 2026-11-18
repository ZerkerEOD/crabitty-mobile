package io.zerkersec.hermitty.platform.camera

import android.view.SurfaceView
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.zerkersec.hermitty.R

/**
 * The camera preview with QR reading (mobile.md 5.3) as a Compose element: a `SurfaceView`
 * driven by [QrCamera], bound to the screen's lifecycle (the navigation back-stack entry, so
 * the camera stops when the screen is left). [onText] receives decoded texts on the main thread
 * (pass them through a [ScanGate]); [onError] a plain sentence. The caller asks for the camera
 * permission first.
 */
@Composable
fun QrCameraView(
    onText: (String) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnText by rememberUpdatedState(onText)
    val currentOnError by rememberUpdatedState(onError)
    var aspect by remember { mutableFloatStateOf(3f / 4f) }
    val surfaceView = remember { SurfaceView(context) }

    DisposableEffect(lifecycleOwner, surfaceView) {
        val camera = QrCamera(
            context = context,
            surfaceView = surfaceView,
            onText = { currentOnText(it) },
            onError = { currentOnError(it) },
            onAspect = { aspect = it },
        )
        camera.start(lifecycleOwner)
        onDispose { camera.stop() }
    }

    val description = stringResource(R.string.pair_camera_view)
    AndroidView(
        factory = { surfaceView },
        modifier = modifier
            .aspectRatio(aspect)
            .semantics { contentDescription = description },
    )
}
