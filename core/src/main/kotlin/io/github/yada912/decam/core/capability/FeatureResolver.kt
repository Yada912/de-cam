package io.github.yada912.decam.core.capability

import kotlinx.serialization.Serializable

@Serializable
enum class Feature {
    MANUAL_EXPOSURE, MANUAL_FOCUS, MANUAL_WHITE_BALANCE, RAW_DNG, FLAT_PROFILE, ZERO_SHUTTER_LAG,
    VIDEO_4K, VIDEO_60FPS, VIDEO_120FPS, HEVC_10BIT, LIVE_SCOPES, LUT_PREVIEW, FLASH, OEM_EXTENSIONS,
    PANORAMA, LONG_EXPOSURE, SLOW_MOTION, LEVEL, DUAL_CAMERA, FACE_FOCUS,
}

@Serializable
enum class Availability { AVAILABLE, DEGRADED, UNAVAILABLE }

/** [reason] is shown to the user, so a greyed-out control explains itself. */
@Serializable
data class FeatureState(val availability: Availability, val reason: String? = null) {
    val usable: Boolean get() = availability != Availability.UNAVAILABLE

    companion object {
        val Available = FeatureState(Availability.AVAILABLE)
        fun degraded(reason: String) = FeatureState(Availability.DEGRADED, reason)
        fun unavailable(reason: String) = FeatureState(Availability.UNAVAILABLE, reason)
    }
}

/** How a photo reaches back in time, best first. */
@Serializable
enum class ZslMode {
    /** Full-resolution opaque frames, finished by the phone's own image processor. */
    PRIVATE_REPROCESS,

    /** Full-resolution YUV frames, compressed by the app. */
    YUV_RING,

    /** The phone keeps its own buffer. The app cannot choose the frame. */
    HAL_MANAGED,

    /** No buffer. An ordinary capture tuned for latency. */
    FAST_CAPTURE,
}

object FeatureResolver {
    private const val MIN_FULL_SENSOR_FPS = 24.0
    private const val YUV_BYTES_PER_PIXEL = 1.5
    const val ZSL_FRAMES = 4

    fun resolve(camera: CameraCaps, report: DeviceReport): Map<Feature, FeatureState> = mapOf(
        Feature.MANUAL_EXPOSURE to manualExposure(camera),
        Feature.MANUAL_FOCUS to manualFocus(camera),
        Feature.MANUAL_WHITE_BALANCE to whiteBalance(camera),
        Feature.RAW_DNG to raw(camera),
        Feature.FLAT_PROFILE to flat(camera),
        Feature.ZERO_SHUTTER_LAG to zslState(camera, report.totalRamMb),
        Feature.VIDEO_4K to video(camera, report, Dim(3840, 2160), 30.0),
        Feature.VIDEO_60FPS to video(camera, report, Dim(1920, 1080), 60.0),
        Feature.VIDEO_120FPS to highSpeed(camera),
        Feature.HEVC_10BIT to tenBit(camera, report),
        Feature.LIVE_SCOPES to scopes(report.gpu),
        Feature.LUT_PREVIEW to
            if (report.gpu?.atLeast(3, 0) == true) FeatureState.Available else FeatureState.unavailable("Needs OpenGL ES 3.0"),
        Feature.FLASH to
            if (camera.hasFlash) FeatureState.Available else FeatureState.unavailable("This lens has no flash"),
        Feature.OEM_EXTENSIONS to
            if (camera.extensions.isNotEmpty()) FeatureState.Available
            else FeatureState.unavailable("The phone maker exposes no camera extensions"),
        Feature.PANORAMA to panorama(camera, report),
        Feature.LONG_EXPOSURE to
            if (manualExposure(camera).usable) FeatureState.Available
            else FeatureState.degraded("The phone keeps control of the shutter, so light is only gathered part of the time"),
        Feature.SLOW_MOTION to video(camera, report, Dim(1920, 1080), 60.0).let {
            if (it.usable) FeatureState.degraded("Half speed, from 60 frames a second") else it
        },
        Feature.DUAL_CAMERA to dual(report),
        Feature.FACE_FOCUS to faces(camera),
        Feature.LEVEL to
            if (report.gyroscope) FeatureState.Available else FeatureState.unavailable("This phone has no gyroscope"),
    )

    private fun manualExposure(c: CameraCaps): FeatureState = when {
        !c.has("MANUAL_SENSOR") -> FeatureState.unavailable("This lens does not accept manual shutter or ISO")
        c.exposureNsMin == null || c.isoMin == null -> FeatureState.unavailable("The phone reports no exposure range")
        else -> FeatureState.Available
    }

    private fun manualFocus(c: CameraCaps): FeatureState = when {
        c.minFocusDiopters <= 0f -> FeatureState.unavailable("Fixed-focus lens")
        !c.has("MANUAL_SENSOR") -> FeatureState.unavailable("This lens does not accept manual focus")
        !c.focusCalibrated -> FeatureState.degraded("Distances are approximate on this lens")
        else -> FeatureState.Available
    }

    private fun faces(c: CameraCaps): FeatureState = when {
        !c.findsFaces -> FeatureState.unavailable("This lens does not find faces")
        c.focusRegions > 0 && c.minFocusDiopters > 0f -> FeatureState.Available
        c.exposureRegions > 0 -> FeatureState.degraded("This lens cannot focus on a face, so only the brightness follows it")
        else -> FeatureState.unavailable("This lens focuses on the whole picture only")
    }

    private fun whiteBalance(c: CameraCaps): FeatureState = when {
        c.kelvinMin != null -> FeatureState.Available
        !c.has("MANUAL_POST_PROCESSING") -> FeatureState.unavailable("Only the phone's white balance presets work")
        c.hasColorCalibration -> FeatureState.Available
        else -> FeatureState.degraded("Kelvin is estimated because the phone publishes no colour calibration")
    }

    private fun raw(c: CameraCaps): FeatureState = when {
        !c.has("RAW") || c.rawSizes.isEmpty() -> FeatureState.unavailable("This lens does not provide RAW")
        else -> FeatureState.Available
    }

    private fun panorama(c: CameraCaps, report: DeviceReport): FeatureState = when {
        !report.gyroscope -> FeatureState.unavailable("Panoramas need a gyroscope, and this phone has none")
        c.facing != Facing.BACK -> FeatureState.unavailable("Panoramas use the back camera")
        c.focalLengthMm == null || c.sensorWidthMm == null -> FeatureState.unavailable("The phone does not say how wide this lens sees")
        else -> FeatureState.Available
    }

    private fun dual(report: DeviceReport): FeatureState {
        val back = LensPlanner.main(report.cameras, Facing.BACK)?.cameraId
        val front = LensPlanner.main(report.cameras, Facing.FRONT)?.cameraId
        return when {
            back == null || front == null -> FeatureState.unavailable("This phone needs a front and a back camera for this")
            report.concurrentCameras.any { back in it && front in it } -> FeatureState.Available
            // Some phones can and do not say so. Trying costs a second and undoes itself.
            else -> FeatureState.degraded("This phone does not promise both cameras at once, so it may refuse")
        }
    }

    private fun flat(c: CameraCaps): FeatureState = when {
        !c.has("MANUAL_POST_PROCESSING") || c.tonemapPoints < 2 ->
            FeatureState.unavailable("The phone does not accept a custom tone curve")
        c.tonemapPoints < 32 -> FeatureState.degraded("Coarse tone curve with ${c.tonemapPoints} points")
        else -> FeatureState.Available
    }

    private fun scopes(gpu: GpuCaps?): FeatureState = when {
        gpu == null || !gpu.atLeast(3, 1) -> FeatureState.unavailable("Needs OpenGL ES 3.1")
        gpu.computeStorageBlocks < 1 -> FeatureState.unavailable("The GPU has no compute storage")
        else -> FeatureState.Available
    }

    fun zslMode(c: CameraCaps, totalRamMb: Long): ZslMode {
        if (c.has("PRIVATE_REPROCESSING")) return ZslMode.PRIVATE_REPROCESS
        val largest = c.yuvSizes.maxByOrNull { it.size.pixels }
        if (largest != null && c.hardwareLevel in setOf(HardwareLevel.FULL, HardwareLevel.LEVEL_3)) {
            val ringMb = largest.size.pixels * YUV_BYTES_PER_PIXEL * (ZSL_FRAMES + 2) / (1024 * 1024)
            // A ring over 4% of RAM gets background apps killed, then this one.
            if (largest.maxFps >= MIN_FULL_SENSOR_FPS && ringMb <= totalRamMb * 0.04) return ZslMode.YUV_RING
        }
        return if (c.halZsl) ZslMode.HAL_MANAGED else ZslMode.FAST_CAPTURE
    }

    private fun zslState(c: CameraCaps, ram: Long): FeatureState = when (zslMode(c, ram)) {
        ZslMode.PRIVATE_REPROCESS, ZslMode.YUV_RING -> FeatureState.Available
        ZslMode.HAL_MANAGED -> FeatureState.degraded("The phone picks the frame, not the app")
        ZslMode.FAST_CAPTURE -> FeatureState.unavailable("The phone cannot buffer full-size frames")
    }

    private fun video(c: CameraCaps, report: DeviceReport, size: Dim, fps: Double): FeatureState {
        val name = "${size.height}p${fps.toInt()}"
        val stream = c.privateSizes.firstOrNull { it.size == size }
            ?: return FeatureState.unavailable("This lens has no ${size.width}x${size.height} output")
        if (stream.maxFps < fps - 0.5) return FeatureState.unavailable("The sensor cannot reach $name")
        if (fps > 30 && c.aeFpsRanges.none { it[1] >= fps }) return FeatureState.unavailable("The phone does not offer $name to apps")
        val encoder = report.encoders.any { it.hardware && (it.fpsAt[size.toString()] ?: 0.0) >= fps }
        return if (encoder) FeatureState.Available else FeatureState.unavailable("No hardware encoder reaches $name")
    }

    private fun highSpeed(c: CameraCaps): FeatureState =
        if (c.has("CONSTRAINED_HIGH_SPEED_VIDEO") && c.highSpeed.any { it.maxFps >= 120 }) {
            // The high-speed session only allows preview and encoder surfaces and a fixed request.
            FeatureState.degraded("Manual exposure and scopes are off at 120 fps")
        } else {
            FeatureState.unavailable("This lens has no high-speed mode")
        }

    private fun tenBit(c: CameraCaps, report: DeviceReport): FeatureState = when {
        !c.has("DYNAMIC_RANGE_TEN_BIT") || "HLG10" !in c.dynamicRangeProfiles ->
            FeatureState.unavailable("The camera only outputs 8-bit video")
        report.encoders.none { it.hardware && it.tenBit && it.mime == "video/hevc" } ->
            FeatureState.unavailable("No hardware 10-bit HEVC encoder")
        report.gpu?.tenBitSurface != true || !report.gpu.yuvTarget ->
            FeatureState.unavailable("The GPU cannot carry 10-bit video")
        else -> FeatureState.Available
    }
}
