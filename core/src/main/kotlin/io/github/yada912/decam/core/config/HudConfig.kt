package io.github.yada912.decam.core.config

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Same shape and rules as card-scanner's ui_config.json, so one theme block works in both apps. */
@Serializable
data class HudConfig(
    val version: String = "1.0",
    val theme: ThemeConfig = ThemeConfig(),
    val typography: TypographyConfig = TypographyConfig(),
    val geometry: GeometryConfig = GeometryConfig(),
    val layout: LayoutConfig = LayoutConfig(),
    val monitoring: MonitoringConfig = MonitoringConfig(),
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
    val snapPills: List<String> = listOf("flash", "aspect", "ev"),
    val proPills: List<String> = DEFAULT_PRO_PILLS,
    val proDeck: List<String> = listOf("lut", "focus", "peaking", "zebra", "false_color", "scope", "guides", "audio"),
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
    val scope: String = "histogram",
    val guides: List<String> = listOf("2.39", "thirds"),
    val desqueeze: Float = 1f,
)

@Serializable
data class BehaviorConfig(
    val startupMode: String = "snap",
    val haptics: Boolean = true,
    val backgroundScanning: Boolean = true,
    val productLookup: Boolean = true,
    val mainsHz: Int = 50,
    val animationMs: Int = 120,
)

data class ConfigValidation(val config: HudConfig?, val errors: List<String>, val warnings: List<String>) {
    val isValid: Boolean get() = errors.isEmpty()
}

object HudConfigCodec {
    val PILLS = setOf(
        "flash", "aspect", "live", "ev", "fps", "shutter", "lens", "iso", "wb", "codec", "storage", "battery", "audio",
    )
    val DECK = setOf("lut", "focus", "wb", "peaking", "zebra", "false_color", "scope", "guides", "grid", "audio", "style")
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
        return validate(config)
    }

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
        }
        with(config.monitoring) {
            color("monitoring.peakingColor", peakingColor)
            range("monitoring.peakingThreshold", peakingThreshold, 0.01f, 1f)
            range("monitoring.zebraLowIre", zebraLowIre, 0f, 100f)
            range("monitoring.zebraHighIre", zebraHighIre, 0f, 109f)
            if (zebraLowIre >= zebraHighIre) errors += "monitoring.zebraLowIre must be below zebraHighIre"
            choice("monitoring.scope", scope, setOf("off", "histogram", "parade"))
            range("monitoring.desqueeze", desqueeze, 1f, 2f)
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
        ),
    )
}
