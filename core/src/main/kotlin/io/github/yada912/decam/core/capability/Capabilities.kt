package io.github.yada912.decam.core.capability

import kotlinx.serialization.Serializable

@Serializable
enum class HardwareLevel { LEGACY, EXTERNAL, LIMITED, FULL, LEVEL_3, UNKNOWN }

@Serializable
enum class Facing { BACK, FRONT, EXTERNAL }

@Serializable
data class Dim(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
    val megapixels: Double get() = pixels / 1e6
    override fun toString() = "${width}x$height"
}

/** One output size and the shortest time the camera needs per frame at that size. */
@Serializable
data class StreamSize(val size: Dim, val minFrameNs: Long, val stallNs: Long = 0) {
    val maxFps: Double get() = if (minFrameNs <= 0) 0.0 else 1e9 / minFrameNs
}

@Serializable
data class HighSpeedMode(val size: Dim, val maxFps: Int)

@Serializable
data class CameraCaps(
    val id: String,
    /** Set when this lens can only be reached through a logical camera. */
    val logicalParentId: String? = null,
    val facing: Facing,
    val hardwareLevel: HardwareLevel,
    /** Names of REQUEST_AVAILABLE_CAPABILITIES, for example MANUAL_SENSOR or RAW. */
    val capabilities: Set<String>,
    val physicalIds: List<String> = emptyList(),
    val focalLengthMm: Float? = null,
    val aperture: Float? = null,
    val sensorWidthMm: Float? = null,
    val sensorHeightMm: Float? = null,
    val sensorOrientation: Int = 90,
    val activeArray: Dim? = null,
    val exposureNsMin: Long? = null,
    val exposureNsMax: Long? = null,
    val isoMin: Int? = null,
    val isoMax: Int? = null,
    val minFocusDiopters: Float = 0f,
    val focusCalibrated: Boolean = false,
    /** The phone's image processor finds faces itself, which costs the app nothing. */
    val findsFaces: Boolean = false,
    /** How many places the phone can focus on and measure light at. 0 means it always uses the whole picture. */
    val focusRegions: Int = 0,
    val exposureRegions: Int = 0,
    val evSteps: Int = 0,
    val evStepSize: Double = 0.0,
    val zoomMin: Float = 1f,
    val zoomMax: Float = 1f,
    val kelvinMin: Int? = null,
    val kelvinMax: Int? = null,
    val tonemapPoints: Int = 0,
    val halZsl: Boolean = false,
    val hasFlash: Boolean = false,
    val hasOis: Boolean = false,
    val privateSizes: List<StreamSize> = emptyList(),
    val yuvSizes: List<StreamSize> = emptyList(),
    val jpegSizes: List<StreamSize> = emptyList(),
    val rawSizes: List<StreamSize> = emptyList(),
    val aeFpsRanges: List<List<Int>> = emptyList(),
    val highSpeed: List<HighSpeedMode> = emptyList(),
    val dynamicRangeProfiles: Set<String> = emptySet(),
    val extensions: Set<String> = emptySet(),
    val hasColorCalibration: Boolean = false,
) {
    fun has(capability: String) = capability in capabilities

    val equivalentFocalMm: Double?
        get() {
            val w = sensorWidthMm ?: return null
            val h = sensorHeightMm ?: return null
            val f = focalLengthMm ?: return null
            val diagonal = kotlin.math.hypot(w.toDouble(), h.toDouble())
            return if (diagonal <= 0) null else f * FULL_FRAME_DIAGONAL_MM / diagonal
        }

    private companion object {
        const val FULL_FRAME_DIAGONAL_MM = 43.267
    }
}

@Serializable
data class EncoderCaps(
    val name: String,
    val mime: String,
    val hardware: Boolean,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxBitrate: Int,
    val tenBit: Boolean,
    /** Highest frame rate the codec claims for each size that matters here. */
    val fpsAt: Map<String, Double> = emptyMap(),
)

@Serializable
data class GpuCaps(
    val renderer: String,
    val glesMajor: Int,
    val glesMinor: Int,
    val computeStorageBlocks: Int,
    val tenBitSurface: Boolean,
    val yuvTarget: Boolean,
) {
    fun atLeast(major: Int, minor: Int) = glesMajor > major || (glesMajor == major && glesMinor >= minor)
}

@Serializable
data class DeviceReport(
    val manufacturer: String,
    val model: String,
    val soc: String,
    val sdk: Int,
    val totalRamMb: Long,
    val cameras: List<CameraCaps>,
    val encoders: List<EncoderCaps>,
    val gpu: GpuCaps?,
    val warnings: List<String> = emptyList(),
    val gyroscope: Boolean = false,
    /** Groups of cameras that the phone promises to run at the same time. */
    val concurrentCameras: List<List<String>> = emptyList(),
)
