package io.github.yada912.decam.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.yada912.decam.core.config.HudConfig
import io.github.yada912.decam.core.library.MarkColor

/** Every visual value comes from hud_config.json. Nothing below this file should name a colour or a radius. */
@Immutable
class Hud(val config: HudConfig) {
    val background = color(config.theme.background)
    val surface = color(config.theme.surface)
    val outline = color(config.theme.outline)
    val focus = color(config.theme.outlineFocus)
    val text = color(config.theme.textPrimary)
    val dim = color(config.theme.textSecondary)
    val accent = color(config.theme.accent)
    val onAccent = if (accent.luminance() > 0.45f) Color.Black else Color.White
    val warning = color(config.theme.warning)

    /** Red, green and blue mean the colour itself in curves and histograms, so a theme does not change them. */
    val channels = listOf(Color(0xFFFF5A52), Color(0xFF3DDC84), Color(0xFF4D9BFF))

    /** A red label has to look red in every theme too. */
    fun mark(c: MarkColor) = when (c) {
        MarkColor.RED -> Color(0xFFFF453A)
        MarkColor.ORANGE -> Color(0xFFFF9F0A)
        MarkColor.YELLOW -> Color(0xFFFFD60A)
        MarkColor.GREEN -> Color(0xFF30D158)
        MarkColor.BLUE -> Color(0xFF3B9DFF)
        MarkColor.PURPLE -> Color(0xFFBF5AF2)
    }

    val radius: Dp = config.geometry.cornerRadiusDp.dp
    val line: Dp = config.geometry.outlineWidthDp.dp
    val pad: Dp = config.geometry.controlPaddingDp.dp

    /** A smaller button scale tightens the look but never the touch target. */
    val target: Dp = (44 * config.geometry.buttonScale).coerceAtLeast(44f).dp

    private val textScale = config.typography.textScale
    val label = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = (12 * textScale).sp, color = text)
    val body = label.copy(fontWeight = FontWeight.Normal, fontSize = (14 * textScale).sp, lineHeight = (20 * textScale).sp)
    val title = label.copy(fontWeight = FontWeight.SemiBold, fontSize = (17 * textScale).sp)
    val caption = label.copy(fontSize = (9.5f * textScale).sp, letterSpacing = 0.5.sp, color = dim)
    val number = label.copy(
        fontFamily = if (config.typography.monoTelemetry) FontFamily.Monospace else FontFamily.SansSerif,
        fontFeatureSettings = "tnum",
        fontSize = (12.5f * textScale * config.typography.monoScale).sp,
    )

    companion object {
        /** The codec has already checked the format: #RRGGBB or #AARRGGBB. */
        fun color(hex: String): Color {
            val v = hex.removePrefix("#")
            return Color(if (v.length == 6) 0xFF000000L or v.toLong(16) else v.toLong(16))
        }
    }
}

val LocalHud = staticCompositionLocalOf { Hud(HudConfig()) }

@Composable
fun DeCamTheme(config: HudConfig, content: @Composable () -> Unit) {
    val hud = remember(config) { Hud(config) }
    CompositionLocalProvider(LocalHud provides hud) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                primary = hud.accent, onPrimary = hud.onAccent, background = hud.background, onBackground = hud.text,
                surface = hud.surface, onSurface = hud.text, outline = hud.outline, surfaceTint = Color.Transparent,
            ),
            content = content,
        )
    }
}
