package io.github.yada912.decam.engine.camera

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.util.Range
import android.view.Surface
import io.github.yada912.decam.core.capability.CameraCaps
import io.github.yada912.decam.core.capability.Dim
import kotlin.math.abs

/**
 * The second camera of a recording with both. It gives one automatic picture and nothing else, because
 * that is all a phone promises when two cameras run at once.
 * [prepare] gives the surface to draw on, and [onLost] hears why the camera is not there, once.
 */
internal class PartnerCamera(
    private val context: Context,
    private val caps: CameraCaps,
    private val prepare: (Dim) -> Surface,
    private val onLost: (String) -> Unit,
) {
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var closed = false
    private lateinit var handler: Handler

    /** Calls [then] when the camera is open, or when it will not open. Runs on the camera thread. */
    @SuppressLint("MissingPermission") // The main camera is already open.
    fun open(handler: Handler, then: () -> Unit) {
        this.handler = handler
        var waiting = true
        fun go() {
            if (waiting && !closed) then()
            waiting = false
        }
        try {
            context.getSystemService(CameraManager::class.java).openCamera(caps.id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (closed) return camera.close()
                    device = camera
                    go()
                }

                override fun onDisconnected(camera: CameraDevice) = gone(camera, "The phone closed the second camera")

                override fun onError(camera: CameraDevice, error: Int) =
                    gone(camera, if (error == ERROR_MAX_CAMERAS_IN_USE || error == ERROR_CAMERA_IN_USE) "This phone cannot run both cameras at once" else "The second camera failed ($error)")

                private fun gone(camera: CameraDevice, reason: String) {
                    camera.close()
                    lost(reason)
                    go()
                }
            }, handler)
        } catch (e: Exception) {
            lost("This phone cannot run both cameras at once: ${e.message}")
            go()
        }
    }

    /** Call after the main camera has opened too. Android needs to know all cameras before it sets up any. */
    fun start() {
        val camera = device ?: return
        val size = caps.privateSizes.map { it.size }.filter { abs(it.width.toDouble() / it.height - 16.0 / 9) < 0.02 && it.width <= 1920 }.maxByOrNull { it.pixels }
            ?: caps.privateSizes.map { it.size }.filter { it.width <= 1440 }.maxByOrNull { it.pixels }
            ?: return lost("The second camera has no usable picture size")
        val surface = prepare(size)
        try {
            @Suppress("DEPRECATION")
            camera.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(configured: CameraCaptureSession) {
                    if (closed) return
                    session = configured
                    runCatching {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
                        request.addTarget(surface)
                        caps.aeFpsRanges.filter { it[1] == 30 }.maxByOrNull { it[0] }?.let { request.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(it[0], it[1])) }
                        configured.setRepeatingRequest(request.build(), null, handler)
                    }.onFailure { lost("The second camera did not start: ${it.message}") }
                }

                override fun onConfigureFailed(configured: CameraCaptureSession) = lost("This phone cannot run both cameras at once")
            }, handler)
        } catch (e: Exception) {
            lost("The second camera did not start: ${e.message}")
        }
    }

    private fun lost(reason: String) {
        if (closed) return
        close()
        onLost(reason)
    }

    fun close() {
        closed = true
        runCatching { session?.close() }
        runCatching { device?.close() }
        session = null
        device = null
    }
}
