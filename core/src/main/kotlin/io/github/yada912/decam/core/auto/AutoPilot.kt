package io.github.yada912.decam.core.auto

import io.github.yada912.decam.core.exposure.IntBounds
import io.github.yada912.decam.core.exposure.LongBounds
import io.github.yada912.decam.core.exposure.NANOS_PER_SECOND
import kotlin.math.abs
import kotlin.math.log2
import kotlin.math.roundToInt

enum class Scene(val label: String) {
    STANDARD("Auto"), PORTRAIT("Portrait"), BACKLIGHT("Backlight"), NIGHT("Night"), MOTION("Motion"), TEXT("Text"), CLOSE_UP("Close-up")
}

/** One look at the scene, with what the camera reported for the same moment. */
data class SceneReading(
    val stats: SceneStats,
    /** The camera's own exposure is not searching any more. */
    val settled: Boolean = true,
    val iso: Int? = null,
    val exposureNs: Long? = null,
    val aperture: Float? = null,
    val focusDiopters: Float? = null,
    val faces: Boolean = false,
    /** Share of the picture that is covered by writing. */
    val text: Float = 0f,
)

data class AutoState(
    val scene: Scene = Scene.STANDARD,
    /** Stops of light to add to the camera's own choice. */
    val ev: Float = 0f,
    val look: AutoLook = AutoLook(),
    /** Something moves, so short exposures matter more than clean shadows. */
    val moving: Boolean = false,
)

/**
 * The automatic mode of a camera. The phone measures light; this decides what the light is for.
 *
 * It looks at the picture that comes out and corrects in small steps, so it needs to know nothing about the
 * phone's own rules. A phone that already does well is left alone.
 */
class AutoPilot {
    var state = AutoState()
        private set

    private var candidate = Scene.STANDARD
    private var votes = 0
    private var steppedMs = Long.MIN_VALUE / 2
    /** What the picture looked like where a step up had burnt it out. */
    private var ceilingAt: Float? = null
    private var steppedUp = false

    fun reset() {
        state = AutoState()
        candidate = Scene.STANDARD
        votes = 0
        ceilingAt = null
        steppedUp = false
    }

    /** [paceMs] is the least time between two steps. A recording wants it slow. */
    fun update(r: SceneReading, nowMs: Long, paceMs: Long = 500): AutoState {
        val light = light(r)
        val seen = classify(r, light)
        if (seen == candidate) votes++ else {
            candidate = seen
            votes = 1
        }
        val scene = if (votes >= SURE) candidate else state.scene
        if (scene != state.scene) ceilingAt = null
        var ev = state.ev
        if (r.settled && nowMs - steppedMs >= paceMs) {
            val step = step(r.stats, scene, r.faces, ev)
            if (step != 0f) {
                ev = ((ev + step) * 3).roundToInt() / 3f
                steppedMs = nowMs
            }
        }
        val s = state.look
        val wanted = look(r, scene, light)
        fun ease(from: Float, to: Float) = if (abs(to - from) < 0.002f) to else from + (to - from) * 0.25f
        state = AutoState(scene, ev, AutoLook(ease(s.red, wanted.red), ease(s.blue, wanted.blue), ease(s.lift, wanted.lift)), scene == Scene.MOTION)
        return state
    }

    /** How bright the scene itself is, as an exposure value for ISO 100. A lit room is near 6, daylight near 13. */
    private fun light(r: SceneReading): Float? {
        val iso = r.iso?.takeIf { it > 0 } ?: return null
        val ns = r.exposureNs?.takeIf { it > 0 } ?: return null
        val f = r.aperture?.takeIf { it > 0 } ?: 1.8f
        return log2(f * f * NANOS_PER_SECOND / ns) - log2(iso / 100f) + state.ev
    }

    private fun classify(r: SceneReading, light: Float?): Scene {
        val s = r.stats
        // Leaving a scene takes more than entering it, so that the choice does not flicker.
        fun edge(scene: Scene, enter: Float, stay: Float) = if (state.scene == scene) stay else enter
        return when {
            r.text >= edge(Scene.TEXT, 0.12f, 0.07f) -> Scene.TEXT
            light != null && light < edge(Scene.NIGHT, 3.5f, 4.2f) -> Scene.NIGHT
            r.faces -> Scene.PORTRAIT
            (s.motion ?: 0f) >= edge(Scene.MOTION, 0.09f, 0.05f) -> Scene.MOTION
            s.peak >= 0.9f && s.median < edge(Scene.BACKLIGHT, 0.32f, 0.42f) && (s.clipped > 0.03f || state.ev < 0) -> Scene.BACKLIGHT
            (r.focusDiopters ?: 0f) >= edge(Scene.CLOSE_UP, 6f, 5f) -> Scene.CLOSE_UP
            else -> Scene.STANDARD
        }
    }

    private fun step(s: SceneStats, scene: Scene, faces: Boolean, ev: Float): Float {
        // Lamps at night and the sky behind a person may burn out a little. The subject comes first.
        val allowed = when {
            scene == Scene.NIGHT || faces -> 0.05f
            scene == Scene.BACKLIGHT -> 0.03f
            scene == Scene.TEXT -> 0.01f
            else -> 0.015f
        }
        val lowest = if (faces) -0.67f else -1.67f
        val highest = if (scene == Scene.TEXT) 1.67f else if (scene == Scene.NIGHT) 0f else 0.67f
        if (s.clipped > allowed) {
            if (steppedUp) ceilingAt = s.median
            steppedUp = false
            // Darker than this and there is no subject left to lift.
            if (ev <= lowest + 0.01f || (ev <= 0 && s.median < 0.14f)) return 0f
            return if (s.clipped > allowed * 6) -2 * THIRD else -THIRD
        }
        val known = ceilingAt
        if (known != null && abs(s.median - known) < 0.12f) return 0f
        ceilingAt = null
        // White paper and snow come out grey, because a light meter takes everything for middle grey.
        val bright = if (scene == Scene.TEXT) 0.78f else 0.6f
        val room = s.clipped < allowed / 4 && s.median < bright
        val wants = if (ev < 0) s.peak < 0.97f else s.peak < 0.82f
        if (room && wants && ev < highest - 0.01f) {
            steppedUp = true
            return THIRD
        }
        if (ev > highest + 0.01f) return -THIRD
        return 0f
    }

    private fun look(r: SceneReading, scene: Scene, light: Float?): AutoLook {
        val s = r.stats
        // Warm light at night and on skin is part of the picture, so less of it is taken away.
        // A beige floor that fills the view looks just like a grey one under a lamp. Paper is known to be white.
        val sure = if (scene == Scene.TEXT) 1f else 0.2f + 0.8f * s.variety
        val strength = 0.8f * sure * s.neutral * (if (r.faces) 0.5f else 1f) * (if (light != null && light < 5) 0.6f else 1f)
        fun gain(v: Float) = 1 + ((v - 1) * strength).coerceIn(-MOST_CAST, MOST_CAST)
        // Only where highlights hold the exposure down. A picture that is simply dark is meant to be.
        val held = ramp(s.peak, 0.75f, 0.9f)
        val lift = if (scene == Scene.TEXT) 0f else ((0.38f - s.median) / 0.38f).coerceIn(0f, 1f) * 0.6f * held * (if (scene == Scene.NIGHT) 0.5f else 1f)
        return AutoLook(gain(s.red), gain(s.blue), lift)
    }

    companion object {
        private const val THIRD = 1 / 3f
        private const val SURE = 3
        /** The phone's own white balance is mostly right, so this may only finish its work. */
        private const val MOST_CAST = 0.14f

        /**
         * Shutter and ISO for a photo of something that moves, with the same brightness as [iso] and
         * [exposureNs]. Null means that the phone's own choice is fast enough. Under lamps the time stays a
         * whole pulse of the mains, because anything shorter puts dark bands in the picture.
         */
        fun freeze(iso: Int, exposureNs: Long, isos: IntBounds, times: LongBounds, mainsHz: Int): Pair<Long, Int>? {
            val lamps = iso.toDouble() * exposureNs / NANOS_PER_SECOND > 1.0
            val wanted = if (lamps) NANOS_PER_SECOND / (2 * mainsHz) else NANOS_PER_SECOND / 500
            if (exposureNs <= wanted * 1.3) return null
            val product = iso.toDouble() * exposureNs
            // The top half of the ISO range is mostly noise.
            val most = maxOf(isos.max / 2, iso).coerceAtMost(isos.max)
            val time = maxOf(wanted.toDouble(), product / most).toLong().coerceIn(times.min, times.max)
            if (time >= exposureNs * 0.8) return null
            return time to isos.clamp((product / time).roundToInt())
        }
    }
}
