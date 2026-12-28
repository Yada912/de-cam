package io.github.yada912.decam.engine.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.SystemClock
import android.util.Log
import io.github.yada912.decam.core.pano.GuideStep
import io.github.yada912.decam.core.pano.Lens
import io.github.yada912.decam.core.pano.Orientation
import io.github.yada912.decam.core.pano.PanoramaCanvas
import io.github.yada912.decam.core.pano.PanoramaGuide
import io.github.yada912.decam.core.pano.PanoramaHint
import io.github.yada912.decam.core.pano.PanoramaKind
import io.github.yada912.decam.core.pano.Quat
import io.github.yada912.decam.core.pano.SphereCrop
import io.github.yada912.decam.engine.gl.RenderEngine
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs

data class PanoramaState(
    val kind: PanoramaKind,
    val hint: PanoramaHint = PanoramaHint.READY,
    val progress: Float = 0f,
    val shots: Int = 0,
    /** World directions that are not in the picture yet, three numbers each. */
    val open: FloatArray = FloatArray(0),
    /** World direction to turn to next. Null while either side is fine. */
    val next: FloatArray? = null,
    /** Direction of the first frame, in world degrees. It is the middle of the picture. */
    val heading: Double = 0.0,
    val lens: Lens? = null,
    val preview: Bitmap? = null,
    val crop: SphereCrop? = null,
    /** How far the picture moved a frame away from where the gyroscope put it, in degrees. */
    val correction: Float = 0f,
    val finishing: Boolean = false,
)

internal class FinishedPanorama(val bitmap: Bitmap, val crop: SphereCrop)

/**
 * Watches where the phone points and picks frames. While turning they are only joined roughly, on a small
 * canvas, and kept as files. At the end all of them are lined up with each other at once and drawn at full
 * size. Joined one by one, small errors add up and the circle does not close.
 * A phone that is still busy with one frame skips to the next good one, so its speed only sets how many
 * photos go in. [claimed] is the lens as the phone describes it. The first bit of turning shows what it
 * really is, see [onMeasured].
 */
internal class PanoramaCapture(
    render: RenderEngine,
    private val kind: PanoramaKind,
    private val claimed: Lens,
    private val maxPixels: Long,
    /** Where the photos wait until all of them can be joined. Emptied before and after. */
    private val folder: File,
    private val sweepLimit: Double,
    private val orientationAt: (Long) -> Quat?,
    private val exposureNs: () -> Long,
    private val onProgress: (PanoramaState) -> Unit,
    private val onMeasured: (scale: Double) -> Unit,
    private val onDue: () -> Unit,
) {
    private class Held(val pixels: ByteBuffer, val stride: Int, val at: Quat, val ns: Long)

    private var lens = claimed
    private var guide = PanoramaGuide(kind, lens, sweepLimit)
    private var pano = 0L
    private var canvas: Bitmap? = null
    private lateinit var crop: SphereCrop

    @Volatile
    private var state = PanoramaState(kind, lens = lens)

    @Volatile
    private var due = false
    private val report = FloatArray(5)
    private var previewMs = 0L
    private var workMs = 0L

    /** The first frame, kept until the lens is known. */
    private var first: Held? = null
    private var previous: Pair<Quat, Long>? = null
    private var moving: Held? = null
    private var movingSpeed = 0.0

    /** Carries each photo to its file. */
    private var page: Bitmap? = null

    /** How long after the light the time on a frame is. */
    @Volatile
    private var lateNs = 0L

    /** The lens is known, so from here the gyroscope alone picks the frames, before any is copied. */
    @Volatile
    private var picking = false

    @Volatile
    private var quality = 1f

    /** Corrections, for tests and for the log. */
    val corrections = mutableListOf<List<Float>>()

    private val tap = FrameTap(render, lens.width, lens.height, ::wants) { image ->
        val q = if (due) null else orientationAt(image.timestamp - lateNs)
        if (q == null) return@FrameTap
        val plane = image.planes[0]
        if (picking) add(plane.buffer, plane.rowStride, q, quality)
        else measure(plane.buffer, plane.rowStride, q, image.timestamp)
    }

    /**
     * Runs for every camera frame on the thread that draws, and never while a frame is being stitched. Most
     * frames are not needed, and copying those would cost more than the stitching.
     */
    private fun wants(ns: Long): Boolean {
        if (due) return false
        if (!picking) return true
        val q = orientationAt(ns - lateNs) ?: return false
        val step = guide.step(q, ns, exposureNs())
        publish(step)
        quality = step.quality
        return step.capture
    }

    private fun publish(step: GuideStep) {
        val heading = guide.heading!!
        val next = guide.next?.let { t -> Orientation.direction(t.yaw + heading, t.pitch).let { d -> FloatArray(3) { d[it].toFloat() } } }
        state = state.copy(hint = step.hint, progress = step.progress, open = guide.open, next = next, heading = heading)
        onProgress(state)
        if (step.hint == PanoramaHint.DONE && !step.capture) end()
    }

    private fun end() {
        due = true
        onDue()
    }

    /**
     * Compares frames until the lens is known, and how late the picture is. Phones may stamp a frame some time
     * after it was seen, and then a moving frame lands beside its place. Two frames from the same steady turn
     * are late by the same angle, so they show the lens alone. The first frame, taken at rest, then shows the delay.
     */
    private fun measure(pixels: ByteBuffer, stride: Int, q: Quat, ns: Long) {
        fun held() = Held(ByteBuffer.allocateDirect(pixels.capacity()).apply { put(pixels.duplicate().apply { clear() }) }, stride, q, ns)
        val start = first
        if (start == null) {
            first = held()
            // The guide shows the way from here. It starts over once the lens is known.
            publish(guide.step(q, ns))
            return
        }
        val (last, lastNs) = previous ?: (start.at to start.ns)
        val speed = if (ns > lastNs) q.angleTo(last) / ((ns - lastNs) / 1e9) else 0.0
        previous = q to ns
        val from = moving
        if (from == null) {
            if (q.angleTo(start.at) >= 3) {
                moving = held()
                movingSpeed = speed
            }
            return
        }
        val turned = q.angleTo(start.at)
        if (turned < GIVE_UP_DEGREES) {
            if (q.angleTo(from.at) < (claimed.horizontalFov * 0.2).coerceIn(5.0, 10.0)) return
            if (speed > PanoramaGuide.MAX_MEASURE_SPEED || abs(speed - movingSpeed) > maxOf(speed, movingSpeed) * 0.35) return
            if (stride == start.stride) {
                val turn = (from.at.inverse * q).toMatrix()
                val scale = NativePano.measure(from.pixels, pixels, lens.width, lens.height, stride, lens.focalPx.toFloat(), turn).toDouble()
                // The stitcher evens out a few percent by itself, and does so more exactly than one pair of frames can.
                if (abs(scale - 1) > 0.05) {
                    lens = lens.copy(focalPx = lens.focalPx * scale)
                    onMeasured(scale)
                }
                if (speed > PanoramaGuide.STILL_SPEED) lateNs = late(start, pixels, stride, ns)
            }
        }
        moving = null
        begin(start)
    }

    private fun late(start: Held, pixels: ByteBuffer, stride: Int, ns: Long): Long {
        val delays = (-4..60).mapNotNull { i -> orientationAt(ns - i * 15_000_000L)?.let { i * 15_000_000L to it } }
        val scores = FloatArray(delays.size)
        val turns = FloatArray(delays.size * 9)
        delays.forEachIndexed { i, (_, q) -> (start.at.inverse * q).toMatrix().copyInto(turns, i * 9) }
        if (!NativePano.compare(start.pixels, pixels, lens.width, lens.height, stride, lens.focalPx.toFloat(), turns, scores)) return 0
        val best = scores.indices.maxByOrNull { scores[it] } ?: return 0
        val now = delays.indexOfFirst { it.first == 0L }.let { if (it < 0) -1f else scores[it] }
        Log.i("DECAM", "the picture is ${delays[best].first / 1_000_000} ms late, likeness $now to ${scores[best]}")
        return if (scores[best] > 0.6f && scores[best] > now + 0.02f) delays[best].first else 0
    }

    private fun begin(start: Held) {
        guide = PanoramaGuide(kind, lens, sweepLimit)
        state = PanoramaState(kind, lens = lens)
        publish(guide.step(start.at, start.ns))
        add(start.pixels, start.stride, start.at, 1f)
        first = null
        picking = true
    }

    private fun add(pixels: ByteBuffer, stride: Int, q: Quat, quality: Float) {
        val began = SystemClock.elapsedRealtime()
        if (pano == 0L) {
            folder.deleteRecursively()
            folder.mkdirs()
            crop = PanoramaCanvas.plan(kind, lens, ROUGH_PIXELS, Orientation.view(q).pitch)
            canvas = canvas(crop)
            pano = canvas?.let { NativePano.create(it, crop.top) } ?: 0
            if (pano == 0L) return end()
        }
        // Out of room. What there is still makes a picture.
        if (!keep(pixels, stride, state.shots)) return end()
        val turned = Quat.axis(guide.heading!!, 0.0, 0.0, 1.0) * q
        // The files and the frames the stitcher knows are counted alike, so one it refuses must not count.
        if (!NativePano.add(pano, pixels, lens.width, lens.height, stride, lens.focalPx.toFloat(), turned.toMatrix(), quality, report)) return
        corrections += report.toList()
        workMs += SystemClock.elapsedRealtime() - began
        // Only this thread is at work here. The one that draws waits until the frame is dealt with.
        state = state.copy(shots = state.shots + 1, correction = report[0], preview = preview() ?: state.preview, crop = crop)
        onProgress(state)
        if (state.hint == PanoramaHint.DONE) end()
    }

    private fun canvas(crop: SphereCrop): Bitmap? = try {
        Bitmap.createBitmap(crop.fullWidth, crop.height, Bitmap.Config.ARGB_8888)
    } catch (e: OutOfMemoryError) {
        null
    }

    private fun file(index: Int) = File(folder, "$index.jpg")

    private fun keep(pixels: ByteBuffer, stride: Int, index: Int): Boolean {
        val bitmap = page?.takeIf { it.width == stride / 4 } ?: Bitmap.createBitmap(stride / 4, lens.height, Bitmap.Config.ARGB_8888).also { page = it }
        var source = pixels.duplicate().apply { clear() }
        if (source.capacity() < stride * lens.height) {
            // The last row may come without its padding.
            source = ByteBuffer.allocateDirect(stride * lens.height).put(source).apply { clear() }
        }
        bitmap.copyPixelsFromBuffer(source)
        return runCatching { file(index).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) } }.getOrDefault(false)
    }

    private fun preview(): Bitmap? {
        val now = SystemClock.elapsedRealtime()
        if (now - previewMs < PREVIEW_MS) return null
        previewMs = now
        val width = 480
        return Bitmap.createBitmap(width, (width.toLong() * crop.height / crop.fullWidth).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            .also { NativePano.read(pano, it, 0, 0, crop.fullWidth, crop.height) }
    }

    fun finish(): FinishedPanorama? {
        var result: FinishedPanorama? = null
        tap.close {
            onProgress(state.copy(finishing = true, progress = 0f))
            // Stopped after a single frame. That is still a picture.
            first?.takeIf { pano == 0L }?.let(::begin)
            if (pano != 0L) {
                result = runCatching { cut(join()) }.onFailure { Log.w("DECAM", "the panorama could not be joined", it) }.getOrNull()
                if (pano != 0L) NativePano.destroy(pano)
                pano = 0
            }
            folder.deleteRecursively()
            Log.i("DECAM", "panorama of ${state.shots} photos, ${workMs / state.shots.coerceAtLeast(1)} ms each")
        }
        return result
    }

    /** Lines everything up and draws it again at full size, or as large as memory allows. */
    private fun join(): Bitmap {
        val began = SystemClock.elapsedRealtime()
        val pitch = 90 - (crop.top + crop.height / 2.0) / crop.fullHeight * 180
        for (part in longArrayOf(1, 2, 4)) {
            val size = PanoramaCanvas.plan(kind, lens, maxPixels / part, pitch)
            val full = canvas(size) ?: continue
            val scale = NativePano.settle(pano, full, size.top)
            if (scale == 0f) continue
            canvas?.recycle()
            canvas = full
            crop = size
            val settled = SystemClock.elapsedRealtime()
            val options = BitmapFactory.Options().apply { inMutable = true }
            for (i in 0 until state.shots) {
                val photo = BitmapFactory.decodeFile(file(i).path, options) ?: continue
                options.inBitmap = photo
                NativePano.redraw(pano, i, photo)
                onProgress(state.copy(finishing = true, progress = (i + 1f) / state.shots, preview = preview() ?: state.preview, crop = crop))
            }
            Log.i("DECAM", "lined up in ${settled - began} ms, drawn in ${SystemClock.elapsedRealtime() - settled} ms, lens $scale")
            return full
        }
        return canvas!!
    }

    /** A sphere is saved whole. A sweep loses its empty and ragged edges. */
    private fun cut(whole: Bitmap): FinishedPanorama? {
        val b = IntArray(5)
        val known = NativePano.bounds(pano, b)
        NativePano.destroy(pano)
        pano = 0
        if (!known) return null
        if (kind == PanoramaKind.SPHERE || b[3] < 32) return FinishedPanorama(whole, crop)
        val part = SphereCrop(crop.fullWidth, b[0], crop.top + b[2], b[1], b[3])
        val bitmap = Bitmap.createBitmap(part.width, part.height, Bitmap.Config.ARGB_8888)
        val out = Canvas(bitmap)
        out.drawBitmap(whole, -b[0].toFloat(), -b[2].toFloat(), null)
        out.drawBitmap(whole, (crop.fullWidth - b[0]).toFloat(), -b[2].toFloat(), null) // What lies past the seam.
        whole.recycle()
        // A picture that crosses the back of the sphere would need two crop areas. Turning the sphere avoids that.
        return FinishedPanorama(bitmap, if (part.left + part.width > part.fullWidth) part.copy(left = 0) else part)
    }

    private companion object {
        /** After this much turning the first two frames no longer overlap enough to compare. */
        const val GIVE_UP_DEGREES = 25.0
        const val PREVIEW_MS = 300L

        /** Enough for the small map and for placing each frame. */
        const val ROUGH_PIXELS = 2_000_000L
    }
}
