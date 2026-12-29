package io.github.yada912.decam.engine.gl

import android.graphics.SurfaceTexture
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLES31
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import io.github.yada912.decam.core.auto.AutoLook
import io.github.yada912.decam.core.auto.SceneMeter
import io.github.yada912.decam.core.capability.GpuCaps
import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.frame.DualConfig
import io.github.yada912.decam.core.frame.DualLayout
import io.github.yada912.decam.core.frame.FrameRect
import io.github.yada912.decam.core.monitor.MonitorKind
import io.github.yada912.decam.core.monitor.MonitorScreen
import io.github.yada912.decam.core.style.PhotoStyle
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What a pixel is shown as, in place of the picture. The order is the number the shader knows it by. */
enum class PictureView { NORMAL, FALSE_COLOR, CLIPPING, FOCUS_MAP }

data class RenderSettings(
    val style: PhotoStyle = PhotoStyle(),
    val lutEnabled: Boolean = false,
    /** True writes the LUT into the video. False shows it in the viewfinder and records the flat picture. */
    val bakeLut: Boolean = false,
    val peakingColor: FloatArray = floatArrayOf(1f, 0.27f, 0.23f),
    /** 0 turns peaking off. */
    val peakingThreshold: Float = 0f,
    val zebraLowIre: Float = -1f,
    val zebraHighIre: Float = -1f,
    val view: PictureView = PictureView.NORMAL,
    val clipLowIre: Float = 1f,
    val clipHighIre: Float = 99f,
    /** Small screens on top of the viewfinder. */
    val screens: List<MonitorScreen> = emptyList(),
    /** How much edge the peaking and focus screens need. The viewfinder's own peaking has its own switch. */
    val screenThreshold: Float = 0.12f,
    /** The zoom screen: how far in, and which point of the upright picture, 0..1 from the top left. */
    val zoom: Float = 4f,
    val zoomX: Float = 0.5f,
    val zoomY: Float = 0.5f,
    val scopeEveryNthFrame: Int = 1,
    val magnify: Float = 1f,
    val desqueeze: Float = 1f,
    /** How two cameras share the picture, once a second one is running. */
    val dual: DualConfig = DualConfig(),
    /** Gives the large place to the second camera. */
    val dualSwapped: Boolean = false,
) {
    val hasOverlays: Boolean get() = peakingThreshold > 0f || zebraLowIre >= 0 || zebraHighIre >= 0 || view != PictureView.NORMAL
}

data class RenderStats(val frames: Long, val encoded: Long, val averageCpuMs: Double, val worstCpuMs: Double)

/**
 * The single GPU graph. The camera writes into one texture, and every consumer is drawn from it:
 * encoder, viewfinder, scopes and scanner. No full-size frame is ever copied to the CPU, and no
 * full-size intermediate texture exists either.
 *
 * Order matters. The encoder is drawn first because a lost viewfinder frame is a flicker, while a
 * lost encoder frame is a permanent fault in the recording.
 */
class RenderEngine {
    private val thread = HandlerThread("decam-gl", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)

    private lateinit var egl: EglCore
    private lateinit var main: Input
    private var second: Input? = null
    private var lutTexture = 0
    private var lut: CubeLut? = null
    private val programs = HashMap<ShaderKey, GlProgram>()
    private var packProgram: GlProgram? = null
    private var scopes: ScopeRenderer? = null
    private var scopesFailed = false

    private class Target(val surface: Surface, val egl: EGLSurface, val rotation: Int)
    private class Encoder(val target: Target, val timeFor: (Long) -> Long?)
    private class Analysis(val target: Target, val width: Int, val height: Int, val wants: (Long) -> Boolean)

    /** One camera's pictures, kept as a texture that always holds the newest one. */
    private class Input(val texture: Int, val stream: SurfaceTexture) {
        val surface = Surface(stream)
        val matrix = FloatArray(16)
        var width = 1
        var height = 1
        var sideways = true
        var filled = false

        fun prepare(width: Int, height: Int, sensorOrientation: Int): Surface {
            stream.setDefaultBufferSize(width, height)
            this.width = width
            this.height = height
            sideways = sensorOrientation % 180 != 0
            return surface
        }

        fun update() {
            stream.updateTexImage()
            stream.getTransformMatrix(matrix)
            filled = true
        }

        fun release() {
            stream.setOnFrameAvailableListener(null)
            surface.release()
            stream.release()
            GLES30.glDeleteTextures(1, intArrayOf(texture), 0)
        }
    }

    private var preview: Target? = null
    private var encoder: Encoder? = null
    private var analysis: Analysis? = null
    private var tap: Analysis? = null

    private val uvMatrix = FloatArray(16)
    private var frames = 0L
    private var encoded = 0L
    private var totalNs = 0L
    private var worstNs = 0L

    @Volatile
    var settings = RenderSettings()

    /** The automatic mode's correction for the main camera. Apart from [settings], because it changes by itself. */
    @Volatile
    var look = AutoLook()

    private var meter: MeterReader? = null

    /** Hands out a small copy of the untouched picture, about every [everyMs]. Null stops it. */
    fun setMeter(everyMs: Long, onPicture: ((ByteArray) -> Unit)?) = blocking {
        egl.makeIdleCurrent()
        meter?.release()
        meter = onPicture?.let { MeterReader(SceneMeter.WIDTH, SceneMeter.HEIGHT, everyMs, it) }
    }

    @Volatile
    var onError: (Throwable) -> Unit = {}

    lateinit var gpu: GpuCaps
        private set

    init {
        blocking {
            egl = EglCore()
            gpu = readGpu()
            main = createInput { onFrame() }
        }
    }

    /**
     * The surface the camera writes to. Call before configuring a camera session.
     * [sensorOrientation] says whether the buffers arrive lying on their side.
     */
    fun prepareInput(width: Int, height: Int, sensorOrientation: Int): Surface {
        lateinit var surface: Surface
        blocking { surface = main.prepare(width, height, sensorOrientation) }
        return surface
    }

    /** The same for a second camera. Its picture shows up with its first frame, and the main camera sets the pace. */
    fun prepareSecondInput(width: Int, height: Int, sensorOrientation: Int): Surface {
        lateinit var surface: Surface
        blocking {
            second?.release()
            val input = createInput {
                egl.makeIdleCurrent()
                second?.update()
            }
            second = input
            surface = input.prepare(width, height, sensorOrientation)
        }
        return surface
    }

    fun removeSecondInput() = blocking {
        second?.release()
        second = null
    }

    private fun createInput(onFrame: () -> Unit): Input {
        egl.makeIdleCurrent()
        val texture = IntArray(1).also { GLES30.glGenTextures(1, it, 0) }[0]
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture)
        for ((name, value) in listOf(
            GLES30.GL_TEXTURE_MIN_FILTER to GLES30.GL_LINEAR, GLES30.GL_TEXTURE_MAG_FILTER to GLES30.GL_LINEAR,
            GLES30.GL_TEXTURE_WRAP_S to GLES30.GL_CLAMP_TO_EDGE, GLES30.GL_TEXTURE_WRAP_T to GLES30.GL_CLAMP_TO_EDGE,
        )) GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, name, value)
        val stream = SurfaceTexture(texture)
        stream.setOnFrameAvailableListener({ guarded(onFrame) }, handler)
        return Input(texture, stream)
    }

    /** Pass null when the view goes away. Returns only once the old surface is no longer in use. */
    fun setPreview(surface: Surface?, displayRotation: Int = 0) = blocking {
        preview?.let { egl.destroy(it.egl) }
        preview = surface?.let { window(it, displayRotation) }
    }

    /**
     * [timeFor] turns a sensor timestamp into the video's own time, or null to skip the frame.
     * [rotation] turns the picture against the device's natural upright position.
     */
    fun setEncoder(surface: Surface?, rotation: Int = 0, timeFor: (Long) -> Long? = { it }) = blocking {
        encoder?.let { egl.destroy(it.target.egl) }
        encoder = surface?.let { Encoder(window(it, rotation), timeFor) }
        encoded = 0
    }

    /** [wants] decides per frame whether the scanner is free. It must be quick. */
    fun setAnalysis(surface: Surface?, width: Int, height: Int, wants: (Long) -> Boolean) = blocking {
        analysis?.let { egl.destroy(it.target.egl) }
        analysis = surface?.let { Analysis(window(it, 0), width, height, wants) }
    }

    /** Upright frames without any style or overlay, for stitching and stacking. [surface] must take RGBA. */
    fun setTap(surface: Surface?, width: Int = 1, height: Int = 1, wants: (Long) -> Boolean = { false }) = blocking {
        tap?.let { egl.destroy(it.target.egl) }
        tap = surface?.let { Analysis(window(it, 0), width, height, wants) }
    }

    /** 33 points keep the whole table in the texture cache of small GPUs. */
    fun setLut(value: CubeLut?) {
        val ready = value?.let { if (it.size > 33) it.resampled(33) else it }
        handler.post { guarded { uploadLut(ready) } }
    }

    fun stats(): RenderStats {
        lateinit var result: RenderStats
        blocking {
            result = RenderStats(frames, encoded, if (frames == 0L) 0.0 else totalNs / 1e6 / frames, worstNs / 1e6)
            frames = 0
            totalNs = 0
            worstNs = 0
        }
        return result
    }

    fun release() {
        blocking {
            preview?.let { egl.destroy(it.egl) }
            encoder?.let { egl.destroy(it.target.egl) }
            analysis?.let { egl.destroy(it.target.egl) }
            tap?.let { egl.destroy(it.target.egl) }
            programs.values.forEach { it.release() }
            packProgram?.release()
            scopes?.release()
            meter?.release()
            GLES30.glDeleteTextures(1, intArrayOf(lutTexture), 0)
            second?.release()
            main.release()
            egl.release()
        }
        thread.quitSafely()
    }

    private fun window(surface: Surface, rotation: Int): Target {
        val target = Target(surface, egl.createWindow(surface), rotation)
        egl.makeCurrent(target.egl)
        egl.dontWaitForVsync()
        egl.makeIdleCurrent()
        return target
    }

    private fun onFrame() = guarded {
        val start = System.nanoTime()
        egl.makeIdleCurrent()
        main.update()
        val timestamp = main.stream.timestamp
        val s = settings
        val lutReady = s.lutEnabled && lut != null
        val looks = !look.changesNothing

        meter?.run(timestamp) {
            val program = programs.getOrPut(ShaderKey()) { GlProgram.render(Shaders.VERTEX, Shaders.main(ShaderKey())) }
            program.use()
            computeUv(main, SceneMeter.WIDTH.toFloat() / SceneMeter.HEIGHT, 0, 1f, 1f)
            GLES30.glUniformMatrix4fv(program.uniform("uUvMatrix"), 1, false, uvMatrix, 0)
            bindCamera(program, main)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        }

        encoder?.let { e ->
            val time = e.timeFor(timestamp) ?: return@let
            if (!egl.makeCurrent(e.target.egl)) return@let
            val key = ShaderKey(looks, !s.style.isNeutral, lut = lutReady && s.bakeLut)
            drawPicture(e.target, key, key, s)
            egl.setPresentationTime(e.target.egl, time)
            if (egl.swap(e.target.egl)) encoded++
        }

        tap?.let { t ->
            if (!t.wants(timestamp) || !egl.makeCurrent(t.target.egl)) return@let
            GLES30.glViewport(0, 0, t.width, t.height)
            drawCamera(t.target, ShaderKey(), s)
            egl.setPresentationTime(t.target.egl, timestamp)
            egl.swap(t.target.egl)
        }

        preview?.let { target ->
            if (!egl.makeCurrent(target.egl)) return@let
            val w = egl.width(target.egl)
            val h = egl.height(target.egl)
            val scopeKinds = s.screens.map { it.kind }.filter { !it.picture }
            val scopeRenderer = if (scopeKinds.isNotEmpty()) scopes() else null
            if (scopeRenderer != null && frames % s.scopeEveryNthFrame.coerceAtLeast(1) == 0L) {
                // The scope measures what will be recorded, not what the preview LUT makes it look like.
                scopeRenderer.update(scopeKinds) {
                    drawCamera(target, ShaderKey(looks, !s.style.isNeutral, lut = lutReady && s.bakeLut), s, squareTarget = true)
                }
            }
            drawPicture(
                target, ShaderKey(looks, !s.style.isNeutral, lutReady, s.hasOverlays, s.bakeLut), ShaderKey(looks, !s.style.isNeutral, lutReady, monitorAfterLut = s.bakeLut), s,
                zoom = s.magnify,
            )
            for (screen in s.screens) {
                val r = screen.rect
                val x = (r.left * w).toInt()
                val y = ((1 - r.top - r.height) * h).toInt()
                if (!screen.kind.picture) {
                    scopeRenderer?.drawInto(screen.kind, x, y, (r.width * w).toInt(), (r.height * h).toInt())
                    continue
                }
                GLES30.glViewport(x, y, (r.width * w).toInt(), (r.height * h).toInt())
                val zooms = screen.kind == MonitorKind.ZOOM
                drawCamera(
                    target, ShaderKey(looks, !s.style.isNeutral, lutReady, !zooms, s.bakeLut, dense = !zooms), screenSettings(s, screen.kind),
                    zoom = if (zooms) s.zoom else s.magnify, footprint = 1 / r.width, aimed = zooms,
                )
            }
            egl.swap(target.egl)
        }

        analysis?.let { a ->
            if (!a.wants(timestamp) || !egl.makeCurrent(a.target.egl)) return@let
            GLES30.glViewport(0, 0, a.width / 4, a.height * 3 / 2)
            val program = packProgram ?: GlProgram.render(Shaders.VERTEX, Shaders.LUMA_PACK).also { packProgram = it }
            program.use()
            computeUv(main, a.width.toFloat() / a.height, 0, 1f, 1f)
            GLES30.glUniformMatrix4fv(program.uniform("uUvMatrixF"), 1, false, uvMatrix, 0)
            GLES30.glUniform2f(program.uniform("uLumaSize"), a.width.toFloat(), a.height.toFloat())
            bindCamera(program, main)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            egl.setPresentationTime(a.target.egl, timestamp)
            egl.swap(a.target.egl)
        }

        val took = System.nanoTime() - start
        frames++
        totalNs += took
        worstNs = maxOf(worstNs, took)
    }

    private fun screenSettings(s: RenderSettings, kind: MonitorKind) = s.copy(
        zebraLowIre = -1f,
        zebraHighIre = -1f,
        peakingThreshold = if (kind == MonitorKind.PEAKING || kind == MonitorKind.FOCUS_MAP) s.screenThreshold else 0f,
        view = when (kind) {
            MonitorKind.CLIPPING -> PictureView.CLIPPING
            MonitorKind.FOCUS_MAP -> PictureView.FOCUS_MAP
            MonitorKind.FALSE_COLOR -> PictureView.FALSE_COLOR
            else -> PictureView.NORMAL
        },
    )

    /** The whole frame, which is one camera or two. [plain] draws the second camera, which has no focus or exposure aids. */
    private fun drawPicture(target: Target, key: ShaderKey, plain: ShaderKey, s: RenderSettings, zoom: Float = 1f) {
        val w = egl.width(target.egl)
        val h = egl.height(target.egl)
        val other = second?.takeIf { it.filled }
        if (other == null) {
            GLES30.glViewport(0, 0, w, h)
            return drawCamera(target, key, s, zoom)
        }
        val upright = if (target.rotation % 180 == 0) w.toFloat() / h else h.toFloat() / w
        val layout = DualLayout.of(s.dual, upright)
        val large = if (s.dualSwapped) other else main
        val small = if (s.dualSwapped) main else other
        fun draw(input: Input, at: FrameRect, k: ShaderKey, border: Int) {
            val r = DualLayout.turned(at, target.rotation)
            val x = Math.round(r.left * w)
            val y = Math.round(r.top * h)
            val rw = Math.round(r.width * w)
            val rh = Math.round(r.height * h)
            if (border > 0) {
                GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
                GLES30.glScissor(x - border, y - border, rw + 2 * border, rh + 2 * border)
                GLES30.glClearColor(0f, 0f, 0f, 1f)
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
                GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            }
            GLES30.glViewport(x, y, rw, rh)
            // The correction was worked out for the main camera and means nothing to the other one.
            drawCamera(target, if (input === main) k else k.copy(look = false), s, zoom, input = input, w = rw.toFloat(), h = rh.toFloat())
        }
        draw(large, layout.main, key, 0)
        draw(small, layout.second, plain, if (layout.framed) maxOf(2, minOf(w, h) / 270) else 0)
    }

    /** [footprint] is how many viewfinder pixels one drawn pixel covers. [aimed] centres the zoom on the chosen point. */
    private fun drawCamera(
        target: Target, key: ShaderKey, s: RenderSettings,
        zoom: Float = 1f, squareTarget: Boolean = false, footprint: Float = 1f, aimed: Boolean = false, input: Input = main,
        w: Float = egl.width(target.egl).toFloat(), h: Float = egl.height(target.egl).toFloat(),
    ) {
        val program = programs.getOrPut(key) { GlProgram.render(Shaders.VERTEX, Shaders.main(key)) }
        program.use()
        // The scope target is square but must see the same crop as the viewfinder it sits on.
        computeUv(input, w / h, target.rotation, zoom, if (key.overlays || squareTarget || target === preview) s.desqueeze else 1f, if (aimed) s.zoomX else 0.5f, if (aimed) 1 - s.zoomY else 0.5f)
        GLES30.glUniformMatrix4fv(program.uniform("uUvMatrix"), 1, false, uvMatrix, 0)
        bindCamera(program, input)
        if (key.look) look.let { GLES30.glUniform3f(program.uniform("uLook"), it.red, it.blue, it.lift) }
        if (key.style) {
            GLES30.glUniform4f(program.uniform("uStyle"), s.style.tone, s.style.color, s.style.warmth, s.style.intensity)
            GLES30.glUniform2f(program.uniform("uGrain"), s.style.grain * s.style.intensity, (frames % 997).toFloat())
        }
        if (key.lut) lut?.let {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexture)
            GLES30.glUniform1i(program.uniform("uLut"), 1)
            GLES30.glUniform1f(program.uniform("uLutSize"), it.size.toFloat())
            GLES30.glUniform3fv(program.uniform("uLutMin"), 1, it.domainMin, 0)
            GLES30.glUniform3fv(program.uniform("uLutMax"), 1, it.domainMax, 0)
        }
        if (key.overlays) {
            GLES30.glUniformMatrix4fv(program.uniform("uUvMatrixF"), 1, false, uvMatrix, 0)
            GLES30.glUniform2f(program.uniform("uTexel"), 1f / w, 1f / h)
            GLES30.glUniform2f(program.uniform("uFootprint"), footprint / w, footprint / h)
            // The focus map is measured against the same threshold when the viewfinder itself has no peaking.
            val threshold = if (s.peakingThreshold > 0 || s.view != PictureView.FOCUS_MAP) s.peakingThreshold else s.screenThreshold
            GLES30.glUniform4f(program.uniform("uPeaking"), s.peakingColor[0], s.peakingColor[1], s.peakingColor[2], threshold)
            GLES30.glUniform2f(program.uniform("uClip"), s.clipLowIre, s.clipHighIre)
            GLES30.glUniform2f(program.uniform("uZebra"), s.zebraLowIre, s.zebraHighIre)
            GLES30.glUniform1i(program.uniform("uView"), s.view.ordinal)
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun bindCamera(program: GlProgram, input: Input) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, input.texture)
        GLES30.glUniform1i(program.uniform("uCamera"), 0)
    }

    /**
     * Fills [uvMatrix]: screen position to camera texture position, cropping to fill and turning by
     * [rotation]. The camera's own matrix is applied last, because it already carries the sensor
     * mounting angle, the front camera's mirroring and any padding in the buffer.
     * [aimX] and [aimY] say what a zoom is centred on, 0..1 from the bottom left.
     */
    private fun computeUv(input: Input, targetAspect: Float, rotation: Int, zoom: Float, desqueeze: Float, aimX: Float = 0.5f, aimY: Float = 0.5f) {
        val upright = if (input.sideways) input.height.toFloat() / input.width else input.width.toFloat() / input.height
        val turned = rotation % 180 != 0
        // Squeeze runs along the sensor's long side.
        var content = if (turned) 1 / upright else upright
        content = if (content >= 1f) content * desqueeze else content / desqueeze
        var sx = 1f / zoom
        var sy = 1f / zoom
        if (content > targetAspect) sx *= targetAspect / content else sy *= content / targetAspect
        Matrix.setIdentityM(uvMatrix, 0)
        Matrix.translateM(uvMatrix, 0, 0.5f, 0.5f, 0f)
        Matrix.rotateM(uvMatrix, 0, rotation.toFloat(), 0f, 0f, 1f)
        // The aim stops where the zoomed picture would run over the edge.
        fun shift(aim: Float, size: Float) = ((aim - 0.5f) * size * zoom).coerceIn(-(zoom - 1) * size / 2, (zoom - 1) * size / 2)
        if (zoom > 1f) Matrix.translateM(uvMatrix, 0, shift(aimX, sx), shift(aimY, sy), 0f)
        Matrix.scaleM(uvMatrix, 0, sx, sy, 1f)
        Matrix.translateM(uvMatrix, 0, -0.5f, -0.5f, 0f)
        val local = uvMatrix.copyOf()
        Matrix.multiplyMM(uvMatrix, 0, input.matrix, 0, local, 0)
    }

    private fun scopes(): ScopeRenderer? {
        if (scopes != null || scopesFailed) return scopes
        if (!gpu.atLeast(3, 1) || gpu.computeStorageBlocks < 1) {
            scopesFailed = true
            return null
        }
        // A driver that lies about compute support costs the scopes, not the viewfinder.
        scopes = runCatching { ScopeRenderer() }.onFailure {
            scopesFailed = true
            onError(it)
        }.getOrNull()
        return scopes
    }

    private fun uploadLut(value: CubeLut?) {
        lut = value ?: return
        if (lutTexture == 0) lutTexture = IntArray(1).also { GLES30.glGenTextures(1, it, 0) }[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lutTexture)
        val data = ByteBuffer.allocateDirect(value.data.size * 4).order(ByteOrder.nativeOrder())
        data.asFloatBuffer().put(value.data)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB16F, value.size, value.size, value.size, 0, GLES30.GL_RGB, GLES30.GL_FLOAT, data,
        )
        // Only texelFetch reads this, so no filtering is needed. Half-float filtering is optional anyway.
        for ((name, v) in listOf(
            GLES30.GL_TEXTURE_MIN_FILTER to GLES30.GL_NEAREST, GLES30.GL_TEXTURE_MAG_FILTER to GLES30.GL_NEAREST,
            GLES30.GL_TEXTURE_WRAP_S to GLES30.GL_CLAMP_TO_EDGE, GLES30.GL_TEXTURE_WRAP_T to GLES30.GL_CLAMP_TO_EDGE,
            GLES30.GL_TEXTURE_WRAP_R to GLES30.GL_CLAMP_TO_EDGE,
        )) GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, name, v)
    }

    private fun readGpu(): GpuCaps {
        val v = IntArray(1)
        fun int(name: Int): Int {
            v[0] = 0
            GLES30.glGetIntegerv(name, v, 0)
            return v[0]
        }
        val major = int(GLES30.GL_MAJOR_VERSION)
        val minor = int(GLES30.GL_MINOR_VERSION)
        val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
        return GpuCaps(
            renderer = GLES30.glGetString(GLES30.GL_RENDERER).orEmpty(),
            glesMajor = major,
            glesMinor = minor,
            computeStorageBlocks = if (major > 3 || minor >= 1) int(GLES31.GL_MAX_COMPUTE_SHADER_STORAGE_BLOCKS) else 0,
            tenBitSurface = android.opengl.EGL14.eglQueryString(
                android.opengl.EGL14.eglGetDisplay(android.opengl.EGL14.EGL_DEFAULT_DISPLAY), android.opengl.EGL14.EGL_EXTENSIONS,
            ).orEmpty().contains("EGL_EXT_gl_colorspace_bt2020_hlg"),
            yuvTarget = extensions.contains("GL_EXT_YUV_target"),
        )
    }

    /** For tests: the scope counters, read back on the GL thread. */
    internal fun readScopeBins(): IntArray? {
        var result: IntArray? = null
        blocking { result = scopes?.readBins() }
        return result
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: RuntimeException) {
            onError(e)
        }
    }

    private fun blocking(block: () -> Unit) {
        val done = CountDownLatch(1)
        var failure: Throwable? = null
        handler.post {
            try {
                block()
            } catch (t: Throwable) {
                failure = t
            } finally {
                done.countDown()
            }
        }
        check(done.await(5, TimeUnit.SECONDS)) { "The GL thread is stuck" }
        failure?.let { throw it }
    }
}
