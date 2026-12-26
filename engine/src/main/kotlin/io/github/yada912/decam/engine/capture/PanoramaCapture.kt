package io.github.yada912.decam.engine.capture

import android.graphics.Bitmap
import io.github.yada912.decam.core.pano.Lens
import io.github.yada912.decam.core.pano.Orientation
import io.github.yada912.decam.core.pano.PanoramaCanvas
import io.github.yada912.decam.core.pano.PanoramaGuide
import io.github.yada912.decam.core.pano.PanoramaHint
import io.github.yada912.decam.core.pano.PanoramaKind
import io.github.yada912.decam.core.pano.Quat
import io.github.yada912.decam.core.pano.SphereCrop
import io.github.yada912.decam.core.pano.Target
import io.github.yada912.decam.engine.gl.RenderEngine
import java.nio.ByteBuffer
import kotlin.math.abs

data class PanoramaState(
    val kind: PanoramaKind,
    val hint: PanoramaHint = PanoramaHint.READY,
    val progress: Float = 0f,
    val shots: Int = 0,
    val targets: List<Target> = emptyList(),
    /** Direction of the first frame, in world degrees. The dots are relative to it. */
    val heading: Double = 0.0,
    val lens: Lens? = null,
    val preview: Bitmap? = null,
    /** How far the picture moved a frame away from where the gyroscope put it, in degrees. */
    val correction: Float = 0f,
    val finishing: Boolean = false,
)

internal class FinishedPanorama(val bitmap: Bitmap, val crop: SphereCrop)

/**
 * Watches where the phone points, picks frames and stitches them as they come, so nothing waits at the end.
 * [claimed] is the lens as the phone describes it. The first bit of turning shows what it really is, see [onMeasured].
 */
internal class PanoramaCapture(
    render: RenderEngine,
    private val kind: PanoramaKind,
    private val claimed: Lens,
    private val maxPixels: Long,
    private val sweepLimit: Double,
    private val orientationAt: (Long) -> Quat?,
    private val onProgress: (PanoramaState) -> Unit,
    private val onMeasured: (scale: Double) -> Unit,
    private val onDue: () -> Unit,
) {
    private class Held(val pixels: ByteBuffer, val stride: Int, val at: Quat, val ns: Long)

    private var lens = claimed
    private var guide = PanoramaGuide(kind, lens, sweepLimit)
    private var pano = 0L
    private lateinit var crop: SphereCrop
    private var state = PanoramaState(kind, targets = guide.targets, lens = lens)
    private var due = false
    private val report = FloatArray(5)

    /** The first frame, kept until the lens is known. */
    private var first: Held? = null
    private var previous: Pair<Quat, Long>? = null

    /** Corrections, for tests and for the log. */
    val corrections = mutableListOf<List<Float>>()

    private val tap = FrameTap(render, lens.width, lens.height, { !due }) { image ->
        if (due) return@FrameTap
        val q = orientationAt(image.timestamp) ?: return@FrameTap
        val plane = image.planes[0]
        if (pano == 0L && !measured(plane.buffer, plane.rowStride, q, image.timestamp)) return@FrameTap
        frame(plane.buffer, plane.rowStride, q, image.timestamp)
    }

    /** Returns false while more turning is needed to know the lens. */
    private fun measured(pixels: ByteBuffer, stride: Int, q: Quat, ns: Long): Boolean {
        val start = first
        if (start == null) {
            val copy = ByteBuffer.allocateDirect(pixels.capacity()).apply { put(pixels.duplicate().apply { clear() }) }
            first = Held(copy, stride, q, ns)
            // The guide shows its dots from here. It starts over once the lens is known.
            guide.step(q, ns)
            state = state.copy(hint = PanoramaHint.TURN, shots = 1, targets = guide.targets, heading = guide.heading!!)
            onProgress(state)
            return false
        }
        val (last, lastNs) = previous ?: (start.at to start.ns)
        val speed = if (ns > lastNs) q.angleTo(last) / ((ns - lastNs) / 1e9) else 0.0
        previous = q to ns
        val turned = q.angleTo(start.at)
        val enough = (claimed.horizontalFov * 0.25).coerceIn(5.0, 12.0)
        if (turned < enough) return false
        // Picture and gyroscope are never exactly in step, which matters less the slower the phone moves.
        // For a sphere people stop at each dot. In a sweep they do not, so a longer turn has to make up for it.
        val steady = speed < PanoramaGuide.STILL_SPEED
        if (!steady && turned < enough * 1.5) return false
        if (speed > PanoramaGuide.MAX_SWEEP_SPEED && turned < GIVE_UP_DEGREES) return false
        if (turned < GIVE_UP_DEGREES && stride == start.stride) {
            val turn = (start.at.inverse * q).toMatrix()
            val scale = NativePano.measure(start.pixels, pixels, lens.width, lens.height, stride, lens.focalPx.toFloat(), turn).toDouble()
            // The stitcher evens out a few percent by itself, and does so more exactly than one pair of frames can.
            if (abs(scale - 1) > 0.05) {
                lens = lens.copy(focalPx = lens.focalPx * scale)
                onMeasured(scale)
            }
        }
        begin(start)
        return !due
    }

    private fun begin(start: Held) {
        guide = PanoramaGuide(kind, lens, sweepLimit)
        state = PanoramaState(kind, targets = guide.targets, lens = lens)
        frame(start.pixels, start.stride, start.at, start.ns)
        first = null
    }

    private fun frame(pixels: ByteBuffer, stride: Int, q: Quat, ns: Long) {
        val step = guide.step(q, ns)
        val heading = guide.heading!!
        if (step.capture) {
            if (pano == 0L) {
                crop = PanoramaCanvas.plan(kind, lens, maxPixels, Orientation.view(q).pitch)
                pano = NativePano.create(crop.fullWidth, crop.top, crop.height)
                if (pano == 0L) {
                    due = true
                    onDue()
                    return
                }
            }
            val turned = Quat.axis(heading, 0.0, 0.0, 1.0) * q
            NativePano.add(pano, pixels, lens.width, lens.height, stride, lens.focalPx.toFloat(), turned.toMatrix(), report)
            corrections += report.toList()
            state = state.copy(shots = state.shots + 1, correction = report[0], preview = preview())
        }
        state = state.copy(hint = step.hint, progress = step.progress, targets = guide.targets, heading = heading)
        onProgress(state)
        if (step.hint == PanoramaHint.DONE) {
            due = true
            onDue()
        }
    }

    private fun preview(): Bitmap {
        val width = 480
        return Bitmap.createBitmap(width, (width.toLong() * crop.height / crop.fullWidth).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            .also { NativePano.read(pano, it, 0, 0, crop.fullWidth, crop.height) }
    }

    fun finish(): FinishedPanorama? {
        var result: FinishedPanorama? = null
        tap.close {
            onProgress(state.copy(finishing = true))
            // Stopped after a single frame. That is still a picture.
            first?.takeIf { pano == 0L }?.let(::begin)
            if (pano != 0L) {
                result = runCatching { cut() }.getOrNull()
                NativePano.destroy(pano)
            }
        }
        return result
    }

    /** A sphere is saved whole. A sweep loses its empty and ragged edges. */
    private fun cut(): FinishedPanorama? {
        val b = IntArray(5)
        if (!NativePano.bounds(pano, b)) return null
        val part = if (kind == PanoramaKind.SPHERE || b[3] < 32) crop else SphereCrop(crop.fullWidth, b[0], crop.top + b[2], b[1], b[3])
        val bitmap = Bitmap.createBitmap(part.width, part.height, Bitmap.Config.ARGB_8888)
        if (!NativePano.read(pano, bitmap, part.left, part.top - crop.top, part.width, part.height)) return null
        // A picture that crosses the back of the sphere would need two crop areas. Turning the sphere avoids that.
        return FinishedPanorama(bitmap, if (part.left + part.width > part.fullWidth) part.copy(left = 0) else part)
    }

    private companion object {
        /** After this much turning the first two frames no longer overlap enough to compare. */
        const val GIVE_UP_DEGREES = 25.0
    }
}
