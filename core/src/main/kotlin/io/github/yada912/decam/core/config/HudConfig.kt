package io.github.yada912.decam.core.config

import io.github.yada912.decam.core.audio.SoundChain
import io.github.yada912.decam.core.audio.SoundConfig
import io.github.yada912.decam.core.capture.LongExposureLook
import io.github.yada912.decam.core.capture.LongExposures
import io.github.yada912.decam.core.frame.DualConfig
import io.github.yada912.decam.core.library.Album
import io.github.yada912.decam.core.monitor.MonitorKind
import io.github.yada912.decam.core.monitor.MonitorLayout
import io.github.yada912.decam.core.style.PhotoStyle
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Same shape and rules as card-scanner's ui_config.json, so one theme block works in both apps. */
@Serializable
data class HudConfig(
    val version: String = HudConfigCodec.VERSION,
    val theme: ThemeConfig = ThemeConfig(),
    val typography: TypographyConfig = TypographyConfig(),
    val geometry: GeometryConfig = GeometryConfig(),
    val layout: LayoutConfig = LayoutConfig(),
    val monitoring: MonitoringConfig = MonitoringConfig(),
    val style: StyleConfig = StyleConfig(),
    val capture: CaptureConfig = CaptureConfig(),
    val audio: SoundConfig = SoundConfig(),
    val dual: DualConfig = DualConfig(),
    val storage: StorageConfig = StorageConfig(),
    val focus: FocusConfig = FocusConfig(),
    val auto: AutoConfig = AutoConfig(),
    val behavior: BehaviorConfig = BehaviorConfig(),
)

@Serializable
data class ThemeConfig(
    val background: String = "#000000",
    val surface: String = "#111111",
    val outline: String = "#333333",
    val outlineFocus: String = "#888888",
    val textPrimary: String = "#FFFFFF",
    val textSecondary: String = "#8E8E93",
    val accent: String = "#FF453A",
    val error: String = "#FF453A",
    val warning: String = "#FFB300",
)

@Serializable
data class TypographyConfig(
    val sansFont: String = "Inter",
    val monoFont: String = "JetBrains Mono",
    val textScale: Float = 1f,
    val monoScale: Float = 1f,
    val monoTelemetry: Boolean = true,
    val labels: String = "icon+text",
)

@Serializable
data class GeometryConfig(
    val buttonScale: Float = 1f,
    val cornerRadiusDp: Float = 12f,
    val outlineWidthDp: Float = 1f,
    val controlPaddingDp: Float = 10f,
    val iconStrokeDp: Float = 1.75f,
    val iconScale: Float = 1f,
)

@Serializable
data class LayoutConfig(
    val topDensity: String = "balanced",
    val bottomDensity: String = "balanced",
    val snapPills: List<String> = listOf("auto", "flash", "clear_text", "style", "aspect", "ev", "timer", "audio", "storage"),
    val proPills: List<String> = DEFAULT_PRO_PILLS,
    val proDeck: List<String> = listOf("auto", "screens", "lut", "focus", "peaking", "zebra", "clipping", "focus_map", "false_color", "level", "guides", "bracket", "timer", "clear_text", "audio"),
    /** The modes in the strip under the shutter, in order. */
    val modes: List<String> = HudConfigCodec.MODES.toList(),
    val leftHanded: Boolean = false,
    val historyMode: String = "list",
)

private val DEFAULT_PRO_PILLS = listOf("fps", "shutter", "lens", "iso", "wb", "codec", "storage")

@Serializable
data class MonitoringConfig(
    val peakingColor: String = "#FF453A",
    val peakingThreshold: Float = 0.12f,
    val zebraLowIre: Float = 70f,
    val zebraHighIre: Float = 95f,
    /** The small screens over the Pro viewfinder, in order. */
    val screens: List<String> = listOf("histogram", "peaking", "clipping", "focus_map"),
    val screenSize: String = "small",
    val screenPosition: String = "bottom",
    /** Below the first and from the second on, a pixel counts as lost to black or to white. */
    val clipLowIre: Float = 1f,
    val clipHighIre: Float = 99f,
    /** Magnification of the zoom screen. */
    val zoom: Float = 4f,
    val crosshair: Boolean = false,
    val guides: List<String> = listOf("2.39", "thirds"),
    val desqueeze: Float = 1f,
)

@Serializable
data class StyleConfig(
    val current: PhotoStyle = PhotoStyle(),
    /** Looks the user saved, shown after the built-in ones. */
    val saved: List<PhotoStyle> = emptyList(),
    val inPro: Boolean = false,
    /** Saves the picture without its style as well. */
    val keepOriginal: Boolean = false,
)

@Serializable
data class CaptureConfig(
    val timerSeconds: Int = 0,
    val aspect: String = "4:3",
    val jpegQuality: Int = 95,
    /** Stops between bracketed photos. */
    val bracketStops: Float = 2f,
    val bracketFrames: Int = 3,
    val longSeconds: Double = 10.0,
    val longLook: LongExposureLook = LongExposureLook.SMOOTH,
    /** Extra light for a long exposure, in stops. The night look sets its own when this is 0. */
    val longEv: Float = 0f,
    val lapseSpeed: Int = 30,
    val slowSpeed: Float = 0.5f,
    val sweepDegrees: Int = 180,
    val panoramaSize: String = "auto",
    /** Makes writing in photos easier to read. */
    val clearText: Boolean = false,
)

@Serializable
data class AutoConfig(
    /** In Snap the camera reads the scene and sets itself up. */
    val enabled: Boolean = true,
    /** Pro stays a plain camera unless this is on. Anything set by hand stays as it was set. */
    val inPro: Boolean = false,
)

@Serializable
data class StorageConfig(
    /** Space that photos and video never touch. */
    val reserveMb: Int = 500,
    /** The folder under DCIM and Movies that new files go to. */
    val album: String = Album.DEFAULT,
    /** A folder that gets a copy of each new photo, as Android's address for it. Empty for none. */
    val copyFolder: String = "",
    /** Sends each new photo to the user's own Google Drive. Off until the user connects it. */
    val drive: Boolean = false,
    val driveWifiOnly: Boolean = true,
    /** Copies videos and sound as well as photos. */
    val copyVideos: Boolean = false,
)

@Serializable
data class FocusConfig(
    /** Automatic focus prefers faces, where the phone can find them. */
    val faces: Boolean = true,
    val showFaces: Boolean = true,
    /** How long a tapped point holds before automatic focus returns. 0 keeps it until the next tap or mode. */
    val tapSeconds: Int = 5,
)

@Serializable
data class BehaviorConfig(
    val startupMode: String = "snap",
    val haptics: Boolean = true,
    val backgroundScanning: Boolean = true,
    val productLookup: Boolean = true,
    val mainsHz: Int = 50,
    val animationMs: Int = 120,
    /** Opens the editor as soon as a photo is saved. */
    val editAfterPhoto: Boolean = true,
)

data class ConfigValidation(val config: HudConfig?, val errors: List<String>, val warnings: List<String>) {
    val isValid: Boolean get() = errors.isEmpty()
}

object HudConfigCodec {
    const val VERSION = "1.1"
    val PILLS = setOf(
        "flash", "aspect", "live", "ev", "fps", "shutter", "lens", "iso", "wb", "codec", "storage", "battery", "audio", "style", "timer", "auto", "clear_text",
    )
    val DECK = setOf("lut", "focus", "wb", "peaking", "zebra", "false_color", "clipping", "focus_map", "screens", "level", "crosshair", "bracket", "timer", "guides", "grid", "audio", "style", "auto", "clear_text")
    val MODES = linkedSetOf("photo", "video", "scan", "audio", "dual", "pano", "sphere", "long", "lapse", "slomo")
    val ASPECTS = linkedMapOf("4:3" to null, "3:2" to 1.5f, "16:9" to 16f / 9, "1:1" to 1f)
    val DENSITIES = setOf("ultra-clean", "balanced", "full-telemetry")
    private val HEX = Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(config: HudConfig): String = json.encodeToString(config)

    fun decode(raw: String): ConfigValidation {
        val config = runCatching { json.decodeFromString<HudConfig>(raw) }.getOrElse {
            return ConfigValidation(null, listOf("JSON error: ${it.message?.lineSequence()?.first() ?: "invalid"}"), emptyList())
        }
        return validate(upgrade(config))
    }

    /** A saved file lists its buttons, so ones that came later have to be added once. */
    private fun upgrade(c: HudConfig) = if (c.version != "1.0") c else c.copy(
        version = VERSION,
        layout = c.layout.copy(snapPills = listOf("auto", "clear_text") + c.layout.snapPills, proDeck = listOf("auto", "clear_text") + c.layout.proDeck),
    )

    /** All problems at once, so a hand-edited file does not have to be fixed one line at a time. */
    fun validate(config: HudConfig): ConfigValidation {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        fun color(path: String, value: String) {
            if (!HEX.matches(value)) errors += "$path must be #RRGGBB or #AARRGGBB (got '$value')"
        }
        fun range(path: String, value: Float, min: Float, max: Float) {
            if (value.isNaN() || value < min || value > max) errors += "$path must be between $min and $max"
        }
        fun choice(path: String, value: String, allowed: Set<String>) {
            if (value !in allowed) errors += "$path must be one of $allowed"
        }
        with(config.theme) {
            color("theme.background", background)
            color("theme.surface", surface)
            color("theme.outline", outline)
            color("theme.outlineFocus", outlineFocus)
            color("theme.textPrimary", textPrimary)
            color("theme.textSecondary", textSecondary)
            color("theme.accent", accent)
            color("theme.error", error)
            color("theme.warning", warning)
        }
        with(config.typography) {
            range("typography.textScale", textScale, 0.8f, 1.5f)
            range("typography.monoScale", monoScale, 0.8f, 1.5f)
            choice("typography.labels", labels, setOf("icon-only", "text-only", "icon+text"))
        }
        with(config.geometry) {
            range("geometry.buttonScale", buttonScale, 0.8f, 1.4f)
            range("geometry.cornerRadiusDp", cornerRadiusDp, 0f, 24f)
            range("geometry.outlineWidthDp", outlineWidthDp, 0.5f, 2.5f)
            range("geometry.controlPaddingDp", controlPaddingDp, 4f, 24f)
            range("geometry.iconStrokeDp", iconStrokeDp, 1f, 3f)
            range("geometry.iconScale", iconScale, 0.8f, 1.5f)
        }
        with(config.layout) {
            choice("layout.topDensity", topDensity, DENSITIES)
            choice("layout.bottomDensity", bottomDensity, DENSITIES)
            choice("layout.historyMode", historyMode, setOf("list", "grid"))
            fun items(path: String, values: List<String>, known: Set<String>) {
                (values.toSet() - known).forEach { warnings += "$path: '$it' is unknown and will be ignored" }
            }
            items("layout.snapPills", snapPills, PILLS)
            items("layout.proPills", proPills, PILLS)
            items("layout.proDeck", proDeck, DECK)
            items("layout.modes", modes, MODES)
            if (modes.none { it in MODES }) errors += "layout.modes needs at least one of $MODES"
        }
        with(config.monitoring) {
            color("monitoring.peakingColor", peakingColor)
            range("monitoring.peakingThreshold", peakingThreshold, 0.01f, 1f)
            range("monitoring.zebraLowIre", zebraLowIre, 0f, 100f)
            range("monitoring.zebraHighIre", zebraHighIre, 0f, 109f)
            if (zebraLowIre >= zebraHighIre) errors += "monitoring.zebraLowIre must be below zebraHighIre"
            choice("monitoring.screenSize", screenSize, MonitorLayout.SIZES.keys)
            choice("monitoring.screenPosition", screenPosition, setOf("top", "bottom"))
            (screens.filter { MonitorKind.of(it) == null }).forEach { warnings += "monitoring.screens: '$it' is unknown and will be ignored" }
            range("monitoring.clipLowIre", clipLowIre, 0f, 20f)
            range("monitoring.clipHighIre", clipHighIre, 80f, 100f)
            range("monitoring.zoom", zoom, 2f, 10f)
            range("monitoring.desqueeze", desqueeze, 1f, 2f)
        }
        (config.style.saved + config.style.current).forEach { s ->
            listOf("tone" to s.tone, "color" to s.color, "warmth" to s.warmth).forEach { (n, v) -> range("style '${s.name}' $n", v, -1f, 1f) }
            listOf("intensity" to s.intensity, "grain" to s.grain).forEach { (n, v) -> range("style '${s.name}' $n", v, 0f, 1f) }
        }
        with(config.capture) {
            range("capture.timerSeconds", timerSeconds.toFloat(), 0f, 60f)
            choice("capture.aspect", aspect, ASPECTS.keys)
            range("capture.jpegQuality", jpegQuality.toFloat(), 50f, 100f)
            range("capture.bracketStops", bracketStops, 0.3f, 4f)
            if (bracketFrames != 3 && bracketFrames != 5) errors += "capture.bracketFrames must be 3 or 5"
            if (!(longSeconds >= 0.1 && longSeconds <= LongExposures.MAX_SECONDS)) errors += "capture.longSeconds must be between 0.1 and ${LongExposures.MAX_SECONDS}"
            range("capture.longEv", longEv, -4f, 4f)
            range("capture.lapseSpeed", lapseSpeed.toFloat(), 2f, 3600f)
            range("capture.slowSpeed", slowSpeed, 0.4f, 1f)
            range("capture.sweepDegrees", sweepDegrees.toFloat(), 60f, 360f)
            choice("capture.panoramaSize", panoramaSize, setOf("small", "auto", "large"))
        }
        range("focus.tapSeconds", config.focus.tapSeconds.toFloat(), 0f, 60f)
        with(config.audio) {
            choice("audio.source", source, setOf("camera", "voice", "raw"))
            choice("audio.format", format, setOf("wav24", "wav16", "m4a"))
            range("audio.gainDb", gainDb, -24f, 30f)
            if (lowCutHz != 0) range("audio.lowCutHz", lowCutHz.toFloat(), 20f, 1000f)
            if (highCutHz != 0) range("audio.highCutHz", highCutHz.toFloat(), 1000f, 20_000f)
            if (bands.size != SoundChain.BANDS.size) errors += "audio.bands needs ${SoundChain.BANDS.size} values, for ${SoundChain.BANDS} Hz"
            bands.forEach { range("audio.bands", it, -12f, 12f) }
        }
        with(config.dual) {
            choice("dual.layout", layout, setOf("corner", "split"))
            choice("dual.corner", corner, setOf("top-left", "top-right", "bottom-left", "bottom-right"))
            range("dual.size", size, 0.2f, 0.45f)
        }
        with(config.storage) {
            range("storage.reserveMb", reserveMb.toFloat(), 100f, 20_000f)
            Album.problem(album)?.let { errors += "storage.album $it" }
            if (copyFolder.isNotEmpty() && !copyFolder.startsWith("content://")) errors += "storage.copyFolder must be chosen in Settings"
        }
        with(config.behavior) {
            choice("behavior.startupMode", startupMode, setOf("snap", "pro"))
            if (mainsHz != 50 && mainsHz != 60) errors += "behavior.mainsHz must be 50 or 60"
            range("behavior.animationMs", animationMs.toFloat(), 0f, 300f)
        }
        return ConfigValidation(if (errors.isEmpty()) normalize(config) else null, errors, warnings)
    }

    private fun normalize(config: HudConfig) = config.copy(
        layout = config.layout.copy(
            snapPills = config.layout.snapPills.filter { it in PILLS }.distinct(),
            proPills = config.layout.proPills.filter { it in PILLS }.distinct(),
            proDeck = config.layout.proDeck.filter { it in DECK }.distinct(),
            modes = config.layout.modes.filter { it in MODES }.distinct(),
        ),
        monitoring = config.monitoring.copy(screens = config.monitoring.screens.filter { MonitorKind.of(it) != null }.distinct()),
    )
}
