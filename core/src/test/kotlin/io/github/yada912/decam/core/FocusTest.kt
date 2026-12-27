package io.github.yada912.decam.core

import io.github.yada912.decam.core.focus.FaceFollower
import io.github.yada912.decam.core.frame.FrameGeometry
import io.github.yada912.decam.core.frame.FrameRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusTest {
    private fun face(x: Float, y: Float = 0.5f, side: Float = 0.1f) = FrameRect(x - side / 2, y - side / 2, side, side)

    @Test
    fun `stays on one face and lets a much larger one take over`() {
        val f = FaceFollower()
        f.update(listOf(face(0.3f, side = 0.12f), face(0.7f)), 0)
        assertEquals(face(0.3f, side = 0.12f), f.target)
        // The other one is a little larger now. Jumping back and forth would make the picture breathe.
        f.update(listOf(face(0.31f), face(0.7f, side = 0.12f)), 33)
        assertEquals(face(0.31f), f.target)
        f.update(listOf(face(0.31f), face(0.7f, side = 0.2f)), 66)
        assertEquals(face(0.7f, side = 0.2f), f.target)
    }

    @Test
    fun `a chosen face keeps the focus through size and a short absence`() {
        val f = FaceFollower()
        val small = face(0.3f)
        val large = face(0.7f, side = 0.3f)
        f.choose(small, 0)
        f.update(listOf(small, large), 33)
        assertEquals(small, f.target)
        f.update(listOf(large), 500)
        assertEquals(small, f.target)
        f.update(listOf(small, large), 900)
        f.update(listOf(large), 1_950)
        assertEquals(large, f.target)
    }

    @Test
    fun `the camera hears only about real moves, and at most five times a second`() {
        val f = FaceFollower()
        assertTrue(f.update(listOf(face(0.5f)), 0))
        assertFalse("a tremble", f.update(listOf(face(0.505f)), 400))
        var told = 0
        for (i in 1..30) if (f.update(listOf(face(0.5f + i * 0.01f)), 400L + i * 33)) told++
        assertTrue("told $told times", told in 3..5)
    }

    @Test
    fun `focus goes back to the whole picture when the face is gone`() {
        val f = FaceFollower()
        f.update(listOf(face(0.5f)), 0)
        assertFalse(f.update(emptyList(), 500))
        assertTrue(f.update(emptyList(), 1_100))
        assertNull(f.target)
        assertNull(f.region)
    }

    @Test
    fun `boxes find their way from the sensor to the screen and back`() {
        for (rotation in listOf(0, 90, 180, 270)) for (mirrored in listOf(false, true)) {
            val (sx, sy) = FrameGeometry.viewToSensor(0.2f, 0.7f, rotation, mirrored)
            val r = FrameGeometry.sensorToView(FrameRect(sx - 0.05f, sy - 0.1f, 0.1f, 0.2f), rotation, mirrored)
            assertEquals("$rotation $mirrored", 0.2f, r.left + r.width / 2, 1e-5f)
            assertEquals("$rotation $mirrored", 0.7f, r.top + r.height / 2, 1e-5f)
            assertEquals(if (rotation % 180 == 0) 0.1f else 0.2f, r.width, 1e-5f)
        }
    }

    @Test
    fun `video and digital zoom show only part of the sensor`() {
        // 16:9 out of a 4:3 sensor loses a band above and below.
        val video = FrameGeometry.streamWindow(1920, 1080, 4000, 3000, 1f)
        assertEquals(1f, video.width, 1e-5f)
        assertEquals(0.75f, video.height, 1e-5f)
        assertEquals(0.125f, video.top, 1e-5f)
        val zoomed = FrameGeometry.streamWindow(4000, 3000, 4000, 3000, 2f)
        assertEquals(FrameRect(0.25f, 0.25f, 0.5f, 0.5f), zoomed)
    }
}
