package io.github.yada912.decam

import android.app.Application
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.edit.Crop
import io.github.yada912.decam.core.edit.Dial
import io.github.yada912.decam.core.edit.Dials
import io.github.yada912.decam.core.edit.EditGeometry
import io.github.yada912.decam.core.edit.History
import io.github.yada912.decam.core.edit.Mask
import io.github.yada912.decam.core.edit.MaskKind
import io.github.yada912.decam.core.edit.Point
import io.github.yada912.decam.core.edit.Recipe
import io.github.yada912.decam.core.edit.Shot
import io.github.yada912.decam.core.edit.Spot
import io.github.yada912.decam.core.edit.Stroke
import io.github.yada912.decam.core.edit.Tool
import io.github.yada912.decam.core.edit.VideoEdit
import io.github.yada912.decam.engine.edit.Histogram
import io.github.yada912.decam.engine.edit.PhotoEditor
import io.github.yada912.decam.engine.edit.VideoEditor
import io.github.yada912.decam.engine.edit.View
import io.github.yada912.decam.engine.edit.viewOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The open photo or video and everything the editor page shows about it. A photo is held as one section, so that
 * undo, looks and saving work the same for both. All pixels are the engine's business.
 */
class EditorModel(app: Application) : AndroidViewModel(app) {
    /** What is open. The camera is off while this is set, because a weak phone cannot do both. */
    var uri by mutableStateOf<Uri?>(null)
        private set
    var photo by mutableStateOf<PhotoEditor?>(null)
        private set
    var film by mutableStateOf<VideoEditor?>(null)
        private set
    var ready by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)

    var edit by mutableStateOf(VideoEdit.of(1))
        private set
    /** The section of a video that the dials change. */
    var section by mutableIntStateOf(0)
        private set
    private var history = History(edit)
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    private var saved: VideoEdit? = null

    var tool by mutableStateOf(Tool.LIGHT)
        private set
    /** The dial that a finger on the picture turns. */
    var dial by mutableStateOf<Dial?>(Dials.EXPOSURE)
        private set
    var comparing by mutableStateOf(false)
        private set

    var zoom by mutableFloatStateOf(1f)
        private set
    var centre by mutableStateOf(Offset(0.5f, 0.5f))
        private set
    var screen by mutableStateOf(0 to 0)
        private set

    var mask by mutableIntStateOf(0)
    var spot by mutableIntStateOf(0)
    var showArea by mutableStateOf(true)
        private set
    var brush by mutableFloatStateOf(0.05f)
    var erasing by mutableStateOf(false)
    /** Width over height that a crop keeps while it is dragged. Null leaves it free. */
    var shape by mutableStateOf<Float?>(null)
        private set

    var position by mutableStateOf(0L)
        private set
    var playing by mutableStateOf(false)
        private set
    var frames by mutableStateOf<List<Bitmap>>(emptyList())
        private set

    /** 0..1 while a file is being written. */
    var progress by mutableStateOf<Float?>(null)
        private set
    var result by mutableStateOf<Uri?>(null)
        private set
    /** The look that was copied, kept while the app is open. */
    var copied by mutableStateOf<Recipe?>(null)
        private set
    var lutNames by mutableStateOf<List<String>>(emptyList())
        private set

    private val none = MutableStateFlow<Histogram?>(null)
    val histogram: StateFlow<Histogram?> get() = photo?.histogram ?: film?.histogram ?: none

    private val luts = HashMap<String, CubeLut?>()
    private val lutFolder = File(app.filesDir, "luts")
    private var opening: Job? = null
    private var saving: Job? = null
    private var ticking: Job? = null
    private var cropBase: Crop? = null

    val isVideo get() = film != null
    val recipe get() = edit.sections[section.coerceIn(edit.sections.indices)].recipe
    val shot get() = photo?.info?.value?.shot ?: Shot()
    val hasRaw get() = photo?.info?.value?.hasRaw == true
    val size: Pair<Int, Int> get() = photo?.info?.value?.let { it.width to it.height } ?: film?.info?.value?.let { it.width to it.height } ?: (1 to 1)
    val tools get() = Tool.entries.filter { it.video || !isVideo }
    val changed get() = !edit.changesNothing

    /** What is on screen, which differs from [recipe] while comparing and while a crop is drawn. */
    val shown: Recipe
        get() = when {
            comparing -> Recipe(raw = recipe.raw, crop = recipe.crop, values = recipe.values.filterKeys { Dials[it]?.tool == Tool.CROP })
            tool == Tool.CROP && !isVideo -> recipe.copy(crop = recipe.crop.copy(left = 0f, top = 0f, width = 1f, height = 1f))
            else -> recipe
        }
    val geometry get() = size.let { (w, h) -> EditGeometry(w, h, if (isVideo) Recipe().with(Dials.DISTORTION, shown[Dials.DISTORTION]) else shown) }
    val view: View get() = viewOf(geometry, screen.first.coerceAtLeast(1), screen.second.coerceAtLeast(1), zoom, centre.x, centre.y)

    fun open(uri: Uri) {
        if (this.uri != null) return
        this.uri = uri
        ready = false
        message = null
        result = null
        zoom = 1f
        centre = Offset(0.5f, 0.5f)
        section = 0
        comparing = false
        opening = viewModelScope.launch {
            try {
                lutNames = withContext(Dispatchers.IO) { lutFolder.list()?.map { it.removeSuffix(".cube") }?.sorted().orEmpty() }
                val video = withContext(Dispatchers.IO) { getApplication<Application>().contentResolver.getType(uri)?.startsWith("video/") == true }
                val start = if (video) {
                    val editor = withContext(Dispatchers.Default) { VideoEditor(getApplication()) }
                    film = editor
                    editor.open(uri)
                } else {
                    val editor = withContext(Dispatchers.Default) { PhotoEditor(getApplication()) }
                    photo = editor
                    VideoEdit.of(1).styleAll(editor.open(uri))
                }
                history = History(start)
                saved = null
                shape = null
                choose(if (tool.video || !video) tool else Tool.LIGHT)
                take(start)
                withContext(Dispatchers.IO) { start.sections.forEach { s -> s.recipe.lut?.let(::lutFor) } }
                ready = true
                refresh()
                if (video) {
                    tick()
                    loadFrames()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = "This could not be opened. ${e.message.orEmpty()}"
            }
        }
    }

    /** Leaves the page. What was done is remembered, and is there when the photo is opened again. */
    fun close() {
        if (progress != null) return
        val started = opening?.apply { cancel() }
        ticking?.cancel()
        val p = photo
        val f = film
        val last = edit.takeIf { ready }
        photo = null
        film = null
        uri = null
        ready = false
        playing = false
        frames = emptyList()
        viewModelScope.launch(Dispatchers.Main.immediate) {
            started?.join()
            last?.let { p?.remember(it.sections[0].recipe); f?.remember(it) }
            release(p, f)
        }
    }

    private fun release(p: PhotoEditor?, f: VideoEditor?) {
        p?.close()
        f?.close()
    }

    /** The app went out of sight and may never come back. */
    fun keep() {
        film?.pause()
        val last = edit.takeIf { ready } ?: return
        viewModelScope.launch { photo?.remember(last.sections[0].recipe); film?.remember(last) }
    }

    // Changes

    private fun take(value: VideoEdit) {
        edit = value
        section = section.coerceIn(value.sections.indices)
        mask = mask.coerceIn(0, (recipe.masks.size - 1).coerceAtLeast(0))
        spot = spot.coerceIn(0, (recipe.spots.size - 1).coerceAtLeast(0))
        canUndo = history.canUndo
        canRedo = history.canRedo
        if (saved != value) result = null
        refresh()
    }

    private fun change(value: VideoEdit, gesture: Any? = null) {
        if (!ready || progress != null) return
        history.set(value, gesture)
        take(value)
    }

    /** One finger's whole movement passes the same [gesture], so that it is one step back. */
    fun change(value: Recipe, gesture: Any? = null) = change(edit.style(section, value), gesture)

    fun endGesture() {
        history.endGesture()
        cropBase = null
    }

    fun undo() = step(History<VideoEdit>::undo)
    fun redo() = step(History<VideoEdit>::redo)

    private fun step(move: History<VideoEdit>.() -> Unit) {
        if (progress != null) return
        history.move()
        take(history.now)
    }

    fun choose(tool: Tool) {
        this.tool = tool
        dial = when (tool) {
            Tool.LIGHT -> Dials.EXPOSURE
            Tool.MASKS -> Dials.EXPOSURE
            Tool.CROP -> Dials.ANGLE
            Tool.STYLE, Tool.CURVE, Tool.SPOTS -> null
            else -> Dials.ALL.first { it.tool == tool }
        }
        if (tool == Tool.CROP) {
            zoom = 1f
            centre = Offset(0.5f, 0.5f)
        }
        refresh()
    }

    fun choose(dial: Dial) {
        this.dial = dial
    }

    /** The number a dial stands at, in the mask when masks are open. */
    fun value(d: Dial): Float = if (tool == Tool.MASKS) recipe.masks.getOrNull(mask)?.get(d) ?: 0f else recipe[d]

    fun turn(d: Dial, value: Float, gesture: Any? = d) {
        dial = d
        if (tool == Tool.MASKS) {
            changeMask(gesture) { it.with(d, value) }
            return
        }
        if (d.tool != Tool.CROP) {
            change(recipe.with(d, value), gesture)
            return
        }
        // Always from the crop at the start of the movement, so that turning there and back loses nothing.
        val base = cropBase ?: recipe.crop.also { cropBase = it }
        change(EditGeometry.fit(size.first, size.second, recipe.copy(crop = base).with(d, value)), gesture)
        if (gesture == null) cropBase = null
    }

    fun reset(d: Dial) = turn(d, if (tool == Tool.MASKS) 0f else d.default, null)
    fun reset(tool: Tool) = change(recipe.reset(tool))
    fun resetAll() = change(Recipe())

    fun compare(on: Boolean) {
        comparing = on
        refresh()
    }

    fun useRaw(on: Boolean) {
        val editor = photo ?: return
        viewModelScope.launch {
            if (!on || editor.useRaw()) change(recipe.copy(raw = on)) else message = editor.error.value
        }
    }

    // Looks

    fun copyLook() {
        copied = recipe.look()
        message = "Look copied. It can be pasted on another photo or video."
    }

    fun pasteLook() = copied?.let { change(recipe.withLook(it)) }
    fun lookOnAll() = change(edit.styleAll(recipe)).also { message = "This look is now on the whole video" }

    fun lutFor(name: String): CubeLut? = synchronized(luts) {
        luts.getOrPut(name) { runCatching { File(lutFolder, "$name.cube").bufferedReader().use(CubeLut::parse) }.getOrNull() }
    }

    /** The file is copied into the app, so an edit can be opened again when the download is long gone. */
    fun importLut(uri: Uri) = viewModelScope.launch {
        runCatching {
            withContext(Dispatchers.IO) {
                val text = getApplication<Application>().contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                val lut = CubeLut.parse(text.reader().buffered())
                val plain = (lut.title ?: "Look").replace(Regex("[^\\p{L}\\p{N} _-]"), " ").trim().take(40).ifEmpty { "Look" }
                lutFolder.mkdirs()
                val name = generateSequence(1) { it + 1 }.map { if (it == 1) plain else "$plain $it" }
                    .first { n -> File(lutFolder, "$n.cube").let { !it.exists() || it.readText() == text } }
                File(lutFolder, "$name.cube").writeText(text)
                name
            }
        }.fold({
            lutNames = (lutNames + it).distinct().sorted()
            change(recipe.copy(lut = it))
        }, { message = "This LUT could not be read. ${it.message}" })
    }

    // Masks and spots

    fun showArea(on: Boolean) {
        showArea = on
        refresh()
    }

    fun chooseMask(index: Int) {
        mask = index
        refresh()
    }

    fun addMask(kind: MaskKind) {
        if (recipe.masks.size >= Recipe.MAX_MASKS) {
            message = "A photo can have ${Recipe.MAX_MASKS} masks"
            return
        }
        val (w, h) = size
        // In the middle of what is on screen. A new circle is round on a picture of any shape.
        val at = geometry.toPicture(0.5f, 0.5f)
        val r = 0.25f * minOf(w, h)
        val new = when (kind) {
            MaskKind.LINEAR -> Mask(kind, geometry.toPicture(0.5f, 0.2f), geometry.toPicture(0.5f, 0.6f))
            else -> Mask(kind, at, Point(at.x + r / w, at.y + r / h))
        }
        mask = recipe.masks.size
        showArea = true
        change(recipe.copy(masks = recipe.masks + new))
    }

    fun removeMask() = change(recipe.copy(masks = recipe.masks.filterIndexed { i, _ -> i != mask }))

    fun changeMask(gesture: Any? = null, change: (Mask) -> Mask) {
        val masks = recipe.masks
        if (mask !in masks.indices) return
        change(recipe.copy(masks = masks.mapIndexed { i, m -> if (i == mask) change(m) else m }), gesture)
    }

    /** [first] starts a new line. Otherwise the last one goes on. */
    fun paint(at: Point, first: Boolean) = changeMask("paint") { m ->
        val radius = brush / zoom
        val last = m.strokes.lastOrNull()
        m.copy(strokes = if (first || last == null) m.strokes + Stroke(listOf(at), radius, erasing) else m.strokes.dropLast(1) + last.copy(points = last.points + at))
    }

    fun addSpot(at: Point) {
        if (recipe.spots.size >= Recipe.MAX_SPOTS) {
            message = "A photo can have ${Recipe.MAX_SPOTS} spots"
            return
        }
        val (w, h) = size
        val radius = 0.02f / zoom
        // Starts beside the spot, where the picture is most likely the same, and on the side that has room.
        val away = 2.5f * radius * maxOf(w, h) / w
        spot = recipe.spots.size
        change(recipe.copy(spots = recipe.spots + Spot(at, Point(if (at.x + away < 0.97f) at.x + away else at.x - away, at.y), radius)))
    }

    fun changeSpot(gesture: Any? = null, change: (Spot) -> Spot) {
        if (spot in recipe.spots.indices) change(recipe.copy(spots = recipe.spots.mapIndexed { i, s -> if (i == spot) change(s) else s }), gesture)
    }

    fun removeSpot() = change(recipe.copy(spots = recipe.spots.filterIndexed { i, _ -> i != spot }))

    // Crop

    fun crop(value: Crop, gesture: Any?) = change(EditGeometry.drag(size.first, size.second, recipe, value), gesture)

    fun shape(aspect: Float?) {
        shape = aspect
        change(EditGeometry.shaped(size.first, size.second, recipe, aspect))
    }

    fun rotate() {
        shape = shape?.let { 1 / it }
        change(EditGeometry.turned(recipe))
    }

    fun flip() = change(recipe.copy(crop = recipe.crop.copy(flip = !recipe.crop.flip)))

    // Screen

    fun setScreen(surface: Surface?, width: Int = 0, height: Int = 0) {
        photo?.setScreen(surface, width, height)
        film?.setScreen(surface, width, height)
        if (surface != null) {
            screen = width to height
            refresh()
        }
    }

    fun look(zoom: Float, centre: Offset) {
        val most = (geometry.outWidth.toFloat() / screen.first.coerceAtLeast(1)).coerceAtLeast(geometry.outHeight.toFloat() / screen.second.coerceAtLeast(1)) * 8
        this.zoom = zoom.coerceIn(1f, most.coerceAtLeast(4f))
        // Kept to what the screen can reach, or a drag past the edge would have to be dragged back first.
        val v = viewOf(geometry, screen.first.coerceAtLeast(1), screen.second.coerceAtLeast(1), this.zoom, centre.x, centre.y)
        this.centre = Offset(v.left + v.width / 2, v.top + v.height / 2)
        refresh()
    }

    /** One pixel of the photo for one of the screen, or back to all of it. */
    fun toggleZoom(at: Offset) {
        val fit = minOf(screen.first.toFloat() / geometry.outWidth, screen.second.toFloat() / geometry.outHeight)
        if (zoom > 1.01f) look(1f, Offset(0.5f, 0.5f)) else look((1 / fit).coerceAtLeast(2f), at)
    }

    private fun refresh() {
        if (!ready) return
        val r = shown
        val lut = r.lut?.let(::lutFor)
        photo?.show(r, lut, zoom, centre.x, centre.y, if (tool == Tool.MASKS && showArea && !comparing && recipe.masks.isNotEmpty()) mask else -1)
        film?.show(r, lut)
    }

    // Video

    fun play() {
        val f = film ?: return
        if (playing) f.pause() else {
            if (edit.nextKept(position + 100_000) == null) seek(edit.kept.first().start)
            f.play()
        }
    }

    fun seek(us: Long) {
        val t = us.coerceIn(0, edit.duration - 1)
        position = t
        film?.seek(t)
        follow(t)
    }

    /** The dials always belong to the section that is on screen. */
    private fun follow(t: Long) {
        val i = edit.indexAt(t)
        if (i == section) return
        section = i
        refresh()
    }

    private fun tick() {
        ticking?.cancel()
        ticking = viewModelScope.launch {
            while (true) {
                delay(33)
                val f = film ?: break
                playing = f.playing
                if (!playing) continue
                val t = f.positionUs
                val next = edit.nextKept(t)
                when {
                    next == null -> {
                        f.pause()
                        seek(edit.kept.last().end - 1)
                    }
                    next > t + 1_000 -> seek(next)
                    else -> {
                        position = t
                        follow(t)
                    }
                }
            }
        }
    }

    fun split() {
        val next = edit.split(position)
        if (next === edit) {
            message = "A piece must be at least 0.2 seconds long"
            return
        }
        change(next)
        section = edit.indexAt(position)
        refresh()
    }

    fun toggleSection() {
        val next = edit.toggle(section)
        if (next === edit) message = "One piece has to stay" else change(next)
    }

    fun join() = change(edit.join(if (section > 0) section - 1 else 0)).also { section = edit.indexAt(position); refresh() }

    fun moveCut(index: Int, time: Long) {
        change(edit.moveCut(index, time), "cut$index")
        section = edit.indexAt(position)
    }

    private fun loadFrames() = viewModelScope.launch {
        val source = uri ?: return@launch
        val length = edit.duration
        withContext(Dispatchers.IO) {
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(getApplication(), source)
                for (i in 0 until STRIP) {
                    if (uri != source) break
                    val at = length * (2 * i + 1) / (2 * STRIP)
                    val full = if (android.os.Build.VERSION.SDK_INT >= 27) reader.getScaledFrameAtTime(at, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160) else reader.getFrameAtTime(at)
                    val small = full ?: continue
                    withContext(Dispatchers.Main) { if (uri == source) frames = frames + small }
                }
            } catch (_: Exception) {
                // The strip is a help and not needed for editing.
            } finally {
                reader.release()
            }
        }
    }

    // Saving

    fun save(quality: Int) {
        if (!ready || progress != null) return
        if (!changed) {
            message = "Nothing has been changed yet"
            return
        }
        film?.pause()
        val now = edit
        progress = 0f
        saving = viewModelScope.launch {
            try {
                val r = now.sections[0].recipe
                result = photo?.save(r, r.lut?.let(::lutFor), quality) { progress = it } ?: film?.save(now, ::lutFor) { progress = it }
                saved = now
                message = "Saved as a copy. The original is unchanged."
            } catch (e: CancellationException) {
                message = "Saving was stopped"
                throw e
            } catch (e: Exception) {
                message = "It could not be saved. ${e.message.orEmpty()}"
            } finally {
                progress = null
            }
        }
    }

    fun stopSaving() {
        saving?.cancel()
    }

    override fun onCleared() {
        release(photo, film)
    }

    private companion object {
        const val STRIP = 8
    }
}
