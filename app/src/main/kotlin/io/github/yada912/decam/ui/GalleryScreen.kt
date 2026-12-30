package io.github.yada912.decam.ui

import android.app.Activity
import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.yada912.decam.GalleryModel
import io.github.yada912.decam.core.library.Kind
import io.github.yada912.decam.core.library.LibraryFilter
import io.github.yada912.decam.core.library.LibraryItem
import io.github.yada912.decam.core.library.Mark
import io.github.yada912.decam.core.library.MarkColor
import io.github.yada912.decam.core.record.StorageEstimator
import io.github.yada912.decam.engine.library.Access
import io.github.yada912.decam.engine.library.MediaLibrary
import kotlinx.coroutines.delay
import java.io.File
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/** What is open below the photos. */
internal enum class Sheet { MARKS, EXPORT, DETAILS, REMOVE }

/** The photos on the phone. The same actions work on one photo that fills the screen and on many that are chosen. */
@Composable
fun GalleryScreen(model: GalleryModel, driveOn: Boolean, edit: (Uri) -> Unit, leave: () -> Unit) {
    val hud = LocalHud.current
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var search by remember { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    val context = LocalContext.current
    val answer = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { if (it.resultCode == Activity.RESULT_OK) model.removed() }
    fun remove() {
        sheet = null
        model.remove(model.subject) { p: PendingIntent -> answer.launch(IntentSenderRequest.Builder(p.intentSender).build()) }
    }
    val actions = Actions(
        share = { context.send(model.subject.map { context.readable(Uri.parse(it.uri)) }, model.type(model.subject)) { model.message = it } },
        sheet = { s ->
            if (s == Sheet.EXPORT) model.fitSpec(model.subject)
            // Android asks by itself where there is a trash.
            if (s == Sheet.REMOVE && MediaLibrary.hasTrash) remove() else sheet = if (sheet == s) null else s
        },
        drive = if (driveOn) ({ model.toDrive(model.subject) }) else null,
        edit = edit,
    )
    BackHandler {
        when {
            sheet != null -> sheet = null
            model.viewing != null -> model.viewing = null
            model.chosen.isNotEmpty() -> model.chooseNone()
            search || !model.filter.isEmpty -> { search = false; model.filter = LibraryFilter() }
            else -> leave()
        }
    }
    LaunchedEffect(model.message) {
        if (model.message != null) delay(4_000)
        model.message = null
    }
    // A sheet belongs to what it was opened for.
    LaunchedEffect(model.viewing == null, model.chosen.isEmpty()) { if (model.viewing == null && model.chosen.isEmpty()) sheet = null }
    Box(Modifier.fillMaxSize().background(hud.background).safeDrawingPadding().imePadding()) {
        if (model.viewing != null) Viewer(model, actions, sheet) else Column(Modifier.fillMaxSize().padding(horizontal = 8.dp), Arrangement.spacedBy(8.dp)) {
            if (model.chosen.isEmpty()) TopBar(model, search, leave) { search = !search; if (!search) model.filter = model.filter.copy(query = "") } else ChosenBar(model, actions, sheet)
            if (search) Field(model.filter.query, "Search names, labels and notes", Modifier.typed()) { model.filter = model.filter.copy(query = it) }
            if (model.chosen.isEmpty()) Filters(model)
            Box(Modifier.weight(1f)) { Grid(model, grid) }
        }
        // A message must not cover the buttons under a photo.
        val lift = if (model.viewing != null && sheet == null) hud.target + 8.dp else 0.dp
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp).padding(bottom = lift), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
            model.message?.let { Text(it, Modifier.panel().padding(horizontal = 12.dp, vertical = 8.dp), style = hud.body) }
            model.progress?.let { (done, all) -> Pill("Exporting ${done + 1} of $all. Tap to stop".takeIf { done < all } ?: "Exporting", model::stopExport, active = true) }
            val items = model.subject
            if (items.isNotEmpty()) when (sheet) {
                Sheet.MARKS -> MarkSheet(model, items) { sheet = null }
                Sheet.EXPORT -> ExportSheet(model, items) { sheet = null }
                Sheet.DETAILS -> DetailSheet(model, items.first()) { sheet = null }
                Sheet.REMOVE -> RemoveSheet(items.size, ::remove) { sheet = null }
                null -> Unit
            }
        }
    }
}

internal class Actions(val share: () -> Unit, val sheet: (Sheet) -> Unit, val drive: (() -> Unit)?, val edit: (Uri) -> Unit)

/** Android does not let plain file addresses leave the app. They only exist before Android 10. */
internal fun Context.readable(uri: Uri): Uri = if (uri.scheme == "file") FileProvider.getUriForFile(this, "$packageName.files", File(uri.path!!)) else uri

/** Hands files to another app and lets it read them. */
internal fun Context.send(uris: List<Uri>, type: String, failed: (String) -> Unit) {
    if (uris.isEmpty()) return
    if (uris.size > 200) return failed("Android can hand over at most 200 files at once")
    val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // The permission to read travels with the clip, also for the preview in Android's own list.
    intent.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    runCatching { startActivity(Intent.createChooser(intent, null)) }.onFailure { failed("No app on this phone can take it") }
}

@Composable
private fun TopBar(model: GalleryModel, searching: Boolean, leave: () -> Unit, search: () -> Unit) {
    val hud = LocalHud.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Pill(null, leave, icon = "camera", description = "Back to the camera")
        Text(if (model.loaded) "${model.shown.size} ${if (model.shown.size == 1) "item" else "items"}" else "Loading", Modifier.weight(1f), style = hud.title, maxLines = 1)
        Pill(null, { model.columns = if (model.columns >= MOST_COLUMNS) 2 else model.columns + 1 }, icon = "grid", description = "Size of the pictures")
        Pill(null, search, icon = "search", description = "Search", active = searching)
    }
}

@Composable
private fun ChosenBar(model: GalleryModel, actions: Actions, sheet: Sheet?) {
    val hud = LocalHud.current
    Column(Modifier.padding(top = 8.dp), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Pill(null, model::chooseNone, icon = "close", description = "Choose none")
            Text("${model.chosen.size} chosen", Modifier.weight(1f), style = hud.title)
            Pill("All", model::chooseAll, active = model.chosen.size == model.shown.size)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            Pill("Label", { actions.sheet(Sheet.MARKS) }, icon = "tag", active = sheet == Sheet.MARKS)
            Pill("Export", { actions.sheet(Sheet.EXPORT) }, icon = "export", active = sheet == Sheet.EXPORT)
            Pill("Share", actions.share, icon = "share")
            actions.drive?.let { Pill("To Drive", it, icon = "cloud") }
            Pill("Remove", { actions.sheet(Sheet.REMOVE) }, icon = "trash", active = sheet == Sheet.REMOVE)
        }
    }
}

@Composable
private fun Filters(model: GalleryModel) {
    val hud = LocalHud.current
    val f = model.filter
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        model.refresh()
        // After two refusals Android says no without showing anything.
        if (model.library.access == Access.OWN) model.message = "Only de-cam's own photos are shown. Android's settings for de-cam can change that."
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Pill("All", { model.filter = LibraryFilter(query = f.query) }, active = f.copy(query = "").isEmpty)
        Pill("Photos", { model.filter = f.copy(kind = if (f.kind == Kind.PHOTOS) Kind.ALL else Kind.PHOTOS) }, active = f.kind == Kind.PHOTOS)
        Pill("Videos", { model.filter = f.copy(kind = if (f.kind == Kind.VIDEOS) Kind.ALL else Kind.VIDEOS) }, active = f.kind == Kind.VIDEOS)
        // Only colours and labels in use, or the row would be long and mostly lead nowhere.
        MarkColor.entries.filter { it in model.usedColors || it == f.color }.forEach { c -> ColorButton(c, f.color == c) { model.filter = f.copy(color = if (f.color == c) null else c) } }
        (model.usedLabels + listOfNotNull(f.label)).distinctBy { it.lowercase() }.forEach { l -> f.label.equals(l, true).let { on -> Pill(l, { model.filter = f.copy(label = if (on) null else l) }, icon = "tag", active = on) } }
        if (model.folders.size > 1) model.folders.forEach { n -> Pill(n, { model.filter = f.copy(folder = if (f.folder == n) null else n) }, icon = "folder", active = f.folder == n) }
        if (model.library.permissions.isNotEmpty() && model.access != Access.ALL) {
            Pill(if (model.access == Access.CHOSEN) "Show more photos" else "Show all photos on this phone", { ask.launch(model.library.permissions) }, icon = "gallery")
        }
    }
}

@Composable
internal fun ColorButton(color: MarkColor, active: Boolean, onClick: () -> Unit) {
    val hud = LocalHud.current
    Box(
        Modifier.size(hud.target).semantics { contentDescription = "${color.label} label"; selected = active }.combinedClickable(onClick = onClick), Alignment.Center,
    ) { Box(Modifier.size(26.dp).background(hud.mark(color), CircleShape).border(if (active) 3.dp else 0.dp, if (active) hud.text else hud.background, CircleShape)) }
}

private const val MOST_COLUMNS = 6

private sealed interface Entry {
    class Day(val title: String) : Entry
    class Photo(val item: LibraryItem) : Entry
}

@Composable
private fun BoxScope.Grid(model: GalleryModel, state: LazyGridState) {
    val hud = LocalHud.current
    val entries = remember(model.shown) { byDay(model.shown) }
    if (model.loaded && entries.isEmpty()) {
        Text(
            if (model.all.isEmpty()) "No photos yet. What you take with de-cam appears here." else "Nothing here matches.",
            Modifier.align(Alignment.Center).padding(24.dp), style = hud.body, color = hud.dim,
        )
        return
    }
    LazyVerticalGrid(
        GridCells.Fixed(model.columns),
        Modifier.fillMaxSize().pointerInput(Unit) {
            // Two fingers change the size. One finger is left to scrolling.
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var zoom = 1f
                do {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    if (e.changes.count { it.pressed } > 1) {
                        zoom *= e.calculateZoom()
                        if (zoom > 1.3f && model.columns > 2) { model.columns--; zoom = 1f }
                        if (zoom < 0.77f && model.columns < MOST_COLUMNS) { model.columns++; zoom = 1f }
                        e.changes.forEach { it.consume() }
                    }
                } while (e.changes.any { it.pressed })
            }
        },
        state, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        items(entries, { if (it is Entry.Photo) it.item.uri else (it as Entry.Day).title }, { if (it is Entry.Day) GridItemSpan(maxLineSpan) else GridItemSpan(1) }, { it is Entry.Day }) { e ->
            when (e) {
                is Entry.Day -> Text(e.title, Modifier.padding(top = 10.dp, bottom = 4.dp), style = hud.label, color = hud.dim)
                is Entry.Photo -> Cell(model, e.item)
            }
        }
    }
}

private fun byDay(items: List<LibraryItem>): List<Entry> {
    val format = DateFormat.getDateInstance(DateFormat.FULL)
    val calendar = Calendar.getInstance()
    fun day(time: Long) = calendar.run { timeInMillis = time; get(Calendar.YEAR) * 400 + get(Calendar.DAY_OF_YEAR) }
    val now = System.currentTimeMillis()
    val today = day(now)
    val yesterday = calendar.run { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -1); day(timeInMillis) }
    var last = Int.MIN_VALUE
    return buildList {
        items.forEach { i ->
            val d = day(i.time)
            if (d != last) add(Entry.Day(when (d) { today -> "Today"; yesterday -> "Yesterday"; else -> format.format(Date(i.time)) }))
            last = d
            add(Entry.Photo(i))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Cell(model: GalleryModel, item: LibraryItem) {
    val hud = LocalHud.current
    val picture by produceState(model.cached(item), item.uri) { if (value == null) value = model.thumbnail(item) }
    val chosen = item.uri in model.chosen
    val mark = model.marks[item.uri]
    val what = remember(item, mark) { describe(item, mark) }
    Box(
        Modifier.aspectRatio(1f).background(hud.surface).semantics { contentDescription = what; selected = chosen }.combinedClickable(
            onLongClickLabel = "Choose", onLongClick = { model.toggle(item) }, onClickLabel = if (model.chosen.isEmpty()) "Open" else "Choose",
        ) { if (model.chosen.isEmpty()) model.viewing = item.uri else model.toggle(item) },
    ) {
        picture?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: HudIcon(if (item.isVideo) "film" else "camera", hud.outline, 24.dp)
        if (chosen) Box(Modifier.fillMaxSize().background(hud.background.copy(alpha = 0.35f)).border(3.dp, hud.accent)) { Box(Modifier.background(hud.accent)) { HudIcon("check", hud.background, 24.dp) } }
        val badge = Modifier.background(hud.background.copy(alpha = 0.6f)).padding(horizontal = 4.dp, vertical = 1.dp)
        Row(Modifier.align(Alignment.BottomEnd)) {
            if (item.raw != null || item.isRaw) Text("RAW", badge, style = hud.caption, color = hud.text)
            if (item.isVideo) Text(StorageEstimator.label(item.durationMs / 1000), badge, style = hud.caption, color = hud.text)
        }
        if (mark != null) Row(Modifier.align(Alignment.BottomStart).padding(4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            mark.color?.let { Box(Modifier.size(14.dp).background(hud.mark(it), CircleShape).border(1.dp, hud.background, CircleShape)) }
            if (mark.labels.isNotEmpty() || mark.note.isNotBlank()) Box(Modifier.background(hud.background.copy(alpha = 0.6f), CircleShape).padding(2.dp)) { HudIcon(if (mark.note.isNotBlank()) "note" else "tag", hud.text, 13.dp) }
        }
    }
}

internal fun describe(item: LibraryItem, mark: Mark?) = listOfNotNull(
    if (item.isVideo) "Video" else "Photo", item.name, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.time)),
    mark?.color?.let { "${it.label} label" }, mark?.labels?.takeIf { it.isNotEmpty() }?.joinToString(), "has a note".takeIf { mark?.note?.isNotBlank() == true },
).joinToString(", ")

/** One line of text, or several with [lines]. */
@Composable
private fun Modifier.typed(): Modifier {
    // Whoever opened this box wants to type in it.
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    return focusRequester(focus)
}

@Composable
internal fun Field(value: String, hint: String, modifier: Modifier = Modifier, lines: Int = 1, done: (() -> Unit)? = null, change: (String) -> Unit) {
    val hud = LocalHud.current
    BasicTextField(
        value, change, modifier.fillMaxWidth().semantics { contentDescription = hint }, singleLine = lines == 1, minLines = lines, maxLines = if (lines == 1) 1 else 6,
        textStyle = hud.body.merge(TextStyle(color = hud.text)), cursorBrush = SolidColor(hud.accent),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { done?.invoke() }),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = if (lines == 1) androidx.compose.ui.text.input.ImeAction.Done else androidx.compose.ui.text.input.ImeAction.Default),
        decorationBox = { inner ->
            Box(Modifier.panel().padding(horizontal = 12.dp, vertical = 11.dp)) {
                if (value.isEmpty()) Text(hint, style = hud.body, color = hud.dim)
                inner()
            }
        },
    )
}
