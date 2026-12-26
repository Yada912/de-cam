package io.github.yada912.decam.core.style

import io.github.yada912.decam.core.color.CubeLut
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.pow

/**
 * A look, set the way a finger moves on a pad: [color] left to right, [tone] bottom to top.
 * All values run from -1 to 1, except [intensity] and [grain], which run from 0 to 1.
 */
@Serializable
data class PhotoStyle(
    val name: String = "Standard",
    val tone: Float = 0f,
    val color: Float = 0f,
    val warmth: Float = 0f,
    val intensity: Float = 1f,
    val grain: Float = 0f,
) {
    val isNeutral: Boolean get() = !changesColor && grain == 0f
    val changesColor: Boolean get() = intensity > 0f && (tone != 0f || color != 0f || warmth != 0f)

    /** The shader does the same maths, so a saved photo matches the viewfinder. Values are 0..1. */
    fun apply(r: Float, g: Float, b: Float): Triple<Float, Float, Float> {
        val y = luma(r, g, b)
        val curved = if (tone < 0) mix(y, y * y * (3 - 2 * y) * 0.92f, -tone) else mix(y, 1 - (1 - y).coerceAtLeast(0f).pow(1.5f), tone)
        val k = curved / max(y, 1e-4f)
        val saturation = if (color < 0) 1 + color else 1 + 0.6f * color
        // Skin sits in a narrow band of hue. Inside it colour is held back, but black and white must stay clean.
        val cb = b - y
        val cr = r - y
        val skin = smoothstep(0.02f, 0.08f, cr) * smoothstep(0.02f, 0.08f, -cb) * (1 - smoothstep(0.30f, 0.45f, cr))
        val held = 1 - 0.6f * skin * (1 + color.coerceAtMost(0f))
        val warm = warmth * 0.09f * (1 - curved)
        fun channel(v: Float, shift: Float): Float {
            val toned = v * k
            val colored = curved + (toned - curved) * mix(1f, saturation, held) + shift * held
            return mix(v, colored, intensity).coerceIn(0f, 1f)
        }
        return Triple(channel(r, warm), channel(g, 0f), channel(b, -warm))
    }

    /** Null when there is no colour to change. Grain is not a colour and cannot be in a table. */
    fun toLut(size: Int = 33): CubeLut? = if (changesColor) CubeLut.generate(size, name, ::apply) else null

    companion object {
        val PRESETS = listOf(
            PhotoStyle(),
            PhotoStyle("Vivid", tone = -0.15f, color = 0.6f),
            PhotoStyle("Warm", tone = 0.1f, color = 0.1f, warmth = 0.7f),
            PhotoStyle("Cool", color = -0.05f, warmth = -0.7f),
            PhotoStyle("Dramatic", tone = -0.7f, color = -0.15f),
            PhotoStyle("Bright", tone = 0.55f, color = 0.1f),
            PhotoStyle("Quiet", tone = 0.2f, color = -0.45f),
            PhotoStyle("Film", tone = -0.25f, color = -0.15f, warmth = 0.35f, grain = 0.45f),
            PhotoStyle("Mono", color = -1f),
            PhotoStyle("Stark mono", tone = -0.8f, color = -1f, grain = 0.3f),
        )

        private fun luma(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b
        private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        private fun smoothstep(a: Float, b: Float, v: Float): Float {
            val t = ((v - a) / (b - a)).coerceIn(0f, 1f)
            return t * t * (3 - 2 * t)
        }
    }
}
