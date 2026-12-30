package io.github.yada912.decam.ui

import android.content.Context
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs

/** Outline icons on a 24-unit grid with one stroke width and round ends, as in card-scanner's registry. */
private val ICONS = mapOf(
    "bolt" to "M13,3 L6,13.5 H11.5 L11,21 L18,10.5 H12.5 Z",
    "gear" to "M4,7 H13 M17,7 H20 M4,17 H7 M11,17 H20 M15,5 a2,2 0 1,0 0.01,0 Z M9,15 a2,2 0 1,0 0.01,0 Z",
    "flip" to "M4,12 a8,8 0 0,1 13.7,-5.6 L20,8.5 M20,4 V8.5 H15.5 M20,12 a8,8 0 0,1 -13.7,5.6 L4,15.5 M4,20 V15.5 H8.5",
    "film" to "M5,5 H19 a1.5,1.5 0 0,1 1.5,1.5 V17.5 a1.5,1.5 0 0,1 -1.5,1.5 H5 a1.5,1.5 0 0,1 -1.5,-1.5 V6.5 A1.5,1.5 0 0,1 5,5 Z M8,5 V19 M16,5 V19 M3.5,12 H8 M16,12 H20.5",
    "camera" to "M5,7.5 H8 L9.5,5 H14.5 L16,7.5 H19 a1.5,1.5 0 0,1 1.5,1.5 V17.5 a1.5,1.5 0 0,1 -1.5,1.5 H5 a1.5,1.5 0 0,1 -1.5,-1.5 V9 A1.5,1.5 0 0,1 5,7.5 Z M12,10 a3.2,3.2 0 1,0 0.01,0 Z",
    "scan" to "M4,8 V5.5 A1.5,1.5 0 0,1 5.5,4 H8 M16,4 H18.5 A1.5,1.5 0 0,1 20,5.5 V8 M20,16 V18.5 A1.5,1.5 0 0,1 18.5,20 H16 M8,20 H5.5 A1.5,1.5 0 0,1 4,18.5 V16 M8,9 V15 M11,9 V15 M13.5,9 V15 M16,9 V15",
    "ev" to "M4,20 L20,4 M7.5,5 V11 M4.5,8 H10.5 M13.5,17 H19.5",
    "auto" to "M4,8 V4 H8 M16,4 H20 V8 M20,16 V20 H16 M8,20 H4 V16 M8.5,16 L12,7.5 L15.5,16 M9.8,13 H14.2",
    "clear_text" to "M4,7 V4.5 H14 V7 M9,4.5 V15 M7,15 H11 M4,19.5 H20 M16.5,8 V15 M14,11.5 H19",
    "aspect" to "M4,6 H20 V18 H4 Z M7.5,12.5 V15 H10 M16.5,11.5 V9 H14",
    "live" to "M12,9.5 a2.5,2.5 0 1,0 0.01,0 Z M12,6 a6,6 0 1,0 0.01,0 Z M12,2.7 a9.3,9.3 0 0,1 0.01,0 M18.6,5.4 h0.01 M21.3,12 h0.01 M18.6,18.6 h0.01 M12,21.3 h0.01 M5.4,18.6 h0.01 M2.7,12 h0.01 M5.4,5.4 h0.01",
    "style" to "M4,4 h0.01 M12,4 h0.01 M20,4 h0.01 M4,12 h0.01 M20,12 h0.01 M4,20 h0.01 M12,20 h0.01 M20,20 h0.01 M12,8.5 a3.5,3.5 0 1,0 0.01,0 Z",
    "timer" to "M12,6.5 a7,7 0 1,0 0.01,0 Z M12,10 V13.5 L14.5,15 M10,3 H14 M12,3 V6.5",
    "storage" to "M6,4 H15 L19,8 V20 H6 Z M9.5,4 V8 M12.5,4 V8",
    "screens" to "M3.5,4 H20.5 V20 H3.5 Z M6,13.5 H11 V17.5 H6 Z M13,13.5 H18 V17.5 H13 Z",
    "clipping" to "M12,4 L21,20 H3 Z M12,10 V14.5 M12,17.2 h0.01",
    "focus_map" to "M3,12 C6,6.5 18,6.5 21,12 C18,17.5 6,17.5 3,12 Z M12,9.5 a2.5,2.5 0 1,0 0.01,0 Z",
    "level" to "M3,12 H8 M16,12 H21 M12,9 a3,3 0 1,0 0.01,0 Z",
    "crosshair" to "M12,4 V10 M12,14 V20 M4,12 H10 M14,12 H20",
    "bracket" to "M4,7 H14 V17 H4 Z M10,4 H17 V14 M13,1.5 H20 V11",
    "close" to "M6,6 L18,18 M18,6 L6,18",
    "lut" to "M12,3 L20,7.5 V16.5 L12,21 L4,16.5 V7.5 Z M4,7.5 L12,12 L20,7.5 M12,12 V21",
    "focus" to "M4,8 V4 H8 M16,4 H20 V8 M20,16 V20 H16 M8,20 H4 V16 M12,9 a3,3 0 1,0 0.01,0 Z",
    "peaking" to "M3,18 L9,7 L13,14 L16,9.5 L21,18 Z",
    "zebra" to "M4,14 L14,4 M4,20 L20,4 M10,20 L20,10",
    "false_color" to "M12,4 a8,8 0 1,0 0.01,0 Z M12,4 V20 M12,8 H19 M12,12 H20 M12,16 H19",
    "scope" to "M4,20 V13 M8,20 V8 M12,20 V4 M16,20 V10 M20,20 V15",
    "guides" to "M4,5 H20 V19 H4 Z M4,8.5 H20 M4,15.5 H20",
    "grid" to "M4,4 H20 V20 H4 Z M9.3,4 V20 M14.7,4 V20 M4,9.3 H20 M4,14.7 H20",
    "audio" to "M12,3.5 a2.5,2.5 0 0,1 2.5,2.5 V11.5 a2.5,2.5 0 0,1 -5,0 V6 A2.5,2.5 0 0,1 12,3.5 Z M6.5,11 a5.5,5.5 0 0,0 11,0 M12,16.5 V20.5",
    "wb" to "M12,8 a4,4 0 1,0 0.01,0 Z M12,3 V4.5 M12,19.5 V21 M3,12 H4.5 M19.5,12 H21 M5.6,5.6 L6.7,6.7 M17.3,17.3 L18.4,18.4 M18.4,5.6 L17.3,6.7 M6.7,17.3 L5.6,18.4",
    "undo" to "M8,4.5 L4,8.5 L8,12.5 M4,8.5 H14 a5.5,5.5 0 0,1 0,11 H9",
    "redo" to "M16,4.5 L20,8.5 L16,12.5 M20,8.5 H10 a5.5,5.5 0 0,0 0,11 H15",
    "compare" to "M4,5 H20 V19 H4 Z M12,2.5 V21.5 M15,9 H17 M15,12 H17 M15,15 H17",
    "more" to "M5,12 h0.01 M12,12 h0.01 M19,12 h0.01",
    "play" to "M7,4.5 L19,12 L7,19.5 Z",
    "pause" to "M8,5 V19 M16,5 V19",
    "cut" to "M12,3 V21 M8,8 L4,12 L8,16 M16,8 L20,12 L16,16",
    "join" to "M12,3 V21 M4,8 L8,12 L4,16 M20,8 L16,12 L20,16",
    "trash" to "M5,7 H19 M9.5,7 V4.5 H14.5 V7 M7,7 L8,20 H16 L17,7",
    "gallery" to "M4,5 H20 V19 H4 Z M4,16 L9,11 L13,15 L15.5,12.5 L20,17 M15,8.5 h0.01",
    "search" to "M10.5,4.5 a6,6 0 1,0 0.01,0 Z M15,15 L20,20",
    "tag" to "M4,4 H12 L20,12 L12,20 L4,12 Z M8,8 h0.01",
    "note" to "M5,4 H19 V20 H5 Z M8.5,9 H15.5 M8.5,13 H15.5 M8.5,17 H12",
    "export" to "M12,4 V15 M7.5,10.5 L12,15 L16.5,10.5 M4,16 V20 H20 V16",
    "share" to "M12,15 V4 M7.5,8.5 L12,4 L16.5,8.5 M6,12 H4.5 V20 H19.5 V12 H18",
    "info" to "M12,3.5 a8.5,8.5 0 1,0 0.01,0 Z M12,11 V16.5 M12,7.8 h0.01",
    "check" to "M5,12.5 L10,17.5 L19,7",
    "cloud" to "M7,18 a4,4 0 0,1 -0.5,-7.9 a5.5,5.5 0 0,1 10.7,-1 a4.5,4.5 0 0,1 -0.2,8.9 Z",
    "folder" to "M3.5,6 H10 L12,8.5 H20.5 V19 H3.5 Z",
    "rotate" to "M19,12 a7,7 0 1,1 -2.5,-5.4 M17,2.5 V7 H12.5",
    "mirror" to "M12,3 V21 M9,7 L3.5,17 H9 Z M15,7 L20.5,17 H15 Z",
)

@Composable
fun HudIcon(name: String, tint: Color, size: Dp = 20.dp, description: String? = null) {
    val g = LocalHud.current.config.geometry
    val image = remember(name, g.iconStrokeDp) {
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(
            addPathNodes(ICONS[name] ?: ICONS.getValue("gear")),
            stroke = SolidColor(Color.White),
            strokeLineWidth = g.iconStrokeDp,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ).build()
    }
    Icon(image, description, Modifier.size(size * g.iconScale), tint)
}

/**
 * An Android view inside the screen, for pictures and video that are drawn on a surface of their own. On Android 10
 * and 11 a SurfaceView clears everything its canvas reaches, and Compose does not limit that by itself. Buttons
 * drawn before it then vanish and still take taps, so every such view has to go through here.
 */
@Composable
fun <T : View> Pane(factory: (Context) -> T, modifier: Modifier = Modifier, onRelease: (T) -> Unit = {}) =
    AndroidView(factory, modifier.clipToBounds(), onRelease = onRelease)

@Composable
fun Modifier.panel(color: Color? = null, border: Color? = null): Modifier {
    val hud = LocalHud.current
    val shape = RoundedCornerShape(hud.radius)
    return clip(shape).background(color ?: hud.surface).border(hud.line, border ?: hud.outline, shape)
}

/**
 * The one control both modes are built from. An unavailable control stays visible and dimmed, and
 * still takes the tap, so that it can say why it does not work on this phone.
 */
@Composable
fun Pill(
    text: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: String? = null,
    active: Boolean = false,
    available: Boolean = true,
    description: String? = text,
) {
    val hud = LocalHud.current
    val labels = hud.config.typography.labels
    Row(
        modifier.alpha(if (available) 1f else 0.4f).heightIn(min = hud.target).widthIn(min = hud.target)
            .panel(border = if (active) hud.accent else null).clickable(onClick = onClick).padding(horizontal = hud.pad),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val showIcon = icon != null && (labels != "text-only" || text == null)
        if (showIcon) HudIcon(icon, if (active) hud.accent else hud.text, description = description)
        if (text != null && (labels != "icon-only" || !showIcon)) {
            if (showIcon) Spacer(Modifier.width(6.dp))
            Text(text, style = hud.label, color = if (active) hud.accent else hud.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A telemetry cell: small caption, tabular value. Tapping one opens its ruler below the bar. */
@Composable
fun Cell(caption: String, value: String, active: Boolean, available: Boolean, onClick: () -> Unit) {
    val hud = LocalHud.current
    Column(
        Modifier.alpha(if (available) 1f else 0.4f).heightIn(min = hud.target).widthIn(min = 58.dp)
            .panel(border = if (active) hud.accent else null).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(caption, style = hud.caption, maxLines = 1)
        Text(value, style = hud.number, color = if (active) hud.accent else hud.text, maxLines = 1)
    }
}

/** A tick wheel that settles on its values. Each value passed is one haptic tick and one [onSelect]. */
@Composable
fun Ruler(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val hud = LocalHud.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val state = rememberLazyListState(selected.coerceIn(0, options.lastIndex.coerceAtLeast(0)))
    // The padding puts offset 0 in the middle, so the item nearest to 0 is the one under the needle.
    val centred by remember { derivedStateOf { state.layoutInfo.visibleItemsInfo.minByOrNull { abs(it.offset) }?.index } }
    val select by rememberUpdatedState(onSelect)
    LaunchedEffect(state) {
        snapshotFlow { centred }.drop(1).collect {
            if (it == null || !state.isScrollInProgress) return@collect
            if (hud.config.behavior.haptics) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            select(it)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(60.dp).panel()) {
        val item = 68.dp
        LazyRow(
            state = state,
            flingBehavior = rememberSnapFlingBehavior(state),
            contentPadding = PaddingValues(horizontal = (maxWidth - item) / 2),
        ) {
            itemsIndexed(options) { i, text ->
                Column(
                    Modifier.width(item).height(60.dp).clickable { scope.launch { state.animateScrollToItem(i) } },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly,
                ) {
                    Box(Modifier.size(1.5.dp, if (i == centred) 16.dp else 9.dp).background(if (i == centred) hud.accent else hud.focus))
                    Text(text, style = hud.number, color = if (i == centred) hud.text else hud.dim, maxLines = 1)
                }
            }
        }
    }
}
