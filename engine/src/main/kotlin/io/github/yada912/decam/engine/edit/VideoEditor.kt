@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package io.github.yada912.decam.engine.edit

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.MediaFormatUtil
import androidx.media3.container.Mp4OrientationData
import androidx.media3.muxer.BufferInfo
import androidx.media3.muxer.Mp4Muxer
import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.edit.Dials
import io.github.yada912.decam.core.edit.EditGeometry
import io.github.yada912.decam.core.edit.Recipe
import io.github.yada912.decam.core.edit.Section
import io.github.yada912.decam.core.edit.Shot
import io.github.yada912.decam.core.edit.VideoEdit
import io.github.yada912.decam.core.record.Bitrates
import io.github.yada912.decam.core.record.VideoCodec
import io.github.yada912.decam.engine.gl.GlProgram
import io.github.yada912.decam.engine.record.MediaStoreOutput
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** The open video. [width] and [height] are upright. */
data class VideoInfo(val width: Int, val height: Int, val durationUs: Long, val hasSound: Boolean)

/** Where a player or decoder puts its pictures. The newest one is kept as an ordinary texture. */
private class Film(width: Int, height: Int, handler: Handler, onFrame: () -> Unit) {
    private val external = Developer.texture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_LINEAR)
    private val stream = SurfaceTexture(external).apply { setOnFrameAvailableListener({ onFrame() }, handler) }
    private val copy = GlProgram.render(DevelopShader.VERTEX, DevelopShader.FRAME)
    private val canvas = Developer.Canvas(width, height, linear = true)
    private val matrix = FloatArray(16)
    val surface = Surface(stream)
    val picture = Loaded(canvas.texture, 0f, 0f, 1f, 1f)
    var filled = false
        private set

    fun update() {
        stream.updateTexImage()
        stream.getTransformMatrix(matrix)
        canvas.use {
            copy.use()
            GLES30.glUniform1i(copy.uniform("uTopDown"), 1)
            GLES30.glUniformMatrix4fv(copy.uniform("uFrame"), 1, false, matrix, 0)
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, external)
            GLES30.glUniform1i(copy.uniform("uPicture"), 0)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        }
        filled = true
    }

    fun release() {
        stream.setOnFrameAvailableListener(null)
        surface.release()
        stream.release()
        copy.release()
        canvas.release()
        GLES30.glDeleteTextures(1, intArrayOf(external), 0)
    }
}

/** Plays a video with its cuts and looks applied, and writes the result into a new file. */
class VideoEditor(context: Context) {
    private val context = context.applicationContext
    private val stage = EditStage("decam-film")
    private val store = EditStore(this.context)
    private lateinit var origin: Uri
    private lateinit var film: Film
    private var player: MediaPlayer? = null

    private class Scene(val recipe: Recipe, val lut: CubeLut?)

    @Volatile
    private var scene = Scene(Recipe(), null)

    private val _info = MutableStateFlow<VideoInfo?>(null)
    val info: StateFlow<VideoInfo?> = _info.asStateFlow()
    private val _histogram = MutableStateFlow<Histogram?>(null)
    val histogram: StateFlow<Histogram?> = _histogram.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()
    private var frames = 0

    /** Opens [uri], or the original it was made from, and returns the edit that belongs to it. */
    suspend fun open(uri: Uri): VideoEdit = withContext(Dispatchers.IO) {
        val known = store.read(uri)?.takeIf { e -> runCatching { context.contentResolver.openFileDescriptor(e.origin, "r")!!.close() }.isSuccess }
        origin = known?.origin ?: uri
        val info = MediaMetadataRetriever().let { m ->
            try {
                m.setDataSource(context, origin)
                fun number(key: Int) = m.extractMetadata(key)?.toLongOrNull() ?: 0
                val turned = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0L
                val w = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
                val h = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
                VideoInfo(if (turned) h else w, if (turned) w else h, number(MediaMetadataRetriever.METADATA_KEY_DURATION) * 1000, m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null)
            } finally {
                m.release()
            }
        }
        if (info.width < 16 || info.durationUs <= 0) throw java.io.IOException("This video cannot be read")
        stage.blocking { film = Film(info.width, info.height, stage.handler) { onFrame() } }
        val ready = CompletableDeferred<Unit>()
        withContext(Dispatchers.Main) {
            player = MediaPlayer().apply {
                setDataSource(context, origin)
                setSurface(film.surface)
                setOnPreparedListener { ready.complete(Unit) }
                setOnErrorListener { _, what, extra ->
                    ready.completeExceptionally(java.io.IOException("This video cannot be played ($what, $extra)"))
                    true
                }
                prepareAsync()
            }
            ready.await()
            seek(0)
        }
        _info.value = info
        known?.let { VideoEdit.fromJson(it.edit, info.durationUs) } ?: VideoEdit.of(info.durationUs)
    }

    private fun onFrame() {
        stage.egl.makeIdleCurrent()
        film.update()
        draw()
    }

    fun setScreen(surface: Surface?, width: Int = 0, height: Int = 0) {
        stage.setScreen(surface, width, height)
        if (surface != null) stage.request(::draw)
    }

    fun setBackground(red: Float, green: Float, blue: Float) = stage.blocking { stage.developer.background = floatArrayOf(red, green, blue) }

    /** The look of the moment being shown. */
    fun show(recipe: Recipe, lut: CubeLut? = null) {
        scene = Scene(recipe, lut)
        stage.request(::draw)
    }

    private fun draw() {
        val info = _info.value ?: return
        if (!film.filled) return
        val s = scene
        val g = EditGeometry(info.width, info.height, Recipe().with(Dials.DISTORTION, s.recipe[Dials.DISTORTION]))
        fun picture(view: View, topDown: Boolean) =
            stage.developer.draw(s.recipe, Shot(), s.lut, info.width, info.height, g, view, topDown, film.picture, video = true)
        runCatching {
            stage.onScreen { picture(viewOf(g, stage.screenWidth, stage.screenHeight), false) }
            // Reading back makes the GPU wait, so playing video is measured only now and then.
            if (player?.isPlaying != true || frames++ % 6 == 0) _histogram.value = stage.histogram { picture(View(), true) }
        }.onFailure { _error.value = "The picture could not be drawn: ${it.message}" }
    }

    val positionUs: Long get() = (player?.currentPosition ?: 0) * 1000L
    val playing: Boolean get() = player?.isPlaying == true

    fun play() {
        player?.start()
    }

    fun pause() {
        player?.takeIf { it.isPlaying }?.pause()
    }

    fun seek(us: Long) {
        player?.seekTo(us / 1000, MediaPlayer.SEEK_CLOSEST)
    }

    suspend fun remember(edit: VideoEdit) = withContext(Dispatchers.IO) {
        runCatching { store.write(origin, origin, if (edit.changesNothing) null else edit.toJson()) }
        Unit
    }

    /** Writes the kept sections with their looks into a new video. The original stays as it is. */
    suspend fun save(edit: VideoEdit, luts: (String) -> CubeLut?, progress: (Float) -> Unit = {}): Uri = withContext(Dispatchers.IO) {
        val name = (DngSource.nameOf(context, origin) ?: "DECAM").substringBeforeLast('.') + "_edit_" + System.currentTimeMillis().toString(36) + ".mp4"
        val out = MediaStoreOutput(context).create(name, "video/mp4")
        try {
            VideoExport(context, origin, edit, luts).run(out.stream, progress)
        } catch (e: Throwable) {
            out.discard()
            throw e
        }
        val saved = out.publish() ?: throw java.io.IOException("The gallery did not take the video")
        store.write(saved, origin, edit.toJson())
        store.write(origin, origin, edit.toJson())
        saved
    }

    fun close() {
        player?.release()
        player = null
        stage.release { if (::film.isInitialized) film.release() }
    }
}

/**
 * Decoder to GPU to encoder, with its own GL context, as fast as the phone can. Sound is copied and not encoded
 * again, so it loses nothing and cuts land within one sound frame, about 21 ms.
 */
internal class VideoExport(private val context: Context, private val uri: Uri, private val edit: VideoEdit, private val luts: (String) -> CubeLut?) {
    private val muxerInfo = MediaCodec.BufferInfo()
    private var videoTrack = -1

    suspend fun run(output: java.io.FileOutputStream, progress: (Float) -> Unit) {
        val stage = EditStage("decam-export")
        val callbacks = HandlerThread("decam-export-frames").apply { start() }
        try {
            withContext(stage.dispatcher) {
                // The first decoder is the phone's fastest. Some fail on some videos, so the next one is tried from the start.
                val names = decoders()
                for ((i, name) in names.withIndex()) {
                    try {
                        convert(stage, Handler(callbacks.looper), name, output, progress)
                        break
                    } catch (e: MediaCodec.CodecException) {
                        if (i == names.lastIndex) throw e
                        Log.w("DECAM", "$name failed, trying ${names[i + 1]}", e)
                        output.channel.truncate(0).position(0)
                        videoTrack = -1
                    }
                }
            }
        } finally {
            stage.release {}
            callbacks.quitSafely()
        }
    }

    private fun decoders(): List<String> {
        val source = extractor("video/") ?: throw java.io.IOException("There is no picture in this video")
        val mime = try {
            source.getTrackFormat(trackOf(source, "video/")).getString(MediaFormat.KEY_MIME)!!
        } finally {
            source.release()
        }
        return MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .filter { c -> !c.isEncoder && c.supportedTypes.any { it.equals(mime, true) } }.map { it.name }.distinct().take(3)
            .ifEmpty { throw java.io.IOException("This phone cannot read $mime video") }
    }

    private suspend fun convert(stage: EditStage, callbacks: Handler, decoderName: String, output: java.io.FileOutputStream, progress: (Float) -> Unit) {
        val pictures = extractor("video/") ?: throw java.io.IOException("There is no picture in this video")
        val sounds = extractor("audio/")
        val format = pictures.getTrackFormat(trackOf(pictures, "video/"))
        val width = format.getInteger(MediaFormat.KEY_WIDTH)
        val height = format.getInteger(MediaFormat.KEY_HEIGHT)
        val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
        // Frames keep lying the way they were recorded, and the file says how to turn them, as for a new recording.
        format.setInteger(MediaFormat.KEY_ROTATION, 0)
        val muxer = Mp4Muxer.Builder(output).setSampleBatchingEnabled(false).build()
        muxer.addMetadataEntry(Mp4OrientationData(rotation))
        val encoder = encoder(format, width, height)
        val input = encoder.createInputSurface()
        val window = stage.egl.createWindow(input)
        val arrived = Semaphore(0)
        val film = Film(width, height, callbacks) { arrived.release() }
        val decoder = MediaCodec.createByCodecName(decoderName)
        try {
            decoder.configure(format, film.surface, null, 0)
            decoder.start()
            encoder.start()
            val sound = sounds?.let { Sound(it, muxer) }
            val total = edit.outputDuration
            var before = 0L
            for ((index, section) in edit.kept.withIndex()) {
                if (index > 0) decoder.flush()
                pictures.seekTo(section.start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                sound?.begin(section, before)
                val recipe = section.recipe.copy(raw = false)
                val look = recipe.lut?.let(luts)
                val g = EditGeometry(width, height, Recipe().with(Dials.DISTORTION, recipe[Dials.DISTORTION]))
                decode(pictures, decoder, section) { time ->
                    coroutineContext.ensureActive()
                    if (!arrived.tryAcquire(5, TimeUnit.SECONDS)) throw java.io.IOException("The video decoder stopped")
                    stage.egl.makeCurrent(window)
                    film.update()
                    GLES30.glViewport(0, 0, width, height)
                    stage.developer.draw(recipe, Shot(), look, width, height, g, View(), false, film.picture, video = true)
                    val at = before + time - section.start
                    stage.egl.setPresentationTime(window, at * 1000)
                    stage.egl.swap(window)
                    drain(encoder, muxer, sound, false)
                    progress((at.toFloat() / total).coerceIn(0f, 1f))
                }
                before += section.length
            }
            encoder.signalEndOfInputStream()
            drain(encoder, muxer, sound, true)
            sound?.finish()
            muxer.close()
        } finally {
            runCatching { decoder.stop() }
            decoder.release()
            runCatching { encoder.stop() }
            encoder.release()
            stage.egl.destroy(window)
            input.release()
            film.release()
            pictures.release()
            sounds?.release()
        }
    }

    /** Calls [show] for each frame of [section] in order, right after the frame was sent to the film. */
    private suspend fun decode(from: MediaExtractor, decoder: MediaCodec, section: Section, show: suspend (Long) -> Unit) {
        val info = MediaCodec.BufferInfo()
        var fed = false
        var stalled = 0
        while (true) {
            if (!fed) {
                val i = decoder.dequeueInputBuffer(2_000)
                if (i >= 0) {
                    val size = from.readSampleData(decoder.getInputBuffer(i)!!, 0)
                    // Frames can be stored out of order, so a little more than the section is read.
                    if (size < 0 || from.sampleTime > section.end + 500_000) {
                        decoder.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        fed = true
                    } else {
                        decoder.queueInputBuffer(i, 0, size, from.sampleTime, 0)
                        from.advance()
                    }
                }
            }
            val o = decoder.dequeueOutputBuffer(info, 5_000)
            if (o < 0) {
                if (o == MediaCodec.INFO_TRY_AGAIN_LATER && ++stalled > 2_000) throw java.io.IOException("The video decoder stopped")
                continue
            }
            stalled = 0
            val time = info.presentationTimeUs
            val wanted = info.size > 0 && time >= section.start && time < section.end
            decoder.releaseOutputBuffer(o, wanted)
            if (wanted) show(time)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || time >= section.end && info.size > 0) return
        }
    }

    private fun drain(encoder: MediaCodec, muxer: Mp4Muxer, sound: Sound?, toEnd: Boolean) {
        var quiet = 0
        while (true) {
            val o = encoder.dequeueOutputBuffer(muxerInfo, if (toEnd) 10_000 else 0)
            if (o == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!toEnd) return
                if (++quiet > 1_000) throw java.io.IOException("The video encoder stopped")
                continue
            }
            quiet = 0
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                videoTrack = muxer.addTrack(MediaFormatUtil.createFormatFromMediaFormat(encoder.outputFormat))
                sound?.addTrack()
                continue
            }
            if (o < 0) continue
            val config = muxerInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
            if (muxerInfo.size > 0 && !config) {
                val data = encoder.getOutputBuffer(o)!!
                data.position(muxerInfo.offset).limit(muxerInfo.offset + muxerInfo.size)
                val key = if (muxerInfo.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0) C.BUFFER_FLAG_KEY_FRAME else 0
                sound?.pump(muxerInfo.presentationTimeUs)
                muxer.writeSampleData(videoTrack, data, BufferInfo(muxerInfo.presentationTimeUs, muxerInfo.size, key))
            }
            encoder.releaseOutputBuffer(o, false)
            if (muxerInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
        }
    }

    /** Copies sound for the kept sections. It stays just ahead of the picture, so players need not jump in the file. */
    private inner class Sound(private val from: MediaExtractor, private val muxer: Mp4Muxer) {
        private val format = from.getTrackFormat(trackOf(from, "audio/"))
        private val buffer = ByteBuffer.allocateDirect(256 * 1024)
        private val sections = ArrayDeque<Pair<Section, Long>>()
        private var current: Pair<Section, Long>? = null
        private var track = -1

        fun begin(section: Section, before: Long) {
            sections.addLast(section to before)
        }

        fun addTrack() {
            if (track >= 0) return
            track = muxer.addTrack(
                if (format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_RAW) {
                    Format.Builder().setSampleMimeType(MimeTypes.AUDIO_RAW).setChannelCount(format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
                        .setSampleRate(format.getInteger(MediaFormat.KEY_SAMPLE_RATE)).setPcmEncoding(C.ENCODING_PCM_16BIT).build()
                } else MediaFormatUtil.createFormatFromMediaFormat(format),
            )
        }

        fun pump(until: Long) {
            while (track >= 0) {
                val (section, before) = current ?: (sections.removeFirstOrNull() ?: return).also {
                    from.seekTo(it.first.start, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                    current = it
                }
                val time = from.sampleTime
                if (time < 0 || time >= section.end) {
                    current = null
                    continue
                }
                if (time < section.start) {
                    from.advance()
                    continue
                }
                val at = before + time - section.start
                if (at > until + 200_000) return
                buffer.clear()
                val size = from.readSampleData(buffer, 0)
                if (size > 0) {
                    buffer.position(0).limit(size)
                    muxer.writeSampleData(track, buffer, BufferInfo(at, size, C.BUFFER_FLAG_KEY_FRAME))
                }
                from.advance()
            }
        }

        fun finish() = pump(Long.MAX_VALUE / 2)
    }

    private fun encoder(source: MediaFormat, width: Int, height: Int): MediaCodec {
        val fps = if (source.containsKey(MediaFormat.KEY_FRAME_RATE)) source.getInteger(MediaFormat.KEY_FRAME_RATE).coerceIn(1, 240) else 30
        val hevc = source.getString(MediaFormat.KEY_MIME) == VideoCodec.HEVC.mime
        val codec = if (hevc && hasHardware(VideoCodec.HEVC.mime)) VideoCodec.HEVC else VideoCodec.H264
        val usual = Bitrates.recommended(width, height, fps.toDouble(), codec)
        // A second pass through an encoder costs a little quality. More data than the first time makes up for it.
        val bitrate = if (source.containsKey(MediaFormat.KEY_BIT_RATE)) maxOf(usual, (source.getInteger(MediaFormat.KEY_BIT_RATE) * 1.15).toInt()) else usual
        val format = MediaFormat.createVideoFormat(codec.mime, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        }
        return MediaCodec.createEncoderByType(codec.mime).apply { configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE) }
    }

    private fun hasHardware(mime: String) = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any {
        it.isEncoder && mime in it.supportedTypes && if (android.os.Build.VERSION.SDK_INT >= 29) it.isHardwareAccelerated else !it.name.startsWith("OMX.google")
    }

    private fun isKind(e: MediaExtractor, i: Int, kind: String) = e.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty().startsWith(kind)

    private fun trackOf(e: MediaExtractor, kind: String) = (0 until e.trackCount).firstOrNull { isKind(e, it, kind) } ?: -1

    private fun extractor(kind: String): MediaExtractor? {
        val e = MediaExtractor()
        e.setDataSource(context, uri, null)
        val track = trackOf(e, kind)
        if (track < 0) {
            e.release()
            return null
        }
        e.selectTrack(track)
        return e
    }
}
