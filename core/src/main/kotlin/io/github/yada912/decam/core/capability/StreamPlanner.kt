package io.github.yada912.decam.core.capability

import kotlinx.serialization.Serializable

@Serializable
enum class StreamRole { VIEWFINDER, STILL_JPEG, ZSL_RING, RAW }

@Serializable
data class PlannedStream(val role: StreamRole, val size: Dim)

@Serializable
data class SessionPlan(val streams: List<PlannedStream>, val zsl: ZslMode) {
    fun size(role: StreamRole): Dim? = streams.firstOrNull { it.role == role }?.size
}

data class SessionRequest(
    /** Wanted size of the GPU stream. It feeds preview, video, scopes and scanning together. */
    val viewfinder: Dim,
    val video: Boolean = false,
    val raw: Boolean = false,
    val fps: Double = 30.0,
    /** False when every picture comes from the GPU stream, which can then be as large as the camera allows. */
    val still: Boolean = true,
)

/**
 * Picks which streams to ask the camera for.
 *
 * The camera sees one live stream however many things use it, because preview, encoder, scopes and
 * scanner are all drawn from the same GPU texture. That keeps budget phones, which promise only two
 * or three streams at once, inside their guaranteed combinations.
 */
object StreamPlanner {
    /** Plans to try in order. The last one is a combination every Camera2 phone must accept. */
    fun plans(camera: CameraCaps, request: SessionRequest, totalRamMb: Long): List<SessionPlan> {
        val view = closest(camera.privateSizes, request.viewfinder, request.fps) ?: return emptyList()
        val viewfinder = PlannedStream(StreamRole.VIEWFINDER, view)
        val aspect = view.width.toDouble() / view.height
        val jpegSize = camera.jpegSizes.map { it.size }
            .filter { matches(it, aspect) }.maxByOrNull { it.pixels }
            ?: camera.jpegSizes.map { it.size }.maxByOrNull { it.pixels }
        val jpeg = jpegSize?.let { PlannedStream(StreamRole.STILL_JPEG, it) }
        val raw = camera.rawSizes.maxByOrNull { it.size.pixels }?.takeIf { request.raw && camera.has("RAW") }
            ?.let { PlannedStream(StreamRole.RAW, it.size) }
        // Buffering full-size stills while encoding video costs bandwidth nobody asked for.
        val zsl = if (request.video) ZslMode.FAST_CAPTURE else FeatureResolver.zslMode(camera, totalRamMb)
        val fallbackZsl = if (camera.halZsl && !request.video) ZslMode.HAL_MANAGED else ZslMode.FAST_CAPTURE
        val ring = when (zsl) {
            ZslMode.PRIVATE_REPROCESS -> camera.privateSizes
            ZslMode.YUV_RING -> camera.yuvSizes
            else -> emptyList()
        }.map { it.size }.filter { matches(it, aspect) }.maxByOrNull { it.pixels }
            ?.let { PlannedStream(StreamRole.ZSL_RING, it) }

        return buildList {
            if (!request.still) add(SessionPlan(listOf(viewfinder), ZslMode.FAST_CAPTURE))
            if (ring != null && raw != null) add(SessionPlan(listOfNotNull(viewfinder, jpeg, ring, raw), zsl))
            if (raw != null) add(SessionPlan(listOfNotNull(viewfinder, jpeg, raw), fallbackZsl))
            if (ring != null) add(SessionPlan(listOfNotNull(viewfinder, jpeg, ring), zsl))
            add(SessionPlan(listOfNotNull(viewfinder, jpeg), fallbackZsl))
            // 4K plus a full-size JPEG is not promised below LEVEL_3, so recording gives up the still.
            add(SessionPlan(listOf(viewfinder), ZslMode.FAST_CAPTURE))
            val safe = closest(camera.privateSizes, Dim(1920, 1080), 0.0)
            if (safe != null && safe.pixels < view.pixels) {
                add(SessionPlan(listOf(PlannedStream(StreamRole.VIEWFINDER, safe)), ZslMode.FAST_CAPTURE))
            }
        }.distinct()
    }

    private fun matches(size: Dim, aspect: Double) =
        kotlin.math.abs(size.width.toDouble() / size.height - aspect) < 0.02

    private fun closest(sizes: List<StreamSize>, want: Dim, fps: Double): Dim? {
        val fastEnough = sizes.filter { it.minFrameNs <= 0 || it.maxFps >= fps - 0.5 }.map { it.size }
        if (want in fastEnough) return want
        val aspect = want.width.toDouble() / want.height
        return fastEnough.filter { matches(it, aspect) && it.pixels <= want.pixels }.maxByOrNull { it.pixels }
            ?: fastEnough.filter { it.pixels <= want.pixels }.maxByOrNull { it.pixels }
            ?: fastEnough.minByOrNull { it.pixels }
    }
}

/** One lens pill. [optical] is false when the zoom is only a crop, so the UI can be honest. */
@Serializable
data class LensOption(
    val label: String,
    val cameraId: String,
    val physicalId: String? = null,
    val zoomRatio: Float,
    val optical: Boolean,
    val equivalentFocalMm: Int? = null,
    val aperture: Float? = null,
)

object LensPlanner {
    private val PRESETS = listOf(0.5f, 1f, 2f, 5f)

    /** Phones list 2 MP depth and macro sensors as cameras. They are not worth a pill. */
    private const val MIN_USEFUL_MEGAPIXELS = 4.0

    fun main(cameras: List<CameraCaps>, facing: Facing): LensOption? =
        lenses(cameras, facing).let { all -> all.firstOrNull { it.zoomRatio == 1f } ?: all.firstOrNull() }

    fun lenses(cameras: List<CameraCaps>, facing: Facing): List<LensOption> {
        val openable = cameras.filter { it.facing == facing && it.logicalParentId == null && it.has("BACKWARD_COMPATIBLE") }
        val main = openable.firstOrNull() ?: return emptyList() // Android lists the main lens first.
        val mainFocal = main.equivalentFocalMm
        val behindMain = cameras.filter { it.logicalParentId == main.id }

        val options = PRESETS.filter { it in main.zoomMin..main.zoomMax || it == 1f }.map { ratio ->
            val lens = behindMain.firstOrNull { c ->
                val focal = c.equivalentFocalMm
                focal != null && mainFocal != null && near(focal / mainFocal, ratio.toDouble())
            }
            val source = lens ?: main
            LensOption(
                label = label(ratio),
                cameraId = main.id,
                zoomRatio = ratio,
                optical = ratio == 1f || lens != null,
                equivalentFocalMm = source.equivalentFocalMm?.toInt()
                    ?: mainFocal?.let { (it * ratio).toInt() },
                aperture = source.aperture,
            )
        }.toMutableList()

        for (camera in openable.drop(1)) {
            if ((camera.jpegSizes.maxOfOrNull { it.size.megapixels } ?: 0.0) < MIN_USEFUL_MEGAPIXELS) continue
            val ratio = if (mainFocal != null) (camera.equivalentFocalMm ?: continue) / mainFocal else continue
            if (near(ratio, 1.0)) continue
            // A real lens beats a crop of the main one.
            options.removeAll { !it.optical && near(it.zoomRatio.toDouble(), ratio) }
            if (options.any { near(it.zoomRatio.toDouble(), ratio) }) continue
            options += LensOption(
                label(ratio.toFloat()), camera.id, null, ratio.toFloat(), true,
                camera.equivalentFocalMm?.toInt(), camera.aperture,
            )
        }
        return options.sortedBy { it.zoomRatio }
    }

    private fun near(a: Double, b: Double) = a / b in 0.75..1.33

    private fun label(ratio: Float): String {
        val tenths = Math.round(ratio * 10)
        return if (tenths % 10 == 0) "${tenths / 10}x" else "${tenths / 10}.${tenths % 10}x"
    }
}
