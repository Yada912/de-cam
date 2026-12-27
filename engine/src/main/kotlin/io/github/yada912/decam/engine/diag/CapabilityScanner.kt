package io.github.yada912.decam.engine.diag

import android.app.ActivityManager
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.DynamicRangeProfiles
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.util.Size
import io.github.yada912.decam.core.capability.CameraCaps
import io.github.yada912.decam.core.capability.DeviceReport
import io.github.yada912.decam.core.capability.Dim
import io.github.yada912.decam.core.capability.EncoderCaps
import io.github.yada912.decam.core.capability.Facing
import io.github.yada912.decam.core.capability.GpuCaps
import io.github.yada912.decam.core.capability.HardwareLevel
import io.github.yada912.decam.core.capability.HighSpeedMode
import io.github.yada912.decam.core.capability.StreamSize
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Reads everything the phone admits about its cameras, encoders and GPU. Opens no camera and needs
 * no permission. A lens that fails to describe itself becomes a warning, never a crash.
 */
class CapabilityScanner(private val context: Context) {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val warnings = mutableListOf<String>()

    fun scan(gpu: GpuCaps?): DeviceReport {
        warnings.clear()
        val ids = runCatching { manager.cameraIdList.toList() }.getOrElse {
            warnings += "Camera list failed: ${it.message}"
            emptyList()
        }
        val cameras = mutableListOf<CameraCaps>()
        for (id in ids) {
            val caps = describe(id, null) ?: continue
            cameras += caps
            for (physical in caps.physicalIds) if (physical !in ids) describe(physical, id)?.let { cameras += it }
        }
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        return DeviceReport(
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE,
            sdk = Build.VERSION.SDK_INT,
            totalRamMb = memory.totalMem / (1024 * 1024),
            cameras = cameras,
            encoders = encoders(),
            gpu = gpu,
            warnings = warnings.toList(),
            gyroscope = context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_SENSOR_GYROSCOPE),
            concurrentCameras = if (Build.VERSION.SDK_INT < 30) emptyList() else runCatching { manager.concurrentCameraIds.map { it.toList() } }.getOrDefault(emptyList()),
        )
    }

    private fun describe(id: String, parent: String?): CameraCaps? = runCatching {
        val c = manager.getCameraCharacteristics(id)
        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sensor = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val exposure = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val iso = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val array = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        val ev = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
        val zoom = if (Build.VERSION.SDK_INT >= 30) c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE) else null
        val kelvin = if (Build.VERSION.SDK_INT >= 36 &&
            c.get(CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_MODES)?.contains(CameraMetadata.COLOR_CORRECTION_MODE_CCT) == true
        ) {
            c.get(CameraCharacteristics.COLOR_CORRECTION_COLOR_TEMPERATURE_RANGE)
        } else {
            null
        }

        fun sizes(list: Array<Size>?, format: Int?): List<StreamSize> = list.orEmpty().map {
            val min = if (format == null) map!!.getOutputMinFrameDuration(SurfaceTexture::class.java, it) else map!!.getOutputMinFrameDuration(format, it)
            val stall = if (format == null) 0 else map.getOutputStallDuration(format, it)
            StreamSize(Dim(it.width, it.height), min, stall)
        }.sortedByDescending { it.size.pixels }

        CameraCaps(
            id = id,
            logicalParentId = parent,
            facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
                CameraMetadata.LENS_FACING_FRONT -> Facing.FRONT
                CameraMetadata.LENS_FACING_EXTERNAL -> Facing.EXTERNAL
                else -> Facing.BACK
            },
            hardwareLevel = when (c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> HardwareLevel.LEGACY
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> HardwareLevel.LIMITED
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> HardwareLevel.FULL
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> HardwareLevel.LEVEL_3
                4 -> HardwareLevel.EXTERNAL // The named constant needs API 28.
                else -> HardwareLevel.UNKNOWN
            },
            capabilities = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES).orEmptyInts()
                .map { CAPABILITY_NAMES[it] ?: "UNKNOWN_$it" }.toSet(),
            physicalIds = if (Build.VERSION.SDK_INT >= 28) c.physicalCameraIds.toList() else emptyList(),
            focalLengthMm = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull(),
            aperture = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull(),
            sensorWidthMm = sensor?.width,
            sensorHeightMm = sensor?.height,
            sensorOrientation = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90,
            activeArray = array?.let { Dim(it.width(), it.height()) },
            exposureNsMin = exposure?.lower,
            exposureNsMax = exposure?.upper,
            isoMin = iso?.lower,
            isoMax = iso?.upper,
            minFocusDiopters = c.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f,
            focusCalibrated = c.get(CameraCharacteristics.LENS_INFO_FOCUS_DISTANCE_CALIBRATION).let {
                it == CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_APPROXIMATE ||
                    it == CameraMetadata.LENS_INFO_FOCUS_DISTANCE_CALIBRATION_CALIBRATED
            },
            findsFaces = c.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES).orEmptyInts()
                .any { it != CameraMetadata.STATISTICS_FACE_DETECT_MODE_OFF },
            focusRegions = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF) ?: 0,
            exposureRegions = c.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE) ?: 0,
            evSteps = ev?.upper ?: 0,
            evStepSize = c.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toDouble() ?: 0.0,
            zoomMin = zoom?.lower ?: 1f,
            zoomMax = zoom?.upper ?: c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f,
            kelvinMin = kelvin?.lower,
            kelvinMax = kelvin?.upper,
            tonemapPoints = c.get(CameraCharacteristics.TONEMAP_MAX_CURVE_POINTS) ?: 0,
            halZsl = CaptureRequest.CONTROL_ENABLE_ZSL in c.availableCaptureRequestKeys,
            hasFlash = c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
            hasOis = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION).orEmptyInts()
                .contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON),
            privateSizes = map?.let { sizes(it.getOutputSizes(SurfaceTexture::class.java), null) }.orEmpty(),
            yuvSizes = map?.let { sizes(it.getOutputSizes(ImageFormat.YUV_420_888), ImageFormat.YUV_420_888) }.orEmpty(),
            jpegSizes = map?.let { sizes(it.getOutputSizes(ImageFormat.JPEG), ImageFormat.JPEG) }.orEmpty(),
            rawSizes = map?.let { sizes(it.getOutputSizes(ImageFormat.RAW_SENSOR), ImageFormat.RAW_SENSOR) }.orEmpty(),
            aeFpsRanges = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty().map { listOf(it.lower, it.upper) },
            highSpeed = runCatching {
                map?.highSpeedVideoSizes.orEmpty().map { size ->
                    HighSpeedMode(Dim(size.width, size.height), map!!.getHighSpeedVideoFpsRangesFor(size).maxOf { it.upper })
                }
            }.getOrDefault(emptyList()),
            dynamicRangeProfiles = if (Build.VERSION.SDK_INT >= 33) {
                c.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)?.supportedProfiles.orEmpty()
                    .map { if (it == DynamicRangeProfiles.HLG10) "HLG10" else if (it == DynamicRangeProfiles.STANDARD) "STANDARD" else "PROFILE_$it" }.toSet()
            } else {
                emptySet()
            },
            extensions = if (parent == null) extensions(id) else emptySet(),
            hasColorCalibration = c.get(CameraCharacteristics.SENSOR_COLOR_TRANSFORM1) != null &&
                c.get(CameraCharacteristics.SENSOR_REFERENCE_ILLUMINANT1) != null,
        )
    }.getOrElse {
        warnings += "Camera $id could not be read: ${it.message}"
        null
    }

    private fun extensions(id: String): Set<String> {
        if (Build.VERSION.SDK_INT < 31) return emptySet()
        return runCatching {
            manager.getCameraExtensionCharacteristics(id).supportedExtensions.mapNotNull {
                when (it) {
                    CameraExtensionCharacteristics.EXTENSION_NIGHT -> "NIGHT"
                    CameraExtensionCharacteristics.EXTENSION_HDR -> "HDR"
                    CameraExtensionCharacteristics.EXTENSION_BOKEH -> "BOKEH"
                    CameraExtensionCharacteristics.EXTENSION_AUTOMATIC -> "AUTO"
                    else -> null
                }
            }.toSet()
        }.getOrDefault(emptySet())
    }

    private fun encoders(): List<EncoderCaps> =
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }.flatMap { info ->
            info.supportedTypes.filter { it.equals("video/avc", true) || it.equals("video/hevc", true) }.mapNotNull { mime ->
                runCatching {
                    val caps = info.getCapabilitiesForType(mime)
                    val video = caps.videoCapabilities ?: return@runCatching null
                    EncoderCaps(
                        name = info.name,
                        mime = mime.lowercase(),
                        hardware = if (Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated
                        else !info.name.startsWith("OMX.google.") && !info.name.startsWith("c2.android."),
                        maxWidth = video.supportedWidths.upper,
                        maxHeight = video.supportedHeights.upper,
                        maxBitrate = video.bitrateRange.upper,
                        tenBit = caps.profileLevels.any {
                            mime.equals("video/hevc", true) && it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
                        },
                        fpsAt = CHECKED_SIZES.filter { video.isSizeSupported(it.width, it.height) }
                            .associate { it.toString() to video.getSupportedFrameRatesFor(it.width, it.height).upper },
                    )
                }.getOrNull()
            }
        }

    private fun IntArray?.orEmptyInts(): List<Int> = this?.toList() ?: emptyList()

    companion object {
        private val CHECKED_SIZES = listOf(Dim(1280, 720), Dim(1920, 1080), Dim(2560, 1440), Dim(3840, 2160), Dim(4096, 2160))
        private val JSON = Json { prettyPrint = true }

        fun toJson(report: DeviceReport): String = JSON.encodeToString(report)

        /** Values from CameraMetadata. Spelled out so that names newer than this phone's Android still resolve. */
        private val CAPABILITY_NAMES = mapOf(
            0 to "BACKWARD_COMPATIBLE", 1 to "MANUAL_SENSOR", 2 to "MANUAL_POST_PROCESSING", 3 to "RAW",
            4 to "PRIVATE_REPROCESSING", 5 to "READ_SENSOR_SETTINGS", 6 to "BURST_CAPTURE", 7 to "YUV_REPROCESSING",
            8 to "DEPTH_OUTPUT", 9 to "CONSTRAINED_HIGH_SPEED_VIDEO", 10 to "MOTION_TRACKING",
            11 to "LOGICAL_MULTI_CAMERA", 12 to "MONOCHROME", 13 to "SECURE_IMAGE_DATA", 14 to "SYSTEM_CAMERA",
            15 to "OFFLINE_PROCESSING", 16 to "ULTRA_HIGH_RESOLUTION_SENSOR", 17 to "REMOSAIC_REPROCESSING",
            18 to "DYNAMIC_RANGE_TEN_BIT", 19 to "STREAM_USE_CASE", 20 to "COLOR_SPACE_PROFILES",
        )
    }
}
