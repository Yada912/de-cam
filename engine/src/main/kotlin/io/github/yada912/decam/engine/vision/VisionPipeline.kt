package io.github.yada912.decam.engine.vision

import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import io.github.yada912.decam.core.scan.Detection
import io.github.yada912.decam.core.scan.DetectionKind
import io.github.yada912.decam.core.scan.NormRect
import io.github.yada912.decam.core.scan.ScanStabilizer
import io.github.yada912.decam.core.scan.VisionThrottle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicInteger

data class VisionStats(val scans: Long, val averageMs: Double, val lastError: String? = null)

/**
 * Scans a small grey copy of the picture for codes and text.
 *
 * The GPU draws that copy straight into NV21 layout, and only when this class says it is free, so
 * at most one frame is ever waiting. Scanning can be late but it cannot hold up the viewfinder.
 */
class VisionPipeline(
    private val onSharpness: (timestampNs: Long, value: Double) -> Unit = { _, _ -> },
) {
    private val thread = HandlerThread("decam-vision", android.os.Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
    private val handler = Handler(thread.looper)

    // Made on the first scan, on the scanner thread. Loading them would delay the first picture.
    private val barcodeClient = lazy {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(
                Barcode.FORMAT_QR_CODE, Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_ITF, Barcode.FORMAT_DATA_MATRIX,
                Barcode.FORMAT_PDF417, Barcode.FORMAT_AZTEC,
            ).build(),
        )
    }
    private val textClient = lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }
    private val stabilizer = ScanStabilizer()
    private val reader: ImageReader = ImageReader.newInstance(WIDTH / 4, HEIGHT * 3 / 2, PixelFormat.RGBA_8888, 2)
    private var packed: ByteBuffer? = null
    private var textCopy: ByteBuffer? = null
    /** Reads that still use native memory, plus one for this object. The last one out frees it. */
    private val users = AtomicInteger(1)
    private var scans = 0L
    private var totalNs = 0L
    @Volatile
    private var lastError: String? = null

    val throttle = VisionThrottle()

    /** Reading text costs far more than reading codes, so it has its own, slower budget. */
    val textThrottle = VisionThrottle(maxFps = 2.0, maxDutyCycle = 0.3, maxIntervalNs = 3_000_000_000)
    val surface: Surface get() = reader.surface
    private val _detections = MutableStateFlow<List<Detection>>(emptyList())
    val detections: StateFlow<List<Detection>> = _detections.asStateFlow()

    @Volatile
    var stats = VisionStats(0, 0.0)
        private set

    init {
        reader.setOnImageAvailableListener({ r ->
            val image = runCatching { r.acquireLatestImage() }.getOrNull()
            if (image == null) throttle.finish(0) else scan(image)
        }, handler)
    }

    fun wants(timestampNs: Long): Boolean = throttle.tryStart(timestampNs)

    private fun scan(image: Image) {
        val started = System.nanoTime()
        val plane = image.planes[0]
        val source = plane.buffer
        val rows = HEIGHT * 3 / 2
        val buffer = if (plane.rowStride == WIDTH) source else {
            val target = packed ?: ByteBuffer.allocateDirect(WIDTH * rows).also { packed = it }
            if (!NativeFrameStats.compact(source, plane.rowStride, target, WIDTH, rows)) {
                image.close()
                throttle.finish(0)
                return
            }
            target
        }
        buffer.rewind()
        val sharpness = NativeFrameStats.sharpness(buffer, WIDTH, HEIGHT, WIDTH)
        if (sharpness >= 0) onSharpness(image.timestamp, sharpness)

        val input = InputImage.fromByteBuffer(buffer, WIDTH, HEIGHT, 0, InputImage.IMAGE_FORMAT_NV21)
        if (textThrottle.tryStart(started)) readText(buffer)
        users.incrementAndGet()
        barcodeClient.value.process(input).addOnCompleteListener({ it.run() }) { codes ->
            codes.exception?.let { lastError = "Barcodes: ${it.message}" }
            val found = if (codes.isSuccessful) codes.result.mapNotNull(::toDetection) else emptyList()
            // The scanner reads the image's own memory, so it stays open until now.
            image.close()
            val cost = System.nanoTime() - started
            publish(found)
            scans++
            totalNs += cost
            stats = VisionStats(scans, totalNs / 1e6 / scans, lastError)
            throttle.finish(cost)
            leave()
        }
    }

    /** Works on a copy (1 MB), so that a slow read does not keep barcodes waiting for their next image. */
    private fun readText(source: ByteBuffer) {
        val started = System.nanoTime()
        val copy = textCopy ?: ByteBuffer.allocateDirect(source.remaining()).also { textCopy = it }
        copy.clear()
        copy.put(source.duplicate()).flip()
        users.incrementAndGet()
        textClient.value.process(InputImage.fromByteBuffer(copy, WIDTH, HEIGHT, 0, InputImage.IMAGE_FORMAT_NV21))
            .addOnCompleteListener({ it.run() }) { blocks ->
                blocks.exception?.let { lastError = "Text: ${it.message}" }
                if (blocks.isSuccessful) {
                    publish(
                        blocks.result.textBlocks
                            .filter { block -> block.text.count { it.isLetterOrDigit() } >= MIN_TEXT }
                            .map { Detection(DetectionKind.TEXT, it.text, it.boundingBox?.normalised()) },
                    )
                }
                textThrottle.finish(System.nanoTime() - started)
                leave()
            }
    }

    private fun publish(found: List<Detection>) {
        synchronized(stabilizer) { _detections.value = stabilizer.update(found, SystemClock.elapsedRealtime()) }
    }

    private fun toDetection(code: Barcode): Detection? {
        val value = code.rawValue ?: return null
        val kind = when (code.format) {
            Barcode.FORMAT_QR_CODE -> DetectionKind.QR
            Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E -> DetectionKind.PRODUCT_BARCODE
            else -> DetectionKind.OTHER_CODE
        }
        return Detection(kind, value, code.boundingBox?.normalised(), upcE = code.format == Barcode.FORMAT_UPC_E)
    }

    private fun Rect.normalised() = NormRect(
        left.toFloat() / WIDTH, top.toFloat() / HEIGHT, right.toFloat() / WIDTH, bottom.toFloat() / HEIGHT,
    )

    fun release() {
        throttle.enabled = false
        textThrottle.enabled = false
        handler.post {
            reader.setOnImageAvailableListener(null, null)
            leave()
        }
        thread.quitSafely()
    }

    /** ML Kit reads the picture in native code. Closing the reader under it crashes the whole app. */
    private fun leave() {
        if (users.decrementAndGet() > 0) return
        if (barcodeClient.isInitialized()) barcodeClient.value.close()
        if (textClient.isInitialized()) textClient.value.close()
        reader.close()
    }

    companion object {
        /**
         * Upright 3:4. A width of 768 keeps GPU rows unpadded on common hardware, and leaves an
         * EAN-13 that fills a third of the picture the two pixels per bar that ML Kit asks for.
         */
        const val WIDTH = 768
        const val HEIGHT = 1024
        private const val MIN_TEXT = 4
    }
}
