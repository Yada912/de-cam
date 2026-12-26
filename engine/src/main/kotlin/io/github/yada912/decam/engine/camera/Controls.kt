package io.github.yada912.decam.engine.camera

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.TonemapCurve
import android.os.Build
import android.util.Range
import android.util.Rational
import io.github.yada912.decam.core.capability.CameraCaps
import io.github.yada912.decam.core.color.FlatCurve
import io.github.yada912.decam.core.color.Matrix3
import io.github.yada912.decam.core.color.SensorColorCalibration
import io.github.yada912.decam.core.color.WhiteBalance
import io.github.yada912.decam.core.color.WhiteBalanceAnchor
import io.github.yada912.decam.core.exposure.ExposureMath
import io.github.yada912.decam.core.exposure.IntBounds
import io.github.yada912.decam.core.exposure.LongBounds
import io.github.yada912.decam.core.exposure.SensorExposure
import io.github.yada912.decam.core.exposure.Shutter
import io.github.yada912.decam.core.frame.FrameGeometry

sealed interface ExposureControl {
    data class Auto(val evSteps: Int = 0, val locked: Boolean = false) : ExposureControl
    data class Manual(val shutter: Shutter, val iso: Int) : ExposureControl

    /** Exact sensor values. The frame rate gives way, so this is for gathering light and not for video. */
    data class Exact(val exposureNs: Long, val iso: Int) : ExposureControl
}

sealed interface FocusControl {
    data object Continuous : FocusControl

    /** A tap, in sensor coordinates 0..1. */
    data class Point(val x: Float, val y: Float) : FocusControl
    data class Manual(val diopters: Float) : FocusControl

    /** Leaves the lens where it is. */
    data object Held : FocusControl
}

sealed interface WhiteBalanceControl {
    data object Auto : WhiteBalanceControl
    data class Preset(val awbMode: Int) : WhiteBalanceControl
    data class Kelvin(val kelvin: Int, val tint: Int) : WhiteBalanceControl
}

enum class FlashControl { OFF, AUTO, ON, TORCH }

data class CameraControls(
    val exposure: ExposureControl = ExposureControl.Auto(),
    val focus: FocusControl = FocusControl.Continuous,
    val whiteBalance: WhiteBalanceControl = WhiteBalanceControl.Auto,
    val flash: FlashControl = FlashControl.OFF,
    val zoomRatio: Float = 1f,
    val fps: Int = 30,
    val flatProfile: Boolean = false,
    val stabilization: Boolean = true,
    /** Keeps automatic white balance from drifting between frames that will be joined. */
    val whiteBalanceLocked: Boolean = false,
)

/**
 * Writes [CameraControls] into a capture request. Every setting is checked against the lens first:
 * a key the phone does not support is skipped, because some phones reject the whole request for it.
 */
internal class ControlApplier(
    private val characteristics: CameraCharacteristics,
    private val caps: CameraCaps,
) {
    private val keys = characteristics.availableCaptureRequestKeys.toSet()
    private val activeArray: Rect? = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
    private val calibration = readCalibration()

    /** Updated from live results while white balance is automatic. */
    @Volatile
    var anchor: WhiteBalanceAnchor? = null

    @Volatile
    var lastTransform: ColorSpaceTransform? = null

    fun apply(b: CaptureRequest.Builder, c: CameraControls, still: Boolean = false): SensorExposure? {
        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        val exposure = exposure(b, c, still)
        focus(b, c.focus)
        whiteBalance(b, c.whiteBalance)
        if (characteristics.get(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE) == true) b.set(CaptureRequest.CONTROL_AWB_LOCK, c.whiteBalanceLocked)
        zoom(b, c.zoomRatio)
        if (c.flatProfile && caps.has("MANUAL_POST_PROCESSING") && caps.tonemapPoints >= 2) {
            val points = FlatCurve.tonemapPoints(caps.tonemapPoints)
            b.set(CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_CONTRAST_CURVE)
            b.set(CaptureRequest.TONEMAP_CURVE, TonemapCurve(points, points, points))
        }
        if (caps.hasOis) {
            b.set(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                if (c.stabilization) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF,
            )
        }
        if (still) {
            available(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES, CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)
                ?.let { b.set(CaptureRequest.NOISE_REDUCTION_MODE, it) }
            // HIGH_QUALITY edge mode is where phones add their crunchy halo, so FAST is kept on purpose.
            available(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES, CameraMetadata.EDGE_MODE_FAST)
                ?.let { b.set(CaptureRequest.EDGE_MODE, it) }
        }
        return exposure
    }

    /** What the sensor will be told, or null when the phone sets the exposure itself. */
    fun manual(c: CameraControls, still: Boolean): SensorExposure? {
        val times = LongBounds(caps.exposureNsMin ?: return null, caps.exposureNsMax ?: return null)
        val isos = IntBounds(caps.isoMin ?: return null, caps.isoMax ?: return null)
        if (!caps.has("MANUAL_SENSOR")) return null
        val fps = c.fps.toDouble()
        return when (val e = c.exposure) {
            is ExposureControl.Manual ->
                if (still) ExposureMath.resolveStill(e.shutter, e.iso, fps, times, isos) else ExposureMath.resolve(e.shutter, e.iso, fps, times, isos)
            is ExposureControl.Exact -> ExposureMath.resolveStill(Shutter.Speed(e.exposureNs), e.iso, fps, times, isos)
            is ExposureControl.Auto -> null
        }
    }

    private fun exposure(b: CaptureRequest.Builder, c: CameraControls, still: Boolean): SensorExposure? {
        val e = manual(c, still)
        if (e != null) {
            b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, e.exposureNs)
            b.set(CaptureRequest.SENSOR_SENSITIVITY, e.iso)
            b.set(CaptureRequest.SENSOR_FRAME_DURATION, e.frameDurationNs)
            b.set(CaptureRequest.FLASH_MODE, if (c.flash == FlashControl.TORCH && caps.hasFlash) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF)
            return e
        }
        val auto = c.exposure as? ExposureControl.Auto ?: ExposureControl.Auto()
        val aeMode = when {
            !caps.hasFlash || c.flash == FlashControl.OFF || c.flash == FlashControl.TORCH -> CameraMetadata.CONTROL_AE_MODE_ON
            c.flash == FlashControl.AUTO -> CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
            else -> CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
        }
        b.set(CaptureRequest.CONTROL_AE_MODE, aeMode)
        if (caps.hasFlash) {
            b.set(CaptureRequest.FLASH_MODE, if (c.flash == FlashControl.TORCH) CameraMetadata.FLASH_MODE_TORCH else CameraMetadata.FLASH_MODE_OFF)
        }
        if (caps.evSteps > 0) b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, auto.evSteps.coerceIn(-caps.evSteps, caps.evSteps))
        b.set(CaptureRequest.CONTROL_AE_LOCK, auto.locked)
        fpsRange(c.fps)?.let { b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
        return null
    }

    /** A fixed range such as [30, 30] is preferred: a floating one makes video stutter in dim light. */
    fun fpsRange(fps: Int): Range<Int>? = caps.aeFpsRanges
        .filter { it[1] == fps }.maxByOrNull { it[0] }
        ?.let { Range(it[0], it[1]) }
        ?: caps.aeFpsRanges.maxByOrNull { it[1] }?.let { Range(it[0], it[1]) }

    private fun focus(b: CaptureRequest.Builder, focus: FocusControl) {
        val modes = characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)?.toSet().orEmpty()
        fun mode(vararg wanted: Int) = wanted.firstOrNull { it in modes }
        when (focus) {
            is FocusControl.Manual -> if (caps.minFocusDiopters > 0 && caps.has("MANUAL_SENSOR")) {
                b.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
                b.set(CaptureRequest.LENS_FOCUS_DISTANCE, focus.diopters.coerceIn(0f, caps.minFocusDiopters))
                return
            }
            is FocusControl.Point -> {
                mode(CameraMetadata.CONTROL_AF_MODE_AUTO, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                    ?.let { b.set(CaptureRequest.CONTROL_AF_MODE, it) }
                val array = activeArray ?: return
                val box = FrameGeometry.meteringBox(focus.x, focus.y, array.width(), array.height())
                val region = arrayOf(MeteringRectangle(box[0], box[1], box[2] - box[0], box[3] - box[1], MeteringRectangle.METERING_WEIGHT_MAX - 1))
                if ((characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0) > 0) b.set(CaptureRequest.CONTROL_AF_REGIONS, region)
                if ((characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0) > 0) b.set(CaptureRequest.CONTROL_AE_REGIONS, region)
                return
            }
            FocusControl.Held -> mode(CameraMetadata.CONTROL_AF_MODE_AUTO)?.let {
                // Without a trigger this mode never moves the lens.
                b.set(CaptureRequest.CONTROL_AF_MODE, it)
                return
            }
            FocusControl.Continuous -> Unit
        }
        mode(CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO, CameraMetadata.CONTROL_AF_MODE_OFF)
            ?.let { b.set(CaptureRequest.CONTROL_AF_MODE, it) }
    }

    private fun whiteBalance(b: CaptureRequest.Builder, wb: WhiteBalanceControl) {
        when (wb) {
            WhiteBalanceControl.Auto -> b.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
            is WhiteBalanceControl.Preset -> {
                val ok = characteristics.get(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES)?.contains(wb.awbMode) == true
                b.set(CaptureRequest.CONTROL_AWB_MODE, if (ok) wb.awbMode else CameraMetadata.CONTROL_AWB_MODE_AUTO)
            }
            is WhiteBalanceControl.Kelvin -> kelvin(b, wb)
        }
    }

    private fun kelvin(b: CaptureRequest.Builder, wb: WhiteBalanceControl.Kelvin) {
        val min = caps.kelvinMin
        val max = caps.kelvinMax
        if (Build.VERSION.SDK_INT >= 36 && min != null && max != null) {
            b.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            b.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_CCT)
            b.set(CaptureRequest.COLOR_CORRECTION_COLOR_TEMPERATURE, wb.kelvin.coerceIn(min, max))
            b.set(CaptureRequest.COLOR_CORRECTION_COLOR_TINT, wb.tint.coerceIn(-50, 50))
            return
        }
        val transform = lastTransform
        if (!caps.has("MANUAL_POST_PROCESSING") || transform == null) return
        val g = WhiteBalance.gains(wb.kelvin.toDouble(), wb.tint.toDouble(), calibration, anchor)
        b.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
        b.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
        b.set(CaptureRequest.COLOR_CORRECTION_GAINS, RggbChannelVector(g.red.toFloat(), g.green.toFloat(), g.green.toFloat(), g.blue.toFloat()))
        // This mode needs a matrix as well. The phone's own last one keeps its colour character.
        b.set(CaptureRequest.COLOR_CORRECTION_TRANSFORM, transform)
    }

    private fun zoom(b: CaptureRequest.Builder, ratio: Float) {
        val z = ratio.coerceIn(caps.zoomMin, caps.zoomMax)
        if (Build.VERSION.SDK_INT >= 30 && CaptureRequest.CONTROL_ZOOM_RATIO in keys) {
            b.set(CaptureRequest.CONTROL_ZOOM_RATIO, z)
            return
        }
        val array = activeArray ?: return
        if (z <= 1f) return
        val w = (array.width() / z).toInt()
        val h = (array.height() / z).toInt()
        val left = (array.width() - w) / 2
        val top = (array.height() - h) / 2
        b.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + w, top + h))
    }

    private fun available(key: CameraCharacteristics.Key<IntArray>, value: Int): Int? = value.takeIf { characteristics.get(key)?.contains(it) == true }

    private fun readCalibration(): SensorColorCalibration? {
        val m1 = characteristics.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1) ?: return null
        val k1 = illuminantKelvin(characteristics.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1)) ?: return null
        val m2 = characteristics.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM2)
        val k2 = illuminantKelvin(characteristics.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT2)?.toInt())
        return if (m2 == null || k2 == null) SensorColorCalibration(k1, m1.toMatrix(), k1, m1.toMatrix())
        else SensorColorCalibration(k1, m1.toMatrix(), k2, m2.toMatrix())
    }

    private fun ColorSpaceTransform.toMatrix(): Matrix3 {
        val r = Array(9) { Rational.ZERO }
        copyElements(r, 0)
        return Matrix3(DoubleArray(9) { r[it].toDouble() })
    }

    private fun illuminantKelvin(code: Int?): Double? = when (code) {
        3, 17 -> 2856.0
        18 -> 4874.0
        19 -> 6774.0
        20 -> 5503.0
        1, 4, 9, 21 -> 6504.0
        10, 22 -> 7504.0
        23 -> 5003.0
        2, 14 -> 4200.0
        24 -> 3200.0
        else -> null
    }
}
