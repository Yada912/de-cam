package io.github.yada912.decam.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.yada912.decam.GalleryModel
import io.github.yada912.decam.core.library.ExportFormat
import io.github.yada912.decam.core.library.ExportSpec
import io.github.yada912.decam.core.library.Library
import io.github.yada912.decam.core.library.LibraryItem
import io.github.yada912.decam.core.library.Mark
import io.github.yada912.decam.core.library.MarkColor
import io.github.yada912.decam.core.record.StorageEstimator
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

@Composable
private fun SheetBox(title: String, close: () -> Unit, content: @Composable () -> Unit) {
    val hud = LocalHud.current
    Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).panel().clickable(enabled = false) {}.verticalScroll(rememberScrollState()).padding(12.dp), Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = hud.title)
            Pill(null, close, icon = "close", description = "Close")
        }
        content()
    }
}

/** Colour, labels and, for one photo, a note. */
@Composable
internal fun MarkSheet(model: GalleryModel, items: List<LibraryItem>, close: () -> Unit) {
    val hud = LocalHud.current
    var new by remember { mutableStateOf("") }
    fun add() {
        val label = Mark.cleanLabel(new) ?: return
        model.change(items) { it.with(label) }
        new = ""
    }
    SheetBox(if (items.size == 1) "Label and note" else "Label ${items.size} items", close) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            MarkColor.entries.forEach { c ->
                val on = items.all { model.mark(it).color == c }
                ColorButton(c, on) { model.change(items) { it.copy(color = if (on) null else c) } }
            }
        }
        if (model.labels.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            model.labels.forEach { l -> Pill(l, { model.toggleLabel(items, l) }, icon = "tag", active = items.all { model.mark(it).has(l) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Field(new, "New label", Modifier.weight(1f), done = ::add) { new = it }
            Pill("Add", ::add, active = new.isNotBlank(), available = new.isNotBlank())
        }
        items.singleOrNull()?.let { item -> Note(model, item) }
        Text("Kept in de-cam only. The files are not changed, and other apps do not see this.", style = hud.label, color = hud.dim)
    }
}

@Composable
private fun Note(model: GalleryModel, item: LibraryItem) {
    var text by remember(item.uri) { mutableStateOf(model.mark(item).note) }
    val now by rememberUpdatedState(text)
    fun save(note: String) { if (note != model.mark(item).note) model.change(listOf(item)) { it.copy(note = note) } }
    LaunchedEffect(text) {
        delay(400)
        save(text)
    }
    DisposableEffect(item.uri) { onDispose { save(now) } }
    Field(text, "Note", lines = 3) { text = it.take(Mark.MAX_NOTE) }
}

/** Android's own dialog for a new file. It lists every place on the phone and in installed cloud apps, such as Google Drive. */
private class NewFile : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: android.content.Context, input: Pair<String, String>) = android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
        .addCategory(android.content.Intent.CATEGORY_OPENABLE).setType(input.second).putExtra(android.content.Intent.EXTRA_TITLE, input.first)

    override fun parseResult(resultCode: Int, intent: android.content.Intent?) = intent?.data.takeIf { resultCode == android.app.Activity.RESULT_OK }
}

@Composable
internal fun ExportSheet(model: GalleryModel, items: List<LibraryItem>, close: () -> Unit) {
    val hud = LocalHud.current
    val context = LocalContext.current
    val spec = model.spec
    val one = items.singleOrNull()
    val photos = items.count { !it.isVideo }
    var target by remember { mutableStateOf<LibraryItem?>(null) }
    val pick = rememberLauncherForActivityResult(NewFile()) { uri ->
        val item = target
        if (uri != null && item != null) model.exportTo(item, uri)
        close()
    }
    fun set(change: (ExportSpec) -> ExportSpec) { model.spec = change(model.spec) }
    SheetBox(if (one != null) "Export" else "Export ${items.size} items", close) {
        Options(ExportFormat.entries.filter { photos > 0 || it == ExportFormat.ORIGINAL }, spec.format, { it.label }) { f -> set { it.copy(format = f) } }
        if (!spec.copiesFile) {
            Text("Longest side, in pixels", style = hud.label, color = hud.dim)
            Options(ExportSpec.SIZES, spec.longSide, { it?.toString() ?: "All" }) { v -> set { it.copy(longSide = v) } }
            if (spec.format.hasQuality) {
                Text("Quality", style = hud.label, color = hud.dim)
                Options(listOf(95, 85, 70, 50), spec.quality, { when (it) { 95 -> "Best"; 85 -> "High"; 70 -> "Medium"; else -> "Small file" } }) { v -> set { it.copy(quality = v) } }
            }
            if (spec.format == ExportFormat.JPEG) Pill("Keep camera details", { set { it.copy(keepDetails = !it.keepDetails) } }, icon = if (spec.keepDetails) "check" else null, active = spec.keepDetails)
            one?.takeIf { it.width > 0 }?.let { i ->
                val (w, h) = spec.size(i.width, i.height)
                Text("${i.width} × ${i.height}, ${Library.size(i.bytes)}  becomes  $w × $h", style = hud.number)
            }
            if (photos < items.size) Text("Videos are left out. Choose \"Original\" to take them along.", style = hud.label, color = hud.warning)
        } else Text(if (photos == 0) "Videos go out as they are. The editor can cut them." else "The files as they are.", style = hud.label, color = hud.dim)
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            if (!spec.copiesFile) Pill("Save to gallery", { model.exportToGallery(items); close() }, icon = "gallery", active = true)
            one?.let { Pill("Save to", { target = it; pick.launch(spec.name(it.name) to (spec.format.mime ?: it.mime)) }, icon = "folder", description = "Save to a folder, a memory card or Google Drive") }
            Pill("Share", { model.exportToShare(items) { uris, type -> context.send(uris, type) { model.message = it } }; close() }, icon = "share")
        }
        if (one != null) Text("\"Save to\" lists every place on your phone. With the Google Drive app installed, Drive is one of them.", style = hud.label, color = hud.dim)
    }
}

@Composable
private fun <T> Options(options: List<T>, value: T, name: (T) -> String, choose: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { options.forEach { Pill(name(it), { choose(it) }, active = it == value) } }
}

@Composable
internal fun DetailSheet(model: GalleryModel, item: LibraryItem, close: () -> Unit) {
    val hud = LocalHud.current
    val camera by produceState(emptyList<Pair<String, String>>(), item.uri) { value = model.library.details(item) }
    val copies by produceState(emptyList<String>(), item.uri) { value = model.library.copies(item) }
    val rows = buildList {
        add("Name" to item.name)
        add("Taken" to DateFormat.getDateTimeInstance(DateFormat.FULL, DateFormat.SHORT).format(Date(item.time)))
        if (item.width > 0) add("Size" to "${item.width} × ${item.height}, ${Library.size(item.bytes)}") else add("Size" to Library.size(item.bytes))
        if (item.isVideo) add("Length" to StorageEstimator.label(item.durationMs / 1000))
        if (item.folder.isNotEmpty()) add("Folder" to item.folder)
        if (item.raw != null) add("Sensor data" to "Kept beside it")
        addAll(camera)
        if (copies.isNotEmpty()) add("Copied to" to copies.joinToString())
        model.mark(item).labels.takeIf { it.isNotEmpty() }?.let { add("Labels" to it.joinToString()) }
        model.mark(item).note.takeIf { it.isNotBlank() }?.let { add("Note" to it) }
    }
    SheetBox("Details", close) {
        rows.forEach { (name, value) ->
            Row {
                Text(name, Modifier.weight(1f), style = hud.label, color = hud.dim)
                Text(value, Modifier.weight(2.4f), style = hud.body)
            }
        }
        OpenElsewhere(model, item)
    }
}

/** Only where Android has no trash and does not ask by itself. */
@Composable
internal fun RemoveSheet(count: Int, remove: () -> Unit, close: () -> Unit) = SheetBox(if (count == 1) "Delete this for good?" else "Delete $count items for good?", close) {
    Text("This version of Android has no trash, so they cannot be brought back.", style = LocalHud.current.body)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("Delete", remove, icon = "trash", active = true)
        Pill("Keep", close)
    }
}
