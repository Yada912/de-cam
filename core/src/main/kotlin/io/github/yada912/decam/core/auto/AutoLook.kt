package io.github.yada912.decam.core.auto

import kotlin.math.abs

/**
 * What the automatic mode still corrects after the camera: a colour cast, and shadows that went dark because
 * the highlights were protected. The shader does the same maths, so the photo matches the viewfinder.
 */
data class AutoLook(val red: Float = 1f, val blue: Float = 1f, val lift: Float = 0f) {
    val changesNothing: Boolean get() = abs(red - 1) < 0.004f && abs(blue - 1) < 0.004f && lift < 0.01f

    fun apply(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        // White that is burnt out carries no colour to correct. Tinting it would show.
        val top = maxOf(r, g, b)
        val t = ((top - 0.85f) / 0.15f).coerceIn(0f, 1f)
        val keep = 1 - t * t * (3 - 2 * t)
        val red2 = r * (1 + (red - 1) * keep)
        val blue2 = b * (1 + (blue - 1) * keep)
        val before = luma(r, g, b)
        val after = luma(red2, g, blue2).coerceAtLeast(1e-4f)
        val dark = 1 - before.coerceIn(0f, 1f)
        val k = before / after * (1 + 2 * lift * dark * dark * dark * dark)
        return Triple((red2 * k).coerceIn(0f, 1f), (g * k).coerceIn(0f, 1f), (blue2 * k).coerceIn(0f, 1f))
    }

    private fun luma(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b
}
