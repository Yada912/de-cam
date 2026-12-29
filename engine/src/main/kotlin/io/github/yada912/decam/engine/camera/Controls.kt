package io.github.yada912.decam.engine.camera

import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.TonemapCurve
import android.os.Build
import android.util.Range
import android.util.Rational
import io.github.yada912.decam.core.capability.CameraCaps
import io.github.yada912.decam.core.capability.Dim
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
import io.github.yada912.decam.core.frame.FrameRect

sealed interface ExposureControl {
    data class Auto(val evSteps: Int = 0, val locked: Boolean = false) : ExposureControl
    data class Manual(val shutter: Shutter, val iso: Int) : ExposureControl

    /** Exact sensor values. The frame rate gives way, so this is for gathering light and not for video. */
    data class Exact(val exposureNs: Long, val iso: Int) : ExposureControl
}

sealed interface FocusControl {
    data object Continuous : FocusControl

    /** A tap, 0..1 on the unturned camera picture. [locked] also holds the brightness once both have settled. */
    data class Point(val x: Float, val y: Float, val locked: Boolean = false) : FocusControl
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
    /** While focus is [FocusControl.Continuous], stay on a face when there is one. */
    val followFaces: Boolean = true,
    val whiteBalance: WhiteBalanceControl = WhiteBalanceControl.Auto,
    val flash: FlashControl = FlashControl.OFF,
    val zoomRatio: Float = 1f,
    val fps: Int = 30,
    val flatProfile: Boolean = false,
    val stabilization: Boolean = true,
    /** Keeps automatic white balance from drifting between frames that will be joined. */
    val whiteBalanceLocked: Boolean = false,
    /** Added by the automatic mode to what the user asked for, in the same steps. */
    val autoEvSteps: Int = 0,
    /** Keeps the frame rate up in dim light, at the cost of brightness. Video always does. */
    val steadyRate: Boolean = false,
)

/**
 * Writes [CameraControls] into a capture request. Every setting is checked against the lens first:
 * a key the phone does not support is skipped, because some phones reject the whole request for it.
 */
internal class ControlApplier(
    private val characteristics: CameraCharacteristics,
    private val caps: CameraCaps,
    private val video: Boolean = false,
) {
    private val keys = characteristics.availableCaptureRequestKeys.toSet()
    private val activeArray: Rect? = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
    private val calibration = readCalibration()

    /** Updated from live results while white balance is automatic. */
    @Volatile
    var anchor: WhiteBalanceAnchor? = null

    /** The part of the sensor that the viewfinder shows, for a crop zoom of 1. Set once the streams are known. */
    @Volatile
    var stream: Dim? = null

    /** The face to focus on, 0..1 on the camera picture. */
    @Volatile
    var face: FrameRect? = null

    /** A locked point has focused and measured its light, so nothing may drift from here on. */
    @Volatile
    var pointSettled = false

    @Volatile
    var lastTransform: ColorSpaceTransform? = null

    fun apply(b: CaptureRequest.Builder, c: CameraControls, still: Boolean = false): SensorExposure? {
        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        val exposure = exposure(b, c, still)
        focus(b, c)
        if (follows(c)) faceMode()?.let { b.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, it) }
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
        if (caps.evSteps > 0) b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, (auto.evSteps + c.autoEvSteps).coerceIn(-caps.evSteps, caps.evSteps))
        b.set(CaptureRequest.CONTROL_AE_LOCK, auto.locked || pointSettled && (c.focus as? FocusControl.Point)?.locked == true)
        fpsRange(c.fps, video || c.steadyRate)?.let { b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
        return null
    }

    /**
     * Video takes a fixed range such as [30, 30], because a floating one stutters in dim light. A photo takes
     * a floating one: at 30 frames a second no exposure can be longer than 1/30 s, which leaves rooms dark.
     */
    fun fpsRange(fps: Int, steady: Boolean): Range<Int>? = caps.aeFpsRanges
        .filter { it[1] == fps }
        .let { all -> if (steady) all.maxByOrNull { it[0] } else all.filter { it[0] >= SLOWEST_VIEW }.minByOrNull { it[0] } ?: all.minByOrNull { it[0] } }
        ?.let { Range(it[0], it[1]) }
        ?: caps.aeFpsRanges.maxByOrNull { it[1] }?.let { Range(it[0], it[1]) }

    /** Faces are only looked for while something uses them. */
    fun follows(c: CameraControls) = c.followFaces && c.focus == FocusControl.Continuous && caps.findsFaces

    /** SIMPLE gives a box and a score, which is all this needs. FULL adds eyes and costs more. */
    private fun faceMode(): Int? {
        val modes = characteristics.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES) ?: return null
        return listOf(CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE, CameraMetadata.STATISTICS_FACE_DETECT_MODE_FULL).firstOrNull { it in modes }
    }

    private fun window(zoom: Float): FrameRect {
        val array = activeArray ?: return FrameRect(0f, 0f, 1f, 1f)
        val s = stream ?: Dim(array.width(), array.height())
        // With a zoom ratio the phone counts coordinates in the zoomed picture. With a crop it does not.
        val crop = if (Build.VERSION.SDK_INT >= 30 && CaptureRequest.CONTROL_ZOOM_RATIO in keys) 1f else zoom.coerceIn(1f, maxOf(1f, caps.zoomMax))
        return FrameGeometry.streamWindow(s.width, s.height, array.width(), array.height(), crop)
    }

    /** The boxes of the faces in [result], 0..1 on the camera picture. */
    fun faces(result: CaptureResult, zoom: Float): List<FrameRect> {
        val array = activeArray ?: return emptyList()
        val found = result.get(CaptureResult.STATISTICS_FACES)
        if (found.isNullOrEmpty()) return emptyList()
        val w = window(zoom)
        return found.mapNotNull {
            val b = it.bounds
            if (b.isEmpty || it.score < MIN_FACE_SCORE) return@mapNotNull null
            FrameRect(
                (b.left.toFloat() / array.width() - w.left) / w.width, (b.top.toFloat() / array.height() - w.top) / w.height,
                b.width().toFloat() / array.width() / w.width, b.height().toFloat() / array.height() / w.height,
            )
        }
    }

    /** [surroundings] is how much the rest of the picture counts for brightness, against 1 for [region]. */
    private fun meter(b: CaptureRequest.Builder, region: MeteringRectangle, surroundings: Float = 0f) {
        if (caps.focusRegions > 0) b.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
        if (caps.exposureRegions < 1) return
        val array = activeArray
        val regions = if (surroundings > 0 && caps.exposureRegions > 1 && array != null) {
            // A weight counts for every pixel, so a large area needs a small one.
            val share = region.rect.width().toFloat() * region.rect.height() / (array.width().toFloat() * array.height())
            val rest = (region.meteringWeight * share * surroundings).toInt().coerceIn(1, MeteringRectangle.METERING_WEIGHT_MAX)
            arrayOf(region, MeteringRectangle(0, 0, array.width(), array.height(), rest))
        } else arrayOf(region)
        b.set(CaptureRequest.CONTROL_AE_REGIONS, regions)
    }

    private fun faceRegion(f: FrameRect, zoom: Float): MeteringRectangle? {
        val array = activeArray ?: return null
        val w = window(zoom)
        fun x(v: Float) = ((w.left + v.coerceIn(0f, 1f) * w.width) * array.width()).toInt()
        fun y(v: Float) = ((w.top + v.coerceIn(0f, 1f) * w.height) * array.height()).toInt()
        val left = x(f.left)
        val top = y(f.top)
        val width = x(f.left + f.width) - left
        val height = y(f.top + f.height) - top
        return if (width < 1 || height < 1) null else MeteringRectangle(left, top, width, height, MeteringRectangle.METERING_WEIGHT_MAX - 1)
    }

    private fun focus(b: CaptureRequest.Builder, c: CameraControls) {
        val focus = c.focus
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
                val w = window(c.zoomRatio)
                val box = FrameGeometry.meteringBox(w.left + focus.x * w.width, w.top + focus.y * w.height, array.width(), array.height())
                meter(b, MeteringRectangle(box[0], box[1], box[2] - box[0], box[3] - box[1], MeteringRectangle.METERING_WEIGHT_MAX - 1))
                return
            }
            FocusControl.Held -> mode(CameraMetadata.CONTROL_AF_MODE_AUTO)?.let {
                // Without a trigger this mode never moves the lens.
                b.set(CaptureRequest.CONTROL_AF_MODE, it)
                return
            }
            FocusControl.Continuous -> {
                // A region without weight is ignored, which gives the choice back to the phone. Some cameras keep
                // the last region when none is sent, or when the one that is sent has no size.
                val whole = MeteringRectangle(0, 0, activeArray?.width() ?: 0, activeArray?.height() ?: 0, 0)
                // Metering the face alone would burn out everything behind it.
                val face = face?.takeIf { c.followFaces }?.let { faceRegion(it, c.zoomRatio) }
                if (face != null) meter(b, face, surroundings = 0.5f) else meter(b, whole)
            }
        }
        // The video mode moves the lens gently, because every correction shows in the recording.
        val picture = CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
        val smooth = CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
        mode(if (video) smooth else picture, if (video) picture else smooth, CameraMetadata.CONTROL_AF_MODE_OFF)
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

    private companion object {
        /** Out of 100. Android calls 50 a sure face, and some phones stay well below it for a turned head. */
        const val MIN_FACE_SCORE = 20

        /** Below this the viewfinder stops feeling live. */
        const val SLOWEST_VIEW = 10
    }
}
