package io.github.yada912.decam.core.edit

import io.github.yada912.decam.core.style.PhotoStyle
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** A point on a curve or on the picture, 0..1. */
@Serializable
data class Point(val x: Float, val y: Float)

/** Part of the picture that is kept, 0..1 of the turned picture. */
@Serializable
data class Crop(
    val left: Float = 0f, val top: Float = 0f, val width: Float = 1f, val height: Float = 1f,
    /** Quarter turns clockwise. */
    val turns: Int = 0,
    val flip: Boolean = false,
)

@Serializable
enum class MaskKind(val label: String) { LINEAR("Gradient"), RADIAL("Circle"), BRUSH("Brush") }

/** [radius] is a share of the picture's long side. */
@Serializable
data class Stroke(val points: List<Point>, val radius: Float, val erase: Boolean = false)

/**
 * An area with its own changes. Places are 0..1 of the upright, uncropped picture, so cropping later moves nothing.
 * A gradient is full at [from] and gone at [to]. A circle has its centre at [from], and [to] is the corner of the box around it.
 * [low] and [high] limit the area to a range of brightness.
 */
@Serializable
data class Mask(
    val kind: MaskKind,
    val from: Point = Point(0.5f, 0.25f),
    val to: Point = Point(0.5f, 0.6f),
    val strokes: List<Stroke> = emptyList(),
    val feather: Float = 0.5f,
    val invert: Boolean = false,
    val low: Float = 0f,
    val high: Float = 1f,
    val values: Map<String, Float> = emptyMap(),
) {
    operator fun get(dial: Dial): Float = values[dial.key] ?: 0f
    fun with(dial: Dial, value: Float) = copy(values = values.changed(dial, value))
}

/** Covers the circle at [at] with the picture at [from], matched in brightness and colour. [radius] is a share of the long side. */
@Serializable
data class Spot(val at: Point, val from: Point, val radius: Float)

@Serializable
enum class Channel(val label: String) { ALL("All"), RED("Red"), GREEN("Green"), BLUE("Blue") }

/**
 * Everything that was done to a picture, as numbers. The picture itself is never changed, so every step can be
 * taken back at any time. Only values that differ from their default are kept.
 */
@Serializable
data class Recipe(
    val values: Map<String, Float> = emptyMap(),
    val curves: Map<Channel, List<Point>> = emptyMap(),
    val style: PhotoStyle = PhotoStyle(),
    val lut: String? = null,
    val lutStrength: Float = 1f,
    val crop: Crop = Crop(),
    val masks: List<Mask> = emptyList(),
    val spots: List<Spot> = emptyList(),
    /** Start from the sensor data in place of the finished JPEG. */
    val raw: Boolean = false,
) {
    val isNeutral: Boolean get() = this == Recipe()

    operator fun get(dial: Dial): Float = (values[dial.key] ?: dial.default).coerceIn(dial.min, dial.max)
    fun with(dial: Dial, value: Float) = copy(values = values.changed(dial, value))
    fun reset(tool: Tool): Recipe {
        val rest = copy(values = values.filterKeys { Dials[it]?.tool != tool })
        return when (tool) {
            Tool.CURVE -> rest.copy(curves = emptyMap())
            Tool.STYLE -> rest.copy(style = PhotoStyle(), lut = null, lutStrength = 1f)
            Tool.CROP -> rest.copy(crop = Crop())
            Tool.MASKS -> rest.copy(masks = emptyList())
            Tool.SPOTS -> rest.copy(spots = emptyList())
            else -> rest
        }
    }

    fun touches(tool: Tool): Boolean = this != reset(tool)

    /** The look alone. Crop, masks and spots belong to one picture and make no sense on another. */
    fun look() = copy(
        values = values.filterKeys { Dials[it]?.tool != Tool.CROP }, crop = Crop(), masks = emptyList(), spots = emptyList(), raw = false,
    )

    /** Puts the look of [other] on this picture and keeps the crop, masks and spots that are here. */
    fun withLook(other: Recipe) = other.look().let { o ->
        o.copy(values = o.values + values.filterKeys { Dials[it]?.tool == Tool.CROP }, crop = crop, masks = masks, spots = spots, raw = raw)
    }

    fun toJson(): String = JSON.encodeToString(this)

    companion object {
        /** The mask texture has four channels. */
        const val MAX_MASKS = 4
        const val MAX_SPOTS = 12
        internal val JSON = Json { ignoreUnknownKeys = true }

        fun fromJson(text: String): Recipe? = runCatching { JSON.decodeFromString<Recipe>(text) }.getOrNull()
    }
}

private fun Map<String, Float>.changed(dial: Dial, value: Float): Map<String, Float> {
    val v = if (value.isFinite()) value.coerceIn(dial.min, dial.max) else dial.default
    return if (v == dial.default) this - dial.key else this + (dial.key to v)
}

/** Steps back and forward. A drag is one step, however many values it passed. */
class History<T>(start: T, private val limit: Int = 100) {
    private val past = ArrayDeque<T>()
    private val future = ArrayDeque<T>()
    private var open: Any? = null

    var now: T = start
        private set
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    /** Changes with the same [gesture] in a row become one step. Null always starts a new one. */
    fun set(value: T, gesture: Any? = null) {
        if (value == now) return
        if (gesture == null || gesture != open) {
            past.addLast(now)
            if (past.size > limit) past.removeFirst()
        }
        open = gesture
        future.clear()
        now = value
    }

    fun endGesture() {
        open = null
    }

    fun undo() = move(past, future)
    fun redo() = move(future, past)

    private fun move(from: ArrayDeque<T>, to: ArrayDeque<T>) {
        open = null
        val next = from.removeLastOrNull() ?: return
        to.addLast(now)
        now = next
    }
}
