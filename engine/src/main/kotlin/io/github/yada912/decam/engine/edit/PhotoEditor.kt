package io.github.yada912.decam.engine.edit

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.Surface
import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.edit.Develop
import io.github.yada912.decam.core.edit.EditGeometry
import io.github.yada912.decam.core.edit.LightMap
import io.github.yada912.decam.core.edit.PixelRect
import io.github.yada912.decam.core.edit.Recipe
import io.github.yada912.decam.core.edit.Shot
import io.github.yada912.decam.core.edit.Spot
import io.github.yada912.decam.core.edit.Tool
import io.github.yada912.decam.core.image.JpegTags
import io.github.yada912.decam.engine.capture.PhotoProcessor
import io.github.yada912.decam.engine.record.MediaStoreOutput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/** The open photo. [width] and [height] are upright. */
data class PhotoInfo(val width: Int, val height: Int, val shot: Shot, val hasRaw: Boolean)

/**
 * Edits one photo without ever changing it. A smaller copy is on the GPU for quick changes, and the parts that
 * are zoomed into are loaded in full. Saving goes through the same program, tile by tile, into a new file.
 */
class PhotoEditor(context: Context) {
    private val context = context.applicationContext
    private val stage = EditStage("decam-edit")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = EditStore(this.context)
    private val loading = Mutex()

    /** One way to read the photo: the finished JPEG, or the sensor data beside it. */
    private class Side(val source: PhotoSource, val base: Pixels, val texture: Loaded, val map: LightMap, val gain: Float, val shot: Shot) {
        val width = if (source.upright.sideways) source.height else source.width
        val height = if (source.upright.sideways) source.width else source.height
        val baseStep = (source.width + base.width - 1) / base.width
    }

    private class Scene(val recipe: Recipe, val lut: CubeLut?, val zoom: Float, val x: Float, val y: Float, val showMask: Int)
    private class Closeup(val side: Side, val rect: PixelRect, val step: Int, val loaded: Loaded)

    private lateinit var origin: Uri
    private var rawUri: Uri? = null
    private var jpeg: Side? = null
    private var raw: Side? = null
    private var mapped: Side? = null
    private var closeup: Closeup? = null
    private var closeupJob: Job? = null
    private var spotsFor: Pair<Side, List<Spot>>? = null
    private var spotLook = FloatArray(0)

    @Volatile
    private var scene = Scene(Recipe(), null, 1f, 0.5f, 0.5f, -1)

    private val _info = MutableStateFlow<PhotoInfo?>(null)
    val info: StateFlow<PhotoInfo?> = _info.asStateFlow()
    private val _histogram = MutableStateFlow<Histogram?>(null)
    val histogram: StateFlow<Histogram?> = _histogram.asStateFlow()

    /** What went wrong last, in words for the user. */
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    /** Opens [uri], or the original it was made from, and returns the edit that belongs to it. */
    suspend fun open(uri: Uri): Recipe = withContext(Dispatchers.IO) {
        val known = store.read(uri)
        val opened = known?.let { runCatching { JpegSource(context, it.origin) }.getOrNull() }
        val source = opened ?: JpegSource(context, uri)
        origin = if (opened != null) known.origin else uri
        rawUri = runCatching { DngSource.besides(context, origin) }.getOrNull()
        val side = prepare(source, source.shot, null)
        jpeg = side
        _info.value = PhotoInfo(side.width, side.height, side.shot, rawUri != null)
        val recipe = (if (opened != null) Recipe.fromJson(known.edit) else null) ?: Recipe()
        if (recipe.raw && !useRaw()) recipe.copy(raw = false) else recipe
    }

    /** Loads the sensor data. False means that it cannot be used, and [error] says why. */
    suspend fun useRaw(): Boolean = withContext(Dispatchers.IO) {
        loading.withLock {
            if (raw != null) return@withLock true
            val uri = rawUri ?: return@withLock false
            runCatching {
                val source = DngSource(context, uri)
                try {
                    raw = prepare(source, jpeg!!.shot.copy(kelvin = source.picture.kelvin), jpeg)
                } catch (e: Throwable) {
                    source.close()
                    throw e
                }
            }.onFailure { _error.value = "The raw file cannot be used: ${it.message ?: it}" }.isSuccess
        }
    }

    private suspend fun prepare(source: PhotoSource, shot: Shot, like: Side?): Side {
        val rect = PixelRect(0, 0, source.width, source.height)
        var step = 1
        while (maxOf(source.width, source.height) / step > BASE_SIZE) step *= 2
        val base = source.load(rect, step)
        var gain = 1f
        if (like != null) {
            // Raw data has no brightness of its own. It starts where the phone put the JPEG.
            gain = matchLight(like.base.luma(LightMap.SIZE, 1f).first, base.luma(LightMap.SIZE, 1f).first)
        }
        val (luma, w, h) = base.luma(LightMap.SIZE, 1f)
        val stored = LightMap.of(luma, w, h)
        val upright = source.upright
        val texture = withContext(stage.dispatcher) { upload(base, source) }
        return Side(source, base, texture, turned(stored, upright), gain, shot)
    }

    /**
     * How much brighter the JPEG is. Both hold the same scene, so the same share of each is darker than a given thing.
     * Only shares that the JPEG shows neither black nor cut off are compared.
     */
    private fun matchLight(jpeg: FloatArray, raw: FloatArray): Float {
        val a = jpeg.sortedArray()
        val b = raw.sortedArray()
        val ratios = (1..19).mapNotNull { i ->
            val seen = a[a.size * i / 20]
            val stored = b[b.size * i / 20]
            if (seen in 0.08f..0.85f && stored > 0.01f) Develop.toLinear(seen) / Develop.toLinear(stored) else null
        }.sorted()
        return if (ratios.isEmpty()) 1f else ratios[ratios.size / 2].coerceIn(0.25f, 16f)
    }

    /** The map is read in upright places, and the pixels may be stored lying down. */
    private fun turned(m: LightMap, upright: io.github.yada912.decam.core.edit.Upright): LightMap {
        if (upright.exif == 1) return m
        val w = if (upright.sideways) m.height else m.width
        val h = if (upright.sideways) m.width else m.height
        val t = upright.toStored
        val out = FloatArray(m.ab.size)
        for (y in 0 until h) for (x in 0 until w) {
            val u = (x + 0.5f) / w
            val v = (y + 0.5f) / h
            val sx = ((t[0] * u + t[1] * v + t[2]) * m.width).toInt().coerceIn(0, m.width - 1)
            val sy = ((t[3] * u + t[4] * v + t[5]) * m.height).toInt().coerceIn(0, m.height - 1)
            for (c in 0..1) out[(y * w + x) * 2 + c] = m.ab[(sy * m.width + sx) * 2 + c]
        }
        return LightMap(w, h, out)
    }

    private fun upload(p: Pixels, source: PhotoSource): Loaded {
        val texture = p.bitmap?.let(Developer::upload) ?: Developer.upload(p.linear!!, p.width, p.height)
        return Loaded(
            texture, p.rect.left.toFloat() / source.width, p.rect.top.toFloat() / source.height,
            p.rect.width.toFloat() / source.width, p.rect.height.toFloat() / source.height,
        )
    }

    fun setScreen(surface: Surface?, width: Int = 0, height: Int = 0) {
        stage.setScreen(surface, width, height)
        if (surface != null) redraw()
    }

    fun setBackground(red: Float, green: Float, blue: Float) = stage.blocking { stage.developer.background = floatArrayOf(red, green, blue) }

    /** Shows [recipe] enlarged [zoom] times around a point of the result. Cheap enough for every touch event. */
    fun show(recipe: Recipe, lut: CubeLut? = null, zoom: Float = 1f, x: Float = 0.5f, y: Float = 0.5f, showMask: Int = -1) {
        scene = Scene(recipe, lut, zoom, x, y, showMask)
        redraw()
    }

    private fun redraw() = stage.request {
        val s = scene
        runCatching {
            val side = sideFor(s.recipe) ?: return@request
            val g = EditGeometry(side.width, side.height, s.recipe)
            stage.onScreen {
                val view = viewOf(g, stage.screenWidth, stage.screenHeight, s.zoom, s.x, s.y)
                draw(side, s, g, view, topDown = false, sharpest(side, g, view, s.recipe))
            }
            if (s === scene) _histogram.value = stage.histogram { draw(side, s, g, View(), topDown = true, side.texture, plain = true) }
            _error.value = null
        }.onFailure { _error.value = "The picture could not be drawn: ${it.message}" }
    }

    private fun sideFor(r: Recipe) = if (r.raw) raw ?: jpeg else jpeg

    private fun draw(side: Side, s: Scene, g: EditGeometry, view: View, topDown: Boolean, from: Loaded, plain: Boolean = false) {
        if (mapped !== side) {
            stage.developer.setMap(side.map)
            mapped = side
        }
        // The map was made before the gain, and the shader brings it along.
        val recipe = if (s.recipe.raw && side === jpeg) s.recipe.copy(raw = false) else s.recipe
        stage.developer.draw(
            recipe, side.shot, s.lut, side.width, side.height, g, view, topDown,
            source = from, upright = side.source.upright, rawGain = side.gain, spotLook = matchSpots(side, recipe.spots), showMask = if (plain) -1 else s.showMask,
        )
    }

    /** How much brighter or redder the ring around a spot is than the ring around its source. */
    private fun matchSpots(side: Side, spots: List<Spot>): FloatArray {
        val key = side to spots
        if (key == spotsFor) return spotLook
        val m = side.source.upright.toStored
        val radius = maxOf(side.base.width, side.base.height).toFloat()
        spotLook = FloatArray(spots.size * 3)
        spots.forEachIndexed { i, spot ->
            fun around(x: Float, y: Float) = side.base.average(
                (m[0] * x + m[1] * y + m[2]) * side.base.width, (m[3] * x + m[4] * y + m[5]) * side.base.height, (spot.radius * radius).coerceAtLeast(2f),
            )
            val to = around(spot.at.x, spot.at.y)
            val from = around(spot.from.x, spot.from.y)
            for (c in 0..2) spotLook[i * 3 + c] = ((to[c] + 1e-3f) / (from[c] + 1e-3f)).coerceIn(0.25f, 4f)
        }
        spotsFor = key
        return spotLook
    }

    private fun margin(side: Side) = ceil(Developer.textureRadius(side.width, side.height)).toInt() + 12

    /** The spots that show in [view], with the places they copy from. */
    private fun needs(g: EditGeometry, view: View, r: Recipe) = r.spots.filter {
        val p = g.fromPicture(it.at)
        val reach = it.radius * maxOf(g.width, g.height) / minOf(g.outWidth, g.outHeight)
        p.x > view.left - reach && p.x < view.left + view.width + reach && p.y > view.top - reach && p.y < view.top + view.height + reach
    }.map { it.from to it.radius }

    /** The full-size part when it is ready, and the small copy until then. */
    private fun sharpest(side: Side, g: EditGeometry, view: View, r: Recipe): Loaded {
        val l = view.left.coerceIn(0f, 1f)
        val t = view.top.coerceIn(0f, 1f)
        val right = (view.left + view.width).coerceIn(0f, 1f)
        val bottom = (view.top + view.height).coerceIn(0f, 1f)
        val rect = g.source(l, t, right, bottom, side.source.upright, margin(side), needs(g, view, r))
        val shown = view.width * g.outWidth / stage.screenWidth // Pixels of the photo for each one on screen.
        var step = 1
        while (step * 2 <= shown || rect.width.toLong() * rect.height / (step * step) > CLOSEUP_PIXELS) step *= 2
        if (step >= side.baseStep) return side.texture
        closeup?.let { c ->
            if (c.side === side && c.step <= step && c.rect.left <= rect.left && c.rect.top <= rect.top && c.rect.right >= rect.right && c.rect.bottom >= rect.bottom) return c.loaded
        }
        closeupJob?.cancel()
        closeupJob = scope.launch(Dispatchers.IO) {
            delay(CLOSEUP_WAIT_MS)
            runCatching {
                val pixels = loading.withLock { side.source.load(rect, step) }
                withContext(stage.dispatcher) {
                    closeup?.loaded?.release()
                    closeup = Closeup(side, rect, step, upload(pixels, side.source))
                }
                redraw()
            }
        }
        return side.texture
    }

    /** Keeps the edit without saving a picture, so it is there the next time the photo is opened. */
    suspend fun remember(recipe: Recipe) = withContext(Dispatchers.IO) {
        runCatching { store.write(origin, origin, if (recipe.isNeutral) null else recipe.toJson()) }
        Unit
    }

    /** Draws [recipe] at full size. For tests, and the heart of [save]. The caller recycles the result. */
    internal suspend fun render(recipe: Recipe, lut: CubeLut? = null, progress: (Float) -> Unit = {}): Bitmap {
        if (recipe.raw && !useRaw()) error(_error.value ?: "The raw file cannot be used")
        val side = checkNotNull(sideFor(recipe)) { "No photo is open" }
        val g = EditGeometry(side.width, side.height, recipe)
        val s = Scene(recipe, lut, 1f, 0.5f, 0.5f, -1)
        val result = Bitmap.createBitmap(g.outWidth, g.outHeight, Bitmap.Config.ARGB_8888)
        val paper = android.graphics.Canvas(result)
        val copy = android.graphics.Paint().apply { blendMode() }
        val across = (g.outWidth + TILE - 1) / TILE
        val down = (g.outHeight + TILE - 1) / TILE
        try {
            for (i in 0 until across * down) {
                val left = i % across * TILE
                val top = i / across * TILE
                val w = minOf(TILE, g.outWidth - left)
                val h = minOf(TILE, g.outHeight - top)
                val view = View(left.toFloat() / g.outWidth, top.toFloat() / g.outHeight, w.toFloat() / g.outWidth, h.toFloat() / g.outHeight)
                val rect = g.source(view.left, view.top, view.left + view.width, view.top + view.height, side.source.upright, margin(side), needs(g, view, recipe))
                var step = 1
                while (maxOf(rect.width, rect.height) / step > MOST_TEXTURE) step *= 2
                val pixels = withContext(Dispatchers.IO) { loading.withLock { side.source.load(rect, step) } }
                val tile = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                withContext(stage.dispatcher) {
                    stage.egl.makeIdleCurrent()
                    val part = upload(pixels, side.source)
                    val canvas = Developer.Canvas(w, h)
                    try {
                        tile.copyPixelsFromBuffer(canvas.read { draw(side, s, g, view, topDown = true, part) })
                    } finally {
                        canvas.release()
                        part.release()
                    }
                }
                paper.drawBitmap(tile, left.toFloat(), top.toFloat(), copy)
                tile.recycle()
                progress((i + 1f) / (across * down))
            }
        } catch (e: Throwable) {
            result.recycle()
            throw e
        }
        return result
    }

    private fun android.graphics.Paint.blendMode() {
        xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC)
        isFilterBitmap = false
    }

    /** Writes a new photo beside the original and returns it. The original stays as it is. */
    suspend fun save(recipe: Recipe, lut: CubeLut? = null, quality: Int = 95, progress: (Float) -> Unit = {}): Uri = withContext(Dispatchers.Default) {
        try {
            val bitmap = render(recipe, lut, progress)
            val before = context.contentResolver.openInputStream(origin)?.use { it.readBytes() }
            // The tags of a photo sphere say where each pixel belongs, which is only true while nothing was moved.
            val sphere = if (!recipe.touches(Tool.CROP)) before?.let(JpegTags::xmp)?.takeIf { String(it).contains("GPano:") } else null
            val exif = before?.let(JpegTags::exif)?.let(JpegTags::withoutThumbnail)?.let(JpegTags::upright)?.let { JpegTags.zoned(it) }
            val file = try {
                PhotoProcessor.encode(bitmap, quality, exif, sphere)
            } finally {
                bitmap.recycle()
            }
            val name = (DngSource.nameOf(context, origin) ?: "DECAM").substringBeforeLast('.') + "_edit_" + System.currentTimeMillis().toString(36) + ".jpg"
            val saved = MediaStoreOutput(context).save(name, "image/jpeg", file) ?: throw java.io.IOException("The gallery did not take the photo")
            store.write(saved, origin, recipe.toJson())
            store.write(origin, origin, recipe.toJson())
            saved
        } catch (e: OutOfMemoryError) {
            throw java.io.IOException("This photo is too large for the free memory. Close other apps and try again")
        }
    }

    fun close() {
        scope.cancel()
        stage.release {
            closeup?.loaded?.release()
            listOfNotNull(jpeg, raw).forEach {
                it.texture.release()
                it.source.close()
            }
        }
    }

    private companion object {
        /** Enough for any phone's screen, and a tenth of the memory of a 50 megapixel photo. */
        const val BASE_SIZE = 2560
        const val CLOSEUP_PIXELS = 6_000_000L
        const val CLOSEUP_WAIT_MS = 120L
        const val TILE = 1024
        const val MOST_TEXTURE = 4096
    }
}
