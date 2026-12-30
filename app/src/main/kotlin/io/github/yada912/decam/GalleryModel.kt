package io.github.yada912.decam

import android.app.Application
import android.app.PendingIntent
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.yada912.decam.core.library.ExportFormat
import io.github.yada912.decam.core.library.ExportSpec
import io.github.yada912.decam.core.library.Library
import io.github.yada912.decam.core.library.LibraryFilter
import io.github.yada912.decam.core.library.LibraryItem
import io.github.yada912.decam.core.library.Mark
import io.github.yada912.decam.engine.library.Access
import io.github.yada912.decam.engine.library.Copies
import io.github.yada912.decam.engine.library.Exporter
import io.github.yada912.decam.engine.library.MediaLibrary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File

/** The gallery: what is on the phone, what the user wrote about it, and what is chosen. */
class GalleryModel(app: Application) : AndroidViewModel(app) {
    val library = MediaLibrary(app)
    val copies = Copies.get(app)
    private val exporter = Exporter(app)

    var open by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set
    var access by mutableStateOf(Access.OWN)
        private set
    var all by mutableStateOf<List<LibraryItem>>(emptyList())
        private set
    var marks by mutableStateOf<Map<String, Mark>>(emptyMap())
        private set
    var filter by mutableStateOf(LibraryFilter())
    val shown by derivedStateOf { all.filter { filter.accepts(it, marks[it.uri]) } }
    val labels by derivedStateOf { Library.labels(marks.values) }

    /** The marks of the photos listed now. A photo in the trash keeps its marks, but nothing here would find it. */
    private val listed by derivedStateOf { all.mapNotNull { marks[it.uri] } }
    val usedLabels by derivedStateOf { Library.labels(listed) }
    val usedColors by derivedStateOf { listed.mapNotNullTo(HashSet()) { it.color } }
    val folders by derivedStateOf { all.map { it.folder }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }

    /** The photo that fills the screen. Null shows the grid. */
    var viewing by mutableStateOf<String?>(null)
    var chosen by mutableStateOf<Set<String>>(emptySet())
        private set
    var columns by mutableIntStateOf(3)
    var message by mutableStateOf<String?>(null)
    var spec by mutableStateOf(ExportSpec())

    /** Done and wanted, while photos are being exported. */
    var progress by mutableStateOf<Pair<Int, Int>?>(null)
        private set

    private var unwatch: (() -> Unit)? = null
    private var loading: Job? = null
    private var working: Job? = null
    private val thumbs = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).coerceAtMost(48L shl 20).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }
    private val readers = Semaphore(4)

    fun open(uri: Uri? = null) {
        open = true
        viewing = uri?.toString()
        if (viewing != null) filter = LibraryFilter()
        refresh()
        if (unwatch == null) unwatch = library.watch { refresh(wait = 300) }
    }

    fun close() {
        open = false
        viewing = null
        chosen = emptySet()
        unwatch?.invoke()
        unwatch = null
        thumbs.evictAll()
    }

    /** Android tells of one new photo several times, so the answer waits a moment. */
    fun refresh(wait: Long = 0) {
        loading?.cancel()
        loading = viewModelScope.launch {
            delay(wait)
            access = library.access
            runCatching { library.items() to library.marks() }.onSuccess { (items, m) ->
                all = items
                marks = m
                val there = items.mapTo(HashSet()) { it.uri }
                chosen = chosen.filterTo(HashSet()) { it in there }
            }.onFailure { if (it is CancellationException) throw it else message = "The photos could not be listed" }
            loaded = true
        }
    }

    /** The newest own photo, for the button beside the shutter. */
    suspend fun newest(): Uri? = runCatching { library.items().firstOrNull { it.own }?.let { Uri.parse(it.uri) } }.getOrNull()

    fun cached(item: LibraryItem): Bitmap? = thumbs[item.uri]
    suspend fun thumbnail(item: LibraryItem): Bitmap? = cached(item) ?: readers.withPermit { library.thumbnail(item, 320) }?.also { thumbs.put(item.uri, it) }

    // Choosing

    fun toggle(item: LibraryItem) {
        chosen = if (item.uri in chosen) chosen - item.uri else chosen + item.uri
    }

    fun chooseAll() {
        chosen = if (chosen.size == shown.size) emptySet() else shown.mapTo(HashSet()) { it.uri }
    }

    fun chooseNone() {
        chosen = emptySet()
    }

    /** What an action works on: the photo on screen, or the ones that are chosen. */
    val subject: List<LibraryItem> get() = viewing?.let { v -> all.filter { it.uri == v } } ?: all.filter { it.uri in chosen }

    // Marks

    fun mark(item: LibraryItem) = marks[item.uri] ?: Mark()

    fun change(items: List<LibraryItem>, change: (Mark) -> Mark) = write(items.associate { it.uri to change(mark(it)) })

    /** On all of them, or off when all of them have it. */
    fun toggleLabel(items: List<LibraryItem>, label: String) {
        val everywhere = items.all { mark(it).has(label) }
        change(items) { if (everywhere) it.without(label) else it.with(label) }
    }

    /** A copy starts with the labels, colour and note of the photo it was made from. */
    fun inherit(from: Uri, to: Uri) {
        viewModelScope.launch {
            val known = runCatching { library.marks() }.getOrNull() ?: return@launch
            val mark = known[from.toString()] ?: return@launch
            if (known[to.toString()] == null) write(mapOf(to.toString() to mark))
        }
    }

    private var writing: Job? = null
    private fun write(changed: Map<String, Mark>) {
        marks = (marks + changed).filterValues { !it.isEmpty }
        val before = writing
        writing = viewModelScope.launch {
            before?.join() // In order, or an older note could win.
            runCatching { library.mark(changed) }.onFailure { message = "The label could not be saved" }
        }
    }

    // Files

    /** Removes files. [ask] shows Android's own question when there is one. */
    fun remove(items: List<LibraryItem>, ask: (PendingIntent) -> Unit) {
        viewModelScope.launch {
            runCatching { library.remove(items) }.onSuccess { r ->
                r.ask?.let(ask) ?: removed()
            }.onFailure { message = "It could not be removed. ${it.message.orEmpty()}" }
        }
    }

    /** The next photo takes the place of the one that went. */
    fun removed() {
        val gone = viewing ?: chosen.firstOrNull()
        if (viewing != null) {
            val i = shown.indexOfFirst { it.uri == gone }
            viewing = (shown.getOrNull(i + 1) ?: shown.getOrNull(i - 1))?.uri
        }
        message = if (MediaLibrary.hasTrash) "Moved to the trash" else "Deleted"
        chosen = emptySet()
        refresh()
    }

    private fun work(items: List<LibraryItem>, block: suspend () -> Unit) {
        if (items.isEmpty() || progress != null) return
        progress = 0 to items.size
        working = viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                message = "Stopped"
                throw e
            } catch (e: Exception) {
                message = "It could not be exported. ${e.message.orEmpty()}"
            } finally {
                progress = null
            }
        }
    }

    fun stopExport() {
        working?.cancel()
    }

    private fun photos(items: List<LibraryItem>) = if (spec.copiesFile) items else items.filter { !it.isVideo }

    fun exportToGallery(items: List<LibraryItem>) {
        val list = photos(items)
        val s = spec
        work(list) {
            var bytes = 0L
            list.forEachIndexed { i, item ->
                val r = exporter.save(item, s)
                bytes += r.bytes
                inherit(Uri.parse(item.uri), r.uri)
                progress = i + 1 to list.size
            }
            val before = list.sumOf { it.bytes }
            message = "Saved ${if (list.size == 1) "a copy" else "${list.size} copies"}: ${Library.size(bytes)}, from ${Library.size(before)}"
            chosen = emptySet()
            refresh()
        }
    }

    fun exportTo(item: LibraryItem, target: Uri) = spec.let { s ->
        work(listOf(item)) {
            exporter.write(item, s, target)
            message = "Saved"
        }
    }

    /** Files other apps can read come back through [send]. */
    fun exportToShare(items: List<LibraryItem>, send: (List<Uri>, String) -> Unit) {
        val list = photos(items)
        val s = spec
        work(list) {
            val files = exporter.toShare(list, s) { progress = it to list.size }
            send(files.map(::shared), s.format.mime ?: type(list))
        }
    }

    private fun shared(file: File): Uri = getApplication<Application>().let { FileProvider.getUriForFile(it, "${it.packageName}.files", file) }

    fun type(items: List<LibraryItem>): String = items.map { it.mime }.distinct().singleOrNull()
        ?: if (items.all { it.isVideo }) "video/*" else if (items.none { it.isVideo }) "image/*" else "*/*"

    fun toDrive(items: List<LibraryItem>) {
        viewModelScope.launch {
            val new = copies.toDrive(items)
            message = when {
                new == 0 -> "Already in Google Drive, or on the way"
                copies.settings.wifiOnly -> "$new on the way to Google Drive, when there is Wi-Fi"
                else -> "$new on the way to Google Drive"
            }
            chosen = emptySet()
        }
    }

    /** A video or several files can only be handed over as they are. */
    fun fitSpec(items: List<LibraryItem>) {
        if (items.all { it.isVideo }) spec = spec.copy(format = ExportFormat.ORIGINAL) else if (spec.copiesFile) spec = ExportSpec()
    }

    override fun onCleared() {
        unwatch?.invoke()
    }
}
