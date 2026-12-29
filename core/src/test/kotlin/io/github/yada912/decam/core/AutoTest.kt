package io.github.yada912.decam.core

import io.github.yada912.decam.core.auto.AutoLook
import io.github.yada912.decam.core.auto.AutoPilot
import io.github.yada912.decam.core.auto.AutoState
import io.github.yada912.decam.core.auto.Scene
import io.github.yada912.decam.core.auto.SceneMeter
import io.github.yada912.decam.core.auto.SceneReading
import io.github.yada912.decam.core.exposure.IntBounds
import io.github.yada912.decam.core.exposure.LongBounds
import kotlin.math.pow
import kotlin.random.Random
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/** A made-up camera with a light meter that wants middle grey, as real ones do, in front of made-up scenes. */
class AutoTest {
    private val w = SceneMeter.WIDTH
    private val h = SceneMeter.HEIGHT

    /** Light in the scene per pixel, as red, green and blue. */
    private fun interface World { fun at(x: Int, y: Int): Triple<Double, Double, Double> }

    private fun grey(v: Double) = Triple(v, v, v)

    private fun shoot(world: World, ev: Float, cast: Triple<Double, Double, Double> = Triple(1.0, 1.0, 1.0), shift: Int = 0): ByteArray {
        var sum = 0.0
        for (y in 0 until h) for (x in 0 until w) sum += world.at(x, y).second
        val gain = 0.18 / (sum / (w * h)) * 2.0.pow(ev.toDouble())
        val random = Random(1)
        val out = ByteArray(w * h * 4)
        for (y in 0 until h) for (x in 0 until w) {
            val (r, g, b) = world.at((x + shift) % w, y)
            fun code(v: Double) = ((v * gain).coerceIn(0.0, 1.0).pow(1 / 2.2) * 255 + random.nextDouble(-2.0, 2.0)).toInt().coerceIn(0, 255).toByte()
            val i = (y * w + x) * 4
            out[i] = code(r * cast.first)
            out[i + 1] = code(g * cast.second)
            out[i + 2] = code(b * cast.third)
        }
        return out
    }

    private fun run(
        world: World, seconds: Int = 12, cast: Triple<Double, Double, Double> = Triple(1.0, 1.0, 1.0), reading: (SceneReading) -> SceneReading = { it },
    ): List<Pair<AutoState, SceneReading>> {
        val pilot = AutoPilot()
        val meter = SceneMeter(w, h)
        return (0 until seconds * 4).map { i ->
            val r = reading(SceneReading(meter.measure(shoot(world, pilot.state.ev, cast)), iso = 100, exposureNs = 5_000_000))
            pilot.update(r, i * 250L) to r
        }
    }

    private val ordinary = World { x, y -> grey(0.05 + 0.5 * ((x * 7 + y * 13) % 97) / 97.0) }
    private val window = World { x, y -> if (x in 60..80 && y in 10..40) grey(3.0) else grey(0.08 + 0.1 * ((x + y) % 11) / 11) }

    @Test
    fun aPhoneThatDoesWellIsLeftAlone() {
        val (state, r) = run(ordinary).last()
        assertEquals(Scene.STANDARD, state.scene)
        assertTrue("$state", state.ev in -0.4f..0.7f)
        assertTrue(r.stats.clipped < 0.015f)
        assertTrue("$state", state.look.lift < 0.1f && kotlin.math.abs(state.look.red - 1) < 0.02f)
    }

    @Test
    fun aBrightWindowKeepsItsDetailAndTheRoomIsLifted() {
        val all = run(window)
        val (state, r) = all.last()
        assertTrue(all.first().second.stats.clipped > 0.04f)
        assertEquals(Scene.BACKLIGHT, state.scene)
        assertTrue("$state", state.ev <= -0.6f)
        assertTrue("$state", state.look.lift > 0.15f)
        assertTrue(r.stats.clipped <= all.first().second.stats.clipped)
    }

    @Test
    fun whitePaperComesOutWhite() {
        val page = World { x, y -> grey(if (y % 8 < 2 && x % 5 < 3) 0.05 else 0.9) }
        val all = run(page) { it.copy(text = 0.5f) }
        assertTrue(all.first().second.stats.peak < 0.75f)
        val (state, r) = all.last()
        assertEquals(Scene.TEXT, state.scene)
        assertTrue("$state ${r.stats}", r.stats.peak > 0.75f && r.stats.clipped < 0.01f)
    }

    @Test
    fun itComesToRest() {
        for (world in listOf(ordinary, window)) {
            val late = run(world, 30).takeLast(40).map { it.first.ev }.distinct()
            assertEquals("$late", 1, late.size)
        }
    }

    @Test
    fun aColourCastOnGreyThingsIsTakenAway() {
        // Green and yellow, as from a cheap lamp.
        val (state, r) = run(ordinary, cast = Triple(0.95, 1.0, 0.74)).last()
        assertTrue("${r.stats}", r.stats.neutral > 0.8f)
        assertTrue("$state", state.look.blue > 1.06f)
        val (red, green, blue) = state.look.apply(0.5f * 0.95f.pow(1 / 2.2f), 0.5f, 0.5f * 0.74f.pow(1 / 2.2f))
        val left = kotlin.math.abs(red - green) + kotlin.math.abs(blue - green)
        val was = 0.5f * (1 - 0.95f.pow(1 / 2.2f)) + 0.5f * (1 - 0.74f.pow(1 / 2.2f))
        assertTrue("$left of $was left", left < was * 0.45f)
    }

    @Test
    fun aWoodenRoomAndALawnKeepTheirColour() {
        val wood = World { x, y -> (0.6 + 0.4 * ((x * 3 + y * 5) % 17) / 17).let { Triple(0.45 * it, 0.24 * it, 0.12 * it) } }
        val lawn = World { x, y -> (0.4 + 0.6 * ((x * 3 + y * 5) % 17) / 17).let { Triple(0.12 * it, 0.3 * it, 0.05 * it) } }
        for (world in listOf(wood, lawn)) {
            val look = run(world).last().first.look
            assertTrue("$look", kotlin.math.abs(look.red - 1) < 0.02f && kotlin.math.abs(look.blue - 1) < 0.02f)
        }
    }

    /** Nothing in the picture says whether the light or the floor is beige. The phone's own guess stands. */
    @Test
    fun aFloorThatFillsThePictureKeepsItsColour() {
        val floor = World { x, y -> (0.2 + 0.1 * ((x * 5 + y * 3) % 23) / 23).let { Triple(it * 1.28, it, it * 0.64) } }
        val look = run(floor).last().first.look
        assertTrue("$look", look.red > 0.96f && look.blue < 1.045f)
    }

    @Test
    fun movementIsSeenAndAChangeOfExposureIsNot() {
        val big = World { x, y -> grey(if ((x / 16 + y / 16) % 2 == 0) 0.1 else 0.5) }
        val meter = SceneMeter(w, h)
        assertNull(meter.measure(shoot(big, 0f)).motion)
        val brighter = meter.measure(shoot(big, -0.33f)).motion!!
        val moved = meter.measure(shoot(big, -0.33f, shift = 6)).motion!!
        assertTrue("$brighter $moved", brighter < 0.05f && moved > 0.09f)
    }

    @Test
    fun oneOddLookChangesNothing() {
        val pilot = AutoPilot()
        val stats = SceneMeter(w, h).measure(shoot(ordinary, 0f))
        repeat(6) { pilot.update(SceneReading(stats), it * 250L) }
        pilot.update(SceneReading(stats, faces = true), 1_500)
        assertEquals(Scene.STANDARD, pilot.state.scene)
        repeat(3) { pilot.update(SceneReading(stats, faces = true), 1_750L + it * 250) }
        assertEquals(Scene.PORTRAIT, pilot.state.scene)
        repeat(3) { pilot.update(SceneReading(stats, iso = 3200, exposureNs = 66_000_000, aperture = 1.8f), 3_000L + it * 250) }
        assertEquals(Scene.NIGHT, pilot.state.scene)
    }

    @Test
    fun movingThingsGetAShorterTimeAndTheSameLight() {
        val isos = IntBounds(100, 6400)
        val times = LongBounds(100_000, 500_000_000)
        // Shade outside: 1/60 at ISO 50 becomes 1/500.
        val (t, iso) = AutoPilot.freeze(50, 16_666_667, IntBounds(50, 6400), times, 50)!!
        assertEquals(2_000_000L, t)
        assertEquals(50 * 16_666_667.0, iso.toDouble() * t, 50 * 16_666_667.0 * 0.01)
        // Under lamps it stops at one pulse of the mains.
        assertEquals(10_000_000L, AutoPilot.freeze(400, 33_333_333, isos, times, 50)!!.first)
        // Too dark for that: as short as a sensible ISO allows, or not at all.
        assertTrue(AutoPilot.freeze(1600, 33_333_333, isos, times, 50)!!.second <= 3200)
        assertNull(AutoPilot.freeze(3200, 33_333_333, isos, times, 50))
        assertNull(AutoPilot.freeze(100, 1_000_000, isos, times, 50))
    }

    @Test
    fun theLookKeepsWhiteWhiteAndNeverTurnsTonesAround() {
        val look = AutoLook(1.1f, 0.9f, 0.6f)
        val (r, g, b) = look.apply(1f, 1f, 1f)
        assertEquals(1f, r, 0.002f)
        assertEquals(1f, g, 0.002f)
        assertEquals(1f, b, 0.002f)
        val curve = (0..255).map { AutoLook(lift = 0.6f).apply(it / 255f, it / 255f, it / 255f).second }
        assertTrue(curve.zipWithNext().all { (a, z) -> z >= a })
        assertTrue(curve[40] > 40 / 255f * 1.4f)
    }
}
