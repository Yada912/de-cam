package io.github.yada912.decam.core.frame

import kotlin.math.roundToInt

data class FrameRect(val left: Float, val top: Float, val width: Float, val height: Float)

object FrameGeometry {
    /** Largest centred box of [aspect] inside a [width] x [height] picture. Used for guides and crops. */
    fun guide(width: Float, height: Float, aspect: Float): FrameRect {
        val w = if (width / height > aspect) height * aspect else width
        val h = if (width / height > aspect) height else width / aspect
        return FrameRect((width - w) / 2, (height - h) / 2, w, h)
    }

    /** Anamorphic lenses squeeze the picture sideways, so the true shape is wider than the pixels. */
    fun desqueezedAspect(width: Int, height: Int, squeeze: Float): Float = width * squeeze / height

    /**
     * Maps a tap on the upright viewfinder (0..1) to the sensor's own coordinates (0..1).
     * [rotation] is how far the sensor image is turned clockwise to look upright.
     */
    fun viewToSensor(x: Float, y: Float, rotation: Int, mirrored: Boolean): Pair<Float, Float> {
        val vx = if (mirrored) 1 - x else x
        return when (((rotation % 360) + 360) % 360) {
            90 -> y to (1 - vx)
            180 -> (1 - vx) to (1 - y)
            270 -> (1 - y) to vx
            else -> vx to y
        }
    }

    /** The way back from [viewToSensor], for a whole box. */
    fun sensorToView(r: FrameRect, rotation: Int, mirrored: Boolean): FrameRect {
        val turned = ((rotation % 360) + 360) % 360
        val x = r.left + r.width / 2
        val y = r.top + r.height / 2
        val (vx, vy) = when (turned) {
            90 -> (1 - y) to x
            180 -> (1 - x) to (1 - y)
            270 -> y to (1 - x)
            else -> x to y
        }
        val w = if (turned % 180 == 0) r.width else r.height
        val h = if (turned % 180 == 0) r.height else r.width
        return FrameRect((if (mirrored) 1 - vx else vx) - w / 2, vy - h / 2, w, h)
    }

    /**
     * The part of the sensor that a stream shows, 0..1. A stream of another shape loses its edges,
     * and so does [cropZoom], which is digital zoom on phones that zoom by cropping.
     */
    fun streamWindow(width: Int, height: Int, arrayWidth: Int, arrayHeight: Int, cropZoom: Float): FrameRect {
        val wider = width.toFloat() / height / (arrayWidth.toFloat() / arrayHeight)
        val w = minOf(1f, wider) / cropZoom
        val h = minOf(1f, 1 / wider) / cropZoom
        return FrameRect((1 - w) / 2, (1 - h) / 2, w, h)
    }

    /** Square metering box around a sensor point, clamped to the active array. [left, top, right, bottom] */
    fun meteringBox(x: Float, y: Float, arrayWidth: Int, arrayHeight: Int, fraction: Float = 0.1f): IntArray {
        val side = (minOf(arrayWidth, arrayHeight) * fraction).roundToInt().coerceAtLeast(1)
        val left = (x * arrayWidth - side / 2f).roundToInt().coerceIn(0, arrayWidth - side)
        val top = (y * arrayHeight - side / 2f).roundToInt().coerceIn(0, arrayHeight - side)
        return intArrayOf(left, top, left + side, top + side)
    }

    /** How far to turn sensor output so it is upright on a display turned by [displayRotation] degrees. */
    fun sensorToDisplay(sensorOrientation: Int, displayRotation: Int, front: Boolean): Int =
        if (front) (sensorOrientation + displayRotation) % 360 else (sensorOrientation - displayRotation + 360) % 360
}
