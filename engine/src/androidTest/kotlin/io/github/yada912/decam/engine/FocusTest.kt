package io.github.yada912.decam.engine

import android.Manifest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import io.github.yada912.decam.core.capability.Facing
import io.github.yada912.decam.core.capability.Feature
import io.github.yada912.decam.core.frame.FrameRect
import io.github.yada912.decam.engine.camera.CameraState
import io.github.yada912.decam.engine.camera.FocusControl
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** A test plays the face detector, because no face is in front of the camera. The camera's answers are real. */
@RunWith(AndroidJUnit4::class)
class FocusTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.CAMERA)

    private val system = DeCamSystem(InstrumentationRegistry.getInstrumentation().targetContext).also { it.productLookup = false }

    @Volatile
    private var region: MeteringRectangle? = null

    @Volatile
    private var boxes = emptyList<FrameRect>()

    @After
    fun close() = runBlocking { system.release() }

    private suspend fun start() {
        // On the emulator only the front camera finds faces.
        val lens = listOf(Facing.BACK, Facing.FRONT).flatMap(system::lenses).filter { it.zoomRatio == 1f }
            .let { all -> all.firstOrNull { l -> system.report.cameras.any { it.id == l.cameraId && it.findsFaces } } ?: all.first() }
        system.start(lens)
        withTimeout(15_000) { system.cameraState.first { it is CameraState.Running && it.openToFirstFrameMs != null } }
        val state = system.features.value.getValue(Feature.FACE_FOCUS)
        Log.i("DECAM_TEST", "faces $state")
        assumeTrue(state.usable)
    }

    private fun playFaces() {
        system.camera.faceSource = { result: CaptureResult ->
            region = result.get(CaptureResult.CONTROL_AF_REGIONS)?.firstOrNull { it.meteringWeight > 0 }
            boxes
        }
    }

    @Test
    fun theLensStaysWithAMovingFace() = runBlocking {
        start()
        playFaces()
        val c = system.caps!!
        // Down on the upright view runs along the long side of a sensor that is turned on its side.
        boxes = listOf(FrameRect(0.4f, 0.1f, 0.2f, 0.15f))
        delay(1_200)
        val high = region!!
        boxes = listOf(FrameRect(0.4f, 0.75f, 0.2f, 0.15f))
        delay(1_200)
        val low = region!!
        Log.i("DECAM_TEST", "face regions $high then $low on ${c.activeArray}")
        val width = c.activeArray!!.width
        val expected = if (c.sensorOrientation == 270) 0.825 to 0.175 else 0.175 to 0.825
        assumeTrue(c.sensorOrientation % 180 == 90)
        assertEquals(expected.first * width, high.x + high.width / 2.0, width * 0.03)
        assertEquals(expected.second * width, low.x + low.width / 2.0, width * 0.03)
        assertEquals(boxes.single(), system.faces.value.followed)
        boxes = emptyList()
        withTimeout(4_000) { system.faces.first { it.followed == null } }
        delay(500)
        // Untouched, the camera reports nothing or the whole picture.
        assertTrue("$region", region.let { it == null || it.width * it.height > c.activeArray!!.pixels / 2 })
    }

    @Test
    fun aTapOnAFaceFollowsItAndATapElsewhereHoldsForAMoment() = runBlocking {
        start()
        playFaces()
        val small = FrameRect(0.1f, 0.1f, 0.1f, 0.08f)
        boxes = listOf(small, FrameRect(0.5f, 0.5f, 0.4f, 0.3f))
        withTimeout(3_000) { system.faces.first { it.boxes.size == 2 } }
        system.focusAt(0.15f, 0.14f)
        delay(600)
        assertEquals(small, system.faces.value.followed)
        assertEquals(FocusControl.Continuous, system.camera.controls.value.focus)

        system.tapFocusSeconds = 2
        system.focusAt(0.15f, 0.8f)
        delay(700)
        assertTrue("${system.camera.controls.value.focus}", system.camera.controls.value.focus is FocusControl.Point)
        assertNull("a point beats faces", system.faces.value.followed)
        withTimeout(3_000) { system.camera.controls.first { it.focus == FocusControl.Continuous } }
        withTimeout(3_000) { system.faces.first { it.followed != null } }
        Unit
    }

    @Test
    fun aLockedPointHoldsFocusAndBrightness() = runBlocking {
        start()
        system.tapFocusSeconds = 1
        system.focusAt(0.6f, 0.4f, lock = true)
        withTimeout(8_000) { system.camera.telemetry.first { it?.exposureHeld == true } }
        val before = system.camera.telemetry.value!!
        delay(2_500)
        val after = system.camera.telemetry.value!!
        Log.i("DECAM_TEST", "locked $before then $after")
        assertTrue((system.camera.controls.value.focus as FocusControl.Point).locked)
        assertTrue(after.exposureHeld)
        assertEquals(before.focusDiopters!!, after.focusDiopters!!, 0.01f)
        system.focusAuto()
        withTimeout(3_000) { system.camera.telemetry.first { it?.exposureHeld == false } }
        Unit
    }

    /** What following costs, with four faces that never hold still. */
    @Test
    fun followingFacesIsCheap() = runBlocking {
        start()
        suspend fun cpuMs(): Double {
            delay(1_000)
            val cpu = android.os.Process.getElapsedCpuTime()
            val t = SystemClock.elapsedRealtime()
            delay(6_000)
            return (android.os.Process.getElapsedCpuTime() - cpu) * 1000.0 / (SystemClock.elapsedRealtime() - t)
        }
        var calls = 0
        system.camera.faceSource = { _ ->
            val x = (SystemClock.elapsedRealtime() % 2_000) / 2_000f * 0.6f
            calls++
            List(4) { FrameRect(x, 0.2f * it, 0.1f + 0.01f * it, 0.1f) }
        }
        val off = mutableListOf<Double>()
        val on = mutableListOf<Double>()
        repeat(4) {
            system.camera.setControls { it.copy(followFaces = false) }
            off += cpuMs()
            system.camera.setControls { it.copy(followFaces = true) }
            on += cpuMs()
        }
        Log.i("DECAM_TEST", "cpu per second without faces $off ms, with $on ms, $calls looks")
        assertTrue("$off to $on", on.average() < off.average() * 1.3 + 40)
    }
}
