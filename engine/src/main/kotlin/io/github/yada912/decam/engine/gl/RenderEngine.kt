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
import io.github.yada912.decam.core.capability.GpuCaps
import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.frame.FrameRect
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

enum class ScopeMode { OFF, HISTOGRAM, PARADE }

data class Style(val contrast: Float = 0f, val saturation: Float = 1f, val warmth: Float = 0f, val strength: Float = 1f) {
    val isNeutral: Boolean get() = strength == 0f || (contrast == 0f && saturation == 1f && warmth == 0f)
}

data class RenderSettings(
    val style: Style = Style(),
    val lutEnabled: Boolean = false,
    /** True writes the LUT into the video. False shows it in the viewfinder and records the flat picture. */
    val bakeLut: Boolean = false,
    val peakingColor: FloatArray = floatArrayOf(1f, 0.27f, 0.23f),
    /** 0 turns peaking off. */
    val peakingThreshold: Float = 0f,
    val zebraLowIre: Float = -1f,
    val zebraHighIre: Float = -1f,
    val falseColor: Boolean = false,
    val scope: ScopeMode = ScopeMode.OFF,
    /** Where the scope goes in the viewfinder, 0..1 from the top left. */
    val scopeRect: FrameRect = FrameRect(0.03f, 0.12f, 0.34f, 0.10f),
    val scopeEveryNthFrame: Int = 1,
    val magnify: Float = 1f,
    val desqueeze: Float = 1f,
) {
    val hasOverlays: Boolean get() = peakingThreshold > 0f || zebraLowIre >= 0 || zebraHighIre >= 0 || falseColor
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
    private lateinit var input: SurfaceTexture
    private lateinit var inputSurface: Surface
    private var cameraTexture = 0
    private var lutTexture = 0
    private var lut: CubeLut? = null
    private val programs = HashMap<ShaderKey, GlProgram>()
    private var packProgram: GlProgram? = null
    private var scopes: ScopeRenderer? = null
    private var scopesFailed = false

    private class Target(val surface: Surface, val egl: EGLSurface, val rotation: Int)
    private class Encoder(val target: Target, val timeFor: (Long) -> Long?)
    private class Analysis(val target: Target, val width: Int, val height: Int, val wants: (Long) -> Boolean)

    private var preview: Target? = null
    private var encoder: Encoder? = null
    private var analysis: Analysis? = null

    private val textureMatrix = FloatArray(16)
    private val uvMatrix = FloatArray(16)
    private var bufferWidth = 1
    private var bufferHeight = 1
    private var sideways = true
    private var frames = 0L
    private var encoded = 0L
    private var totalNs = 0L
    private var worstNs = 0L

    @Volatile
    var settings = RenderSettings()

    @Volatile
    var onError: (Throwable) -> Unit = {}

    lateinit var gpu: GpuCaps
        private set

    init {
        blocking {
            egl = EglCore()
            gpu = readGpu()
            cameraTexture = IntArray(1).also { GLES30.glGenTextures(1, it, 0) }[0]
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture)
            for ((name, value) in listOf(
                GLES30.GL_TEXTURE_MIN_FILTER to GLES30.GL_LINEAR, GLES30.GL_TEXTURE_MAG_FILTER to GLES30.GL_LINEAR,
                GLES30.GL_TEXTURE_WRAP_S to GLES30.GL_CLAMP_TO_EDGE, GLES30.GL_TEXTURE_WRAP_T to GLES30.GL_CLAMP_TO_EDGE,
            )) GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, name, value)
            input = SurfaceTexture(cameraTexture)
            input.setOnFrameAvailableListener({ onFrame() }, handler)
            inputSurface = Surface(input)
        }
    }

    /**
     * The surface the camera writes to. Call before configuring a camera session.
     * [sensorOrientation] says whether the buffers arrive lying on their side.
     */
    fun prepareInput(width: Int, height: Int, sensorOrientation: Int): Surface {
        blocking {
            input.setDefaultBufferSize(width, height)
            bufferWidth = width
            bufferHeight = height
            sideways = sensorOrientation % 180 != 0
        }
        return inputSurface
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
            input.setOnFrameAvailableListener(null)
            preview?.let { egl.destroy(it.egl) }
            encoder?.let { egl.destroy(it.target.egl) }
            analysis?.let { egl.destroy(it.target.egl) }
            programs.values.forEach { it.release() }
            packProgram?.release()
            scopes?.release()
            GLES30.glDeleteTextures(2, intArrayOf(cameraTexture, lutTexture), 0)
            inputSurface.release()
            input.release()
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
        input.updateTexImage()
        input.getTransformMatrix(textureMatrix)
        val timestamp = input.timestamp
        val s = settings
        val lutReady = s.lutEnabled && lut != null

        encoder?.let { e ->
            val time = e.timeFor(timestamp) ?: return@let
            if (!egl.makeCurrent(e.target.egl)) return@let
            GLES30.glViewport(0, 0, egl.width(e.target.egl), egl.height(e.target.egl))
            drawCamera(e.target, ShaderKey(style = !s.style.isNeutral, lut = lutReady && s.bakeLut), s, 1f)
            egl.setPresentationTime(e.target.egl, time)
            if (egl.swap(e.target.egl)) encoded++
        }

        preview?.let { target ->
            if (!egl.makeCurrent(target.egl)) return@let
            val w = egl.width(target.egl)
            val h = egl.height(target.egl)
            val scopeRenderer = if (s.scope != ScopeMode.OFF) scopes() else null
            if (scopeRenderer != null && frames % s.scopeEveryNthFrame.coerceAtLeast(1) == 0L) {
                // The scope measures what will be recorded, not what the preview LUT makes it look like.
                scopeRenderer.update(s.scope == ScopeMode.PARADE) {
                    drawCamera(target, ShaderKey(style = !s.style.isNeutral, lut = lutReady && s.bakeLut), s, 1f, squareTarget = true)
                }
            }
            GLES30.glViewport(0, 0, w, h)
            drawCamera(target, ShaderKey(!s.style.isNeutral, lutReady, s.hasOverlays, s.bakeLut), s, s.magnify)
            scopeRenderer?.let {
                val r = s.scopeRect
                it.drawInto((r.left * w).toInt(), ((1 - r.top - r.height) * h).toInt(), (r.width * w).toInt(), (r.height * h).toInt())
            }
            egl.swap(target.egl)
        }

        analysis?.let { a ->
            if (!a.wants(timestamp) || !egl.makeCurrent(a.target.egl)) return@let
            GLES30.glViewport(0, 0, a.width / 4, a.height * 3 / 2)
            val program = packProgram ?: GlProgram.render(Shaders.VERTEX, Shaders.LUMA_PACK).also { packProgram = it }
            program.use()
            computeUv(a.width.toFloat() / a.height, 0, 1f, 1f)
            GLES30.glUniformMatrix4fv(program.uniform("uUvMatrixF"), 1, false, uvMatrix, 0)
            GLES30.glUniform2f(program.uniform("uLumaSize"), a.width.toFloat(), a.height.toFloat())
            bindCamera(program)
            GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
            egl.setPresentationTime(a.target.egl, timestamp)
            egl.swap(a.target.egl)
        }

        val took = System.nanoTime() - start
        frames++
        totalNs += took
        worstNs = maxOf(worstNs, took)
    }

    private fun drawCamera(target: Target, key: ShaderKey, s: RenderSettings, zoom: Float, squareTarget: Boolean = false) {
        val program = programs.getOrPut(key) { GlProgram.render(Shaders.VERTEX, Shaders.main(key)) }
        program.use()
        val w = egl.width(target.egl).toFloat()
        val h = egl.height(target.egl).toFloat()
        // The scope target is square but must see the same crop as the viewfinder it sits on.
        computeUv(w / h, target.rotation, zoom, if (key.overlays || squareTarget || target === preview) s.desqueeze else 1f)
        GLES30.glUniformMatrix4fv(program.uniform("uUvMatrix"), 1, false, uvMatrix, 0)
        bindCamera(program)
        if (key.style) {
            GLES30.glUniform4f(program.uniform("uStyle"), s.style.contrast, s.style.saturation, s.style.warmth, s.style.strength)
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
            GLES30.glUniform4f(program.uniform("uPeaking"), s.peakingColor[0], s.peakingColor[1], s.peakingColor[2], s.peakingThreshold)
            GLES30.glUniform2f(program.uniform("uZebra"), s.zebraLowIre, s.zebraHighIre)
            GLES30.glUniform1f(program.uniform("uFalseColor"), if (s.falseColor) 1f else 0f)
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun bindCamera(program: GlProgram) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTexture)
        GLES30.glUniform1i(program.uniform("uCamera"), 0)
    }

    /**
     * Fills [uvMatrix]: screen position to camera texture position, cropping to fill and turning by
     * [rotation]. The camera's own matrix is applied last, because it already carries the sensor
     * mounting angle, the front camera's mirroring and any padding in the buffer.
     */
    private fun computeUv(targetAspect: Float, rotation: Int, zoom: Float, desqueeze: Float) {
        val upright = if (sideways) bufferHeight.toFloat() / bufferWidth else bufferWidth.toFloat() / bufferHeight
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
        Matrix.scaleM(uvMatrix, 0, sx, sy, 1f)
        Matrix.translateM(uvMatrix, 0, -0.5f, -0.5f, 0f)
        val local = uvMatrix.copyOf()
        Matrix.multiplyMM(uvMatrix, 0, textureMatrix, 0, local, 0)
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
