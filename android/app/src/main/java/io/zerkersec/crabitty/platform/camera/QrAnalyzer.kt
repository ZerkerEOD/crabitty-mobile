package io.zerkersec.crabitty.platform.camera

import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A CameraX analyzer that reads QR codes with ML Kit's bundled barcode model (mobile.md 5.3;
 * `com.google.mlkit:barcode-scanning` works offline: the model is in the app, nothing is
 * downloaded). [onText] gets each decoded text on the main thread; binary QR codes (no text)
 * are ignored. The text is never logged.
 */
class QrAnalyzer(private val onText: (String) -> Unit) : ImageAnalysis.Analyzer, Closeable {
    private val scanner = BarcodeScanning.getClient(
        BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build(),
    )
    private val closed = AtomicBoolean(false)

    @androidx.annotation.OptIn(markerClass = [ExperimentalGetImage::class])
    override fun analyze(image: ImageProxy) {
        val media = image.image
        if (media == null || closed.get()) {
            image.close()
            return
        }
        val input = InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees)
        scanner.process(input)
            .addOnSuccessListener { codes ->
                if (!closed.get()) {
                    codes.firstNotNullOfOrNull { it.rawValue }?.let(onText)
                }
            }
            // The frame is released whatever the outcome; a failed frame is simply skipped.
            .addOnCompleteListener { image.close() }
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) scanner.close()
    }
}
