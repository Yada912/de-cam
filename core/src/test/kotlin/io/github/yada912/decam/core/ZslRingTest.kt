package io.github.yada912.decam.core

import io.github.yada912.decam.core.zsl.FrameQuality
import io.github.yada912.decam.core.zsl.ZslRing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class ZslRingTest {
    private class Frame {
        val closes = AtomicInteger()
    }

    private val ms = 1_000_000L
    private val made = mutableListOf<Frame>()
    private val ring = ZslRing<Frame>(4) { it.closes.incrementAndGet() }

    private fun frame() = Frame().also { made += it }
    private fun quality(t: Long, sharp: Double? = null, focused: Boolean? = true, moving: Boolean? = false, settled: Boolean? = true) =
        FrameQuality(t, 10 * ms, focused, moving, settled, sharp)

    @Test
    fun `picks the sharpest frame before the press`() {
        for (i in 0..3) {
            ring.offerFrame(i * 33 * ms, frame())
            ring.offerQuality(quality(i * 33 * ms, sharp = if (i == 1) 90.0 else 30.0))
        }
        assertEquals(33 * ms, ring.take(100 * ms)!!.second.timestampNs)
    }

    @Test
    fun `prefers the newest when sharpness is unknown`() {
        for (i in 0..3) {
            ring.offerQuality(quality(i * 33 * ms))
            ring.offerFrame(i * 33 * ms, frame())
        }
        assertEquals(99 * ms, ring.take(100 * ms)!!.second.timestampNs)
    }

    @Test
    fun `late sharpness still counts`() {
        for (i in 0..3) {
            ring.offerFrame(i * 33 * ms, frame())
            ring.offerQuality(quality(i * 33 * ms))
        }
        ring.offerSharpness(33 * ms, 100.0)
        ring.offerSharpness(99 * ms, 10.0)
        assertEquals(33 * ms, ring.take(100 * ms)!!.second.timestampNs)
    }

    @Test
    fun `refuses stale, unsettled, hunting and incomplete frames`() {
        ring.offerFrame(0, frame())
        assertNull("no metadata yet", ring.take(10 * ms))
        ring.offerQuality(quality(0))
        assertNull("too old", ring.take(900 * ms))
        ring.offerFrame(1000 * ms, frame())
        ring.offerQuality(quality(1000 * ms, settled = false))
        assertNull("exposure still moving", ring.take(1001 * ms))
        ring.offerFrame(1033 * ms, frame())
        ring.offerQuality(quality(1033 * ms, focused = false, moving = true))
        assertNull("focus hunting", ring.take(1034 * ms))
    }

    @Test
    fun `every frame is released exactly once under concurrency`() {
        val taken = AtomicInteger()
        val producer = thread {
            repeat(5000) { i ->
                val f = synchronized(made) { frame() }
                ring.offerFrame(i * ms, f)
                ring.offerQuality(quality(i * ms))
            }
        }
        val shooter = thread {
            while (producer.isAlive) ring.take(System.nanoTime() % (5000 * ms))?.let { (f, _) ->
                f.closes.incrementAndGet()
                taken.incrementAndGet()
            }
        }
        producer.join()
        shooter.join()
        assertTrue(ring.bufferedFrames() <= 4)
        ring.close()
        ring.offerFrame(1, frame())
        assertTrue(made.all { it.closes.get() == 1 })
    }
}
