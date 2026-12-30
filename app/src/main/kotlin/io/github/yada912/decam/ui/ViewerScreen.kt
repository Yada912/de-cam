package io.github.yada912.decam.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.yada912.decam.GalleryModel
import io.github.yada912.decam.core.library.LibraryItem
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/** One photo or video that fills the screen. Swipe for the next one, and tap "Edit" to work on it. */
@Composable
internal fun Viewer(model: GalleryModel, actions: Actions, sheet: Sheet?) {
    val hud = LocalHud.current
    val items = model.shown
    val at = items.indexOfFirst { it.uri == model.viewing }
    if (at < 0) {
        // Just saved and not listed yet, or gone meanwhile.
        LaunchedEffect(model.loaded, items) {
            if (!model.loaded) return@LaunchedEffect
            delay(1_500)
            model.viewing = null
        }
        return
    }
    val pager = rememberPagerState(at) { model.shown.size }
    var zoomed by remember { mutableStateOf(false) }
    var bars by remember { mutableStateOf(true) }
    // The list can change while a photo is open, so the photo leads and the page follows, unless a finger moves it.
    LaunchedEffect(model.viewing, items) { if (pager.settledPage != at && !pager.isScrollInProgress) pager.scrollToPage(at) }
    LaunchedEffect(pager) {
        var last = pager.settledPage
        snapshotFlow { pager.settledPage }.collect { page ->
            if (page != last) model.shown.getOrNull(page)?.let { model.viewing = it.uri }
            last = page
        }
    }
    Box(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { model.shown.getOrNull(it)?.uri ?: it }, userScrollEnabled = !zoomed, pageSpacing = 12.dp) { page ->
            val item = model.shown.getOrNull(page) ?: return@HorizontalPager
            val here = page == pager.settledPage
            if (item.isVideo) Film(model, item, here) { bars = !bars }
            else ZoomPicture(model, item, here, { if (here) zoomed = it }) { bars = !bars }
        }
        if (bars) {
            val item = items[at]
            val mark = model.marks[item.uri]
            val shade = hud.background.copy(alpha = 0.6f)
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(shade).padding(8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Pill(null, { model.viewing = null }, icon = "close", description = "Back to all photos")
                Column(Modifier.weight(1f)) {
                    Text(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.time)), style = hud.body, maxLines = 1)
                    Text("${at + 1} of ${items.size}" + mark?.labels?.takeIf { it.isNotEmpty() }?.joinToString(prefix = "  ").orEmpty(), style = hud.label, color = hud.dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                mark?.color?.let { Box(Modifier.size(16.dp).background(hud.mark(it), CircleShape).semantics { contentDescription = "${it.label} label" }) }
                Pill(null, { actions.sheet(Sheet.DETAILS) }, icon = "info", description = "Details", active = sheet == Sheet.DETAILS)
            }
            if (sheet == null) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(shade).padding(8.dp), Arrangement.spacedBy(8.dp)) {
                mark?.note?.takeIf { it.isNotBlank() }?.let { Text(it, style = hud.body, maxLines = 3, overflow = TextOverflow.Ellipsis) }
                Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
                    // A raw file without its photo cannot be opened by the editor.
                    Pill("Edit", { if (item.isRaw) model.message = "The editor needs the JPEG that belongs to this raw file" else actions.edit(Uri.parse(item.uri)) }, icon = "level", active = true, available = !item.isRaw)
                    Pill("Label", { actions.sheet(Sheet.MARKS) }, icon = "tag")
                    Pill("Export", { actions.sheet(Sheet.EXPORT) }, icon = "export")
                    Pill("Share", actions.share, icon = "share")
                    actions.drive?.let { Pill("To Drive", it, icon = "cloud") }
                    Pill("Remove", { actions.sheet(Sheet.REMOVE) }, icon = "trash")
                }
            }
        }
    }
}

/** Pinch, drag and double-tap. A sharper copy is loaded when it is enlarged, so swiping stays light. */
@Composable
private fun ZoomPicture(model: GalleryModel, item: LibraryItem, here: Boolean, zoomed: (Boolean) -> Unit, tap: () -> Unit) {
    val hud = LocalHud.current
    var picture by remember(item.uri) { mutableStateOf(model.cached(item)) }
    var failed by remember(item.uri) { mutableStateOf(false) }
    var zoom by remember(item.uri) { mutableFloatStateOf(1f) }
    var shift by remember(item.uri) { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val large = zoom > 1.2f
    LaunchedEffect(item.uri, box, large, here) {
        if (box == IntSize.Zero) return@LaunchedEffect
        val side = if (large) LARGE_SIDE else maxOf(box.width, box.height).coerceAtMost(LARGE_SIDE)
        if ((picture?.longSide ?: 0) >= minOf(side, maxOf(item.width, item.height).takeIf { it > 0 } ?: side)) return@LaunchedEffect
        val new = model.library.picture(item, side)
        if (new != null) picture = new else if (picture == null) failed = true
    }
    LaunchedEffect(here) { if (!here) { zoom = 1f; shift = Offset.Zero } }
    LaunchedEffect(zoom > 1.01f, here) { zoomed(zoom > 1.01f) }
    // How far the picture reaches past the screen, on each side.
    fun limited(z: Float, to: Offset): Offset {
        val p = picture ?: return Offset.Zero
        val fit = minOf(box.width.toFloat() / p.width, box.height.toFloat() / p.height)
        val x = ((p.width * fit * z - box.width) / 2).coerceAtLeast(0f)
        val y = ((p.height * fit * z - box.height) / 2).coerceAtLeast(0f)
        return Offset(to.x.coerceIn(-x, x), to.y.coerceIn(-y, y))
    }
    /** Keeps the point under the fingers where it is. */
    fun scale(to: Float, at: Offset, pan: Offset = Offset.Zero) {
        val z = to.coerceIn(1f, 12f)
        val from = at - Offset(box.width / 2f, box.height / 2f)
        shift = limited(z, from - (from - shift) * (z / zoom) + pan)
        zoom = z
    }
    Box(
        Modifier.fillMaxSize().clipToBounds().onSizeChanged { box = it }
            .semantics { contentDescription = "${describe(item, model.marks[item.uri])}. Pinch to zoom, swipe for the next one." }
            .pointerInput(item.uri) { detectTapGestures(onDoubleTap = { if (zoom > 1.01f) scale(1f, it) else scale(3f, it) }, onTap = { tap() }) }
            .pointerInput(item.uri) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val e = awaitPointerEvent()
                        if (e.changes.count { it.pressed } > 1 || zoom > 1.01f) {
                            val centre = e.calculateCentroid(useCurrent = false)
                            if (centre != Offset.Unspecified) scale(zoom * e.calculateZoom(), centre, e.calculatePan())
                            e.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (e.changes.any { it.pressed })
                }
            },
        Alignment.Center,
    ) {
        picture?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = shift.x; translationY = shift.y }, contentScale = ContentScale.Fit)
        }
        if (failed) Text("This picture cannot be shown", style = hud.body, color = hud.dim)
    }
}

private val Bitmap.longSide get() = maxOf(width, height)

/** About 50 MB of memory for one photo, which is as much as a small phone can spare. */
private const val LARGE_SIDE = 4096

/** A still picture until it is played, so that swiping past videos opens no decoder. */
@Composable
private fun Film(model: GalleryModel, item: LibraryItem, here: Boolean, tap: () -> Unit) {
    val hud = LocalHud.current
    var still by remember(item.uri) { mutableStateOf(model.cached(item)) }
    var started by remember(item.uri) { mutableStateOf(false) }
    var playing by remember(item.uri) { mutableStateOf(false) }
    var ready by remember(item.uri) { mutableStateOf(false) }
    var place by remember(item.uri) { mutableFloatStateOf(0f) }
    var view by remember(item.uri) { mutableStateOf<VideoView?>(null) }
    LaunchedEffect(item.uri) { model.library.picture(item, 1280)?.let { still = it } }
    LaunchedEffect(here) { if (!here) { started = false; playing = false; ready = false } }
    LaunchedEffect(playing, view) {
        while (playing) {
            view?.let { if (it.duration > 0) place = it.currentPosition.toFloat() / it.duration }
            delay(100)
        }
    }
    Box(
        Modifier.fillMaxSize().semantics { contentDescription = describe(item, model.marks[item.uri]) }.pointerInput(item.uri) { detectTapGestures(onTap = { tap() }) },
        Alignment.Center,
    ) {
        if (started) Pane(
            { context ->
                VideoView(context).apply {
                    setVideoURI(Uri.parse(item.uri))
                    setOnPreparedListener { ready = true; start() }
                    setOnCompletionListener { playing = false; place = 1f }
                    setOnErrorListener { _, _, _ -> model.message = "This video cannot be played here"; started = false; playing = false; true }
                    view = this
                }
            },
            Modifier.fillMaxSize().padding(vertical = 64.dp), onRelease = { it.stopPlayback(); view = null },
        )
        if (!ready) still?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        if (!playing) Pill(null, {
            started = true
            playing = true
            view?.let { if (place >= 0.999f) it.seekTo(0); it.start() }
        }, icon = "play", description = "Play")
        if (started) Row(Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp).padding(bottom = 72.dp).fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            if (playing) Pill(null, { view?.pause(); playing = false }, icon = "pause", description = "Pause")
            Slider(
                place, { place = it; view?.let { v -> v.seekTo((v.duration * it).toInt()) } }, Modifier.weight(1f).semantics { contentDescription = "Place in the video" },
                colors = SliderDefaults.colors(thumbColor = hud.text, activeTrackColor = hud.accent, inactiveTrackColor = hud.outline),
            )
        }
    }
    DisposableEffect(item.uri) { onDispose { view?.stopPlayback() } }
}

@Composable
internal fun OpenElsewhere(model: GalleryModel, item: LibraryItem) {
    val context = LocalContext.current
    Pill("Open in another app", {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(context.readable(Uri.parse(item.uri)), item.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            .onFailure { model.message = "No app on this phone can open it" }
    })
}
