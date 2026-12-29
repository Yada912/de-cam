package io.github.yada912.decam.core.edit

/** The pages of the editor. [video] is false for tools that need one still picture to work on. */
enum class Tool(val label: String, val video: Boolean = true) {
    CAMERA("Camera"),
    LIGHT("Light"),
    CURVE("Curve"),
    COLOR("Colour"),
    MIX("Mixer"),
    GRADE("Grading"),
    DETAIL("Detail"),
    EFFECTS("Effects"),
    STYLE("Style"),
    CROP("Crop", video = false),
    MASKS("Masks", video = false),
    SPOTS("Spots", video = false),
}

enum class DialUnit { STOPS, PERCENT, DEGREES, MIRED, PIXELS }

/**
 * One number that can be changed. The editor draws its pages from this list, so a new dial needs no new screen.
 * [video] is false when the dial needs a map of the whole picture, which video does not have.
 */
class Dial(
    val key: String,
    val label: String,
    val tool: Tool,
    val min: Float,
    val max: Float,
    val default: Float = 0f,
    val unit: DialUnit = DialUnit.PERCENT,
    val group: String? = null,
    val video: Boolean = true,
) {
    /** The smallest change that a slow finger or a typed number can make. */
    val step: Float get() = when (unit) {
        DialUnit.STOPS -> 0.01f
        DialUnit.DEGREES -> if (max > 90) 1f else 0.1f
        DialUnit.PIXELS -> 0.1f
        else -> 1f
    }

    override fun toString() = key
}

/** The eight colour ranges of the mixer, with the hue each is centred on. */
enum class Band(val label: String, val hue: Float) {
    RED("Red", 0f), ORANGE("Orange", 30f), YELLOW("Yellow", 60f), GREEN("Green", 120f),
    AQUA("Aqua", 180f), BLUE("Blue", 240f), PURPLE("Purple", 280f), MAGENTA("Magenta", 320f),
}

enum class Zone(val label: String) { SHADOWS("Shadows"), MIDTONES("Midtones"), HIGHLIGHTS("Highlights"), ALL("Everything") }

object Dials {
    private fun percent(key: String, label: String, tool: Tool, group: String? = null, video: Boolean = true) =
        Dial(key, label, tool, -100f, 100f, group = group, video = video)

    private fun amount(key: String, label: String, tool: Tool, group: String? = null, default: Float = 0f) =
        Dial(key, label, tool, 0f, 100f, default, group = group)

    val ISO = Dial("iso", "ISO", Tool.CAMERA, -4f, 4f, unit = DialUnit.STOPS, group = "Exposure")
    val SHUTTER = Dial("shutter", "Shutter", Tool.CAMERA, -4f, 4f, unit = DialUnit.STOPS, group = "Exposure")
    val WARMTH = Dial("warmth", "Temperature", Tool.CAMERA, -150f, 150f, unit = DialUnit.MIRED, group = "White balance")
    val TINT = Dial("tint", "Tint", Tool.CAMERA, -50f, 50f, group = "White balance")
    val CORNERS = percent("corners", "Corner light", Tool.CAMERA, "Lens")
    val DISTORTION = percent("distortion", "Distortion", Tool.CAMERA, "Lens")
    val FRINGE_RED = percent("fringeRed", "Red fringe", Tool.CAMERA, "Lens")
    val FRINGE_BLUE = percent("fringeBlue", "Blue fringe", Tool.CAMERA, "Lens")

    val EXPOSURE = Dial("exposure", "Exposure", Tool.LIGHT, -5f, 5f, unit = DialUnit.STOPS)
    val CONTRAST = percent("contrast", "Contrast", Tool.LIGHT)
    val HIGHLIGHTS = percent("highlights", "Highlights", Tool.LIGHT)
    val SHADOWS = percent("shadows", "Shadows", Tool.LIGHT)
    val WHITES = percent("whites", "Whites", Tool.LIGHT)
    val BLACKS = percent("blacks", "Blacks", Tool.LIGHT)

    val VIBRANCE = percent("vibrance", "Vibrance", Tool.COLOR)
    val SATURATION = percent("saturation", "Saturation", Tool.COLOR)

    val TEXTURE = percent("texture", "Texture", Tool.DETAIL, "Presence")
    val CLARITY = percent("clarity", "Clarity", Tool.DETAIL, "Presence", video = false)
    val DEHAZE = percent("dehaze", "Dehaze", Tool.DETAIL, "Presence")
    val SHARPEN = amount("sharpen", "Amount", Tool.DETAIL, "Sharpening")
    val SHARPEN_RADIUS = Dial("sharpenRadius", "Radius", Tool.DETAIL, 0.5f, 3f, 1f, DialUnit.PIXELS, "Sharpening")
    val SHARPEN_MASK = amount("sharpenMask", "Edges only", Tool.DETAIL, "Sharpening")
    val NOISE = amount("noise", "Brightness", Tool.DETAIL, "Noise reduction")
    val NOISE_COLOR = amount("noiseColor", "Colour", Tool.DETAIL, "Noise reduction")

    val VIGNETTE = percent("vignette", "Vignette", Tool.EFFECTS, "Vignette")
    val VIGNETTE_SIZE = amount("vignetteSize", "Size", Tool.EFFECTS, "Vignette", 50f)
    val VIGNETTE_FEATHER = amount("vignetteFeather", "Feather", Tool.EFFECTS, "Vignette", 50f)
    val GRAIN = amount("grain", "Grain", Tool.EFFECTS, "Grain")
    val GRAIN_SIZE = amount("grainSize", "Size", Tool.EFFECTS, "Grain", 25f)

    val ANGLE = Dial("angle", "Straighten", Tool.CROP, -45f, 45f, unit = DialUnit.DEGREES)
    val VERTICAL = percent("vertical", "Vertical", Tool.CROP)
    val HORIZONTAL = percent("horizontal", "Horizontal", Tool.CROP)

    val GRADE_BALANCE = percent("gradeBalance", "Balance", Tool.GRADE, "Blend")
    val GRADE_BLEND = amount("gradeBlend", "Overlap", Tool.GRADE, "Blend", 50f)

    fun mixHue(b: Band) = byKey.getValue("mix.${b.name}.hue")
    fun mixSaturation(b: Band) = byKey.getValue("mix.${b.name}.saturation")
    fun mixLight(b: Band) = byKey.getValue("mix.${b.name}.light")
    fun gradeHue(z: Zone) = byKey.getValue("grade.${z.name}.hue")
    fun gradeSaturation(z: Zone) = byKey.getValue("grade.${z.name}.saturation")
    fun gradeLight(z: Zone) = byKey.getValue("grade.${z.name}.light")

    val ALL: List<Dial> = listOf(
        ISO, SHUTTER, WARMTH, TINT, CORNERS, DISTORTION, FRINGE_RED, FRINGE_BLUE,
        EXPOSURE, CONTRAST, HIGHLIGHTS, SHADOWS, WHITES, BLACKS, VIBRANCE, SATURATION,
    ) + Band.entries.flatMap {
        listOf(
            percent("mix.${it.name}.hue", "Hue", Tool.MIX, it.label),
            percent("mix.${it.name}.saturation", "Saturation", Tool.MIX, it.label),
            percent("mix.${it.name}.light", "Brightness", Tool.MIX, it.label),
        )
    } + Zone.entries.flatMap {
        listOf(
            Dial("grade.${it.name}.hue", "Hue", Tool.GRADE, 0f, 360f, unit = DialUnit.DEGREES, group = it.label),
            amount("grade.${it.name}.saturation", "Strength", Tool.GRADE, it.label),
            percent("grade.${it.name}.light", "Brightness", Tool.GRADE, it.label),
        )
    } + listOf(
        GRADE_BALANCE, GRADE_BLEND, TEXTURE, CLARITY, DEHAZE, SHARPEN, SHARPEN_RADIUS, SHARPEN_MASK, NOISE, NOISE_COLOR,
        VIGNETTE, VIGNETTE_SIZE, VIGNETTE_FEATHER, GRAIN, GRAIN_SIZE, ANGLE, VERTICAL, HORIZONTAL,
    )

    private val byKey = ALL.associateBy { it.key }

    operator fun get(key: String): Dial? = byKey[key]

    /** What one mask can change inside its area. The keys are the same as for the whole picture. */
    val MASK = listOf(EXPOSURE, CONTRAST, HIGHLIGHTS, SHADOWS, WARMTH, TINT, SATURATION, CLARITY)
}
