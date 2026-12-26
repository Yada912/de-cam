package io.github.yada912.decam.engine.capture

import android.graphics.Bitmap
import io.github.yada912.decam.core.capture.LongExposureLook
import io.github.yada912.decam.core.capture.LongExposurePlan
import io.github.yada912.decam.engine.gl.RenderEngine
import kotlin.math.pow

data class LongExposureState(
    val elapsedSeconds: Double,
    val totalSeconds: Double,
    val frames: Int,
    /** Share of the time in which light was really gathered, 0..1. The rest fell between frames. */
    val coverage: Double,
    val preview: Bitmap? = null,
    val finishing: Boolean = false,
)

/** Adds up the light of many frames. [onProgress] and [onDue] are called on a worker thread. */
internal class LongExposure(
    render: RenderEngine,
    private val width: Int,
    private val height: Int,
    private val look: LongExposureLook,
    private val plan: LongExposurePlan,
    private val exposureNs: () -> Long,
    private val onProgress: (LongExposureState) -> Unit,
    private val onDue: () -> Unit,
) {
    private val stack = NativeStack.create(width, height, look == LongExposureLook.TRAILS)
    private var startNs = Long.MIN_VALUE
    private var lastNs = Long.MIN_VALUE
    private var lastPreviewNs = 0L
    private var gatheredNs = 0L
    private var frames = 0
    private var due = false
    private var preview: Bitmap? = null

    init {
        check(stack != 0L) { "Not enough memory for a ${width}x$height exposure" }
    }

    private val tap = FrameTap(render, width, height, { lastNs == Long.MIN_VALUE || it - lastNs >= plan.minIntervalNs }) { image ->
        val ns = image.timestamp
        val plane = image.planes[0]
        if (due || !NativeStack.add(stack, plane.buffer, plane.rowStride)) return@FrameTap
        if (startNs == Long.MIN_VALUE) startNs = ns
        gatheredNs += if (lastNs == Long.MIN_VALUE) exposureNs() else minOf(exposureNs(), ns - lastNs)
        lastNs = ns
        frames++
        if (ns - lastPreviewNs > 500_000_000L) {
            lastPreviewNs = ns
            preview = Bitmap.createBitmap(PREVIEW, PREVIEW * height / width, Bitmap.Config.ARGB_8888).also { NativeStack.resolve(stack, it, gain(0f)) }
        }
        onProgress(state())
        // The last frame ends one exposure after it began.
        if (ns - startNs + exposureNs() >= plan.totalNs) {
            due = true
            onDue()
        }
    }

    private fun state(finishing: Boolean = false): LongExposureState {
        val elapsed = if (startNs == Long.MIN_VALUE) 0L else lastNs - startNs + exposureNs()
        return LongExposureState(elapsed / 1e9, plan.totalNs / 1e9, frames, (gatheredNs.toDouble() / elapsed.coerceAtLeast(1)).coerceAtMost(1.0), preview, finishing)
    }

    /** 0 lets the native side brighten by itself, which only the night look wants. */
    private fun gain(ev: Float) = if (look == LongExposureLook.NIGHT) (if (ev == 0f) 0f else 2f.pow(ev)) else 2f.pow(ev)

    /** The finished picture, upright for the phone's natural position, or null when no frame arrived. */
    fun finish(ev: Float): Bitmap? {
        var result: Bitmap? = null
        tap.close {
            onProgress(state(finishing = true))
            if (frames > 0) {
                result = runCatching { Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888) }.getOrNull()
                    ?.takeIf { NativeStack.resolve(stack, it, gain(ev)) }
            }
            NativeStack.destroy(stack)
        }
        return result
    }

    private companion object {
        const val PREVIEW = 540
    }
}
