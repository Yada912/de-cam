package io.github.yada912.decam.engine.edit

import android.graphics.Bitmap
import android.opengl.GLES30
import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.edit.Develop
import io.github.yada912.decam.core.edit.Dials
import io.github.yada912.decam.core.edit.EditGeometry
import io.github.yada912.decam.core.edit.LightMap
import io.github.yada912.decam.core.edit.MaskPainter
import io.github.yada912.decam.core.edit.Recipe
import io.github.yada912.decam.core.edit.Shot
import io.github.yada912.decam.core.edit.Spot
import io.github.yada912.decam.core.edit.Upright
import io.github.yada912.decam.engine.gl.GlException
import io.github.yada912.decam.engine.gl.GlProgram
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log2

/** A part of the stored picture on the GPU, in linear light. [left] to [height] are shares of the whole. */
internal class Loaded(val texture: Int, val left: Float, val top: Float, val width: Float, val height: Float) {
    fun release() = GLES30.glDeleteTextures(1, intArrayOf(texture), 0)
}

/** The part of the result to draw. It may reach beyond the picture, which shows the background. */
data class View(val left: Float = 0f, val top: Float = 0f, val width: Float = 1f, val height: Float = 1f)

/** Draws recipes with [DevelopShader]. Everything here belongs to the thread that owns the GL context. */
internal class Developer {
    private val programs = HashMap<DevelopKey, GlProgram>()
    private var curve = 0
    private var curveFor: List<Any>? = null
    private var lut = 0
    private var lutFor: List<Any?>? = null
    private var hasLut = false
    private var masks = 0
    private var masksFor: Any? = null
    private var map = 0

    var background = floatArrayOf(0f, 0f, 0f)

    /** The shapes of light in the open picture. Video has none. */
    fun setMap(value: LightMap?) {
        delete(map)
        map = 0
        if (value == null) return
        map = texture(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR)
        val data = floats(value.ab)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RG16F, value.width, value.height, 0, GLES30.GL_RG, GLES30.GL_FLOAT, data)
    }

    /**
     * [width] and [height] are the full size of the upright picture. [source] has all the pixels that [view] needs.
     * A frame of [video] has no map of light, masks or spots.
     */
    @Suppress("LongParameterList")
    fun draw(
        recipe: Recipe, shot: Shot, look: CubeLut?, width: Int, height: Int, geometry: EditGeometry, view: View, topDown: Boolean,
        source: Loaded, video: Boolean = false, upright: Upright = Upright(1), rawGain: Float = 1f, spotLook: FloatArray = FloatArray(0),
        showMask: Int = -1,
    ) {
        val r = recipe
        val curveReady = prepareCurve(r)
        prepareLut(r, look)
        val photo = !video
        val styleGrain = r.style.grain * r.style.intensity
        val grain = maxOf(r[Dials.GRAIN] / 100, styleGrain)
        val spots = if (photo) r.spots.take(Recipe.MAX_SPOTS) else emptyList()
        val areas = if (photo) r.masks.take(Recipe.MAX_MASKS) else emptyList()
        val key = DevelopKey(
            detail = listOf(Dials.NOISE, Dials.NOISE_COLOR, Dials.SHARPEN, Dials.TEXTURE).any { r[it] != 0f },
            curve = curveReady, lut = hasLut, map = photo && map != 0, masks = areas.isNotEmpty(), spots = spots.isNotEmpty(),
            fringe = r[Dials.FRINGE_RED] != 0f || r[Dials.FRINGE_BLUE] != 0f, effects = r[Dials.VIGNETTE] != 0f || grain > 0f,
        )
        if (programs.size > 40) clearPrograms()
        val p = programs.getOrPut(key) { GlProgram.render(DevelopShader.VERTEX, DevelopShader.fragment(key)) }
        p.use()
        GLES30.glUniform1i(p.uniform("uTopDown"), if (topDown) 1 else 0)
        GLES30.glUniform4f(p.uniform("uTile"), view.left, view.top, view.width, view.height)
        GLES30.glUniform3fv(p.uniform("uBackground"), 1, background, 0)
        // Matrices are kept row by row, which GL calls transposed.
        GLES30.glUniformMatrix3fv(p.uniform("uGeometry"), 1, true, geometry.matrix, 0)
        GLES30.glUniform3fv(p.uniform("uLens"), 1, geometry.lens, 0)
        GLES30.glUniform2f(p.uniform("uPixel"), 1f / width, 1f / height)
        GLES30.glUniform2f(p.uniform("uOutSize"), geometry.outWidth.toFloat(), geometry.outHeight.toFloat())
        val gains = Develop.gains(r, shot)
        GLES30.glUniform3f(p.uniform("uGain"), gains[0] * rawGain, gains[1] * rawGain, gains[2] * rawGain)
        // The more light is added, the earlier highlights bend, and an untouched JPEG is not bent at all.
        val push = log2(gains.max().coerceAtLeast(1f)).coerceAtMost(1f)
        GLES30.glUniform1f(p.uniform("uShoulder"), if (r.raw && photo) 0.7f else 1f - 0.3f * push)
        GLES30.glUniform1f(p.uniform("uCorners"), r[Dials.CORNERS] / 100)
        GLES30.glUniform4f(
            p.uniform("uLight"), r[Dials.HIGHLIGHTS] / 100, r[Dials.SHADOWS] / 100, r[Dials.DEHAZE] / 100, if (photo) r[Dials.CLARITY] / 100 else 0f,
        )
        if (key.fringe) GLES30.glUniform2f(p.uniform("uFringe"), r[Dials.FRINGE_RED] / 100 * 0.004f, r[Dials.FRINGE_BLUE] / 100 * 0.004f)
        if (key.detail) {
            GLES30.glUniform4f(p.uniform("uDetail"), r[Dials.NOISE] / 100, r[Dials.NOISE_COLOR] / 100, r[Dials.SHARPEN] / 100, r[Dials.TEXTURE] / 100)
            GLES30.glUniform3f(p.uniform("uDetail2"), r[Dials.SHARPEN_RADIUS], r[Dials.SHARPEN_MASK] / 100, textureRadius(width, height))
        }
        if (key.effects) {
            GLES30.glUniform3f(p.uniform("uVignette"), r[Dials.VIGNETTE] / 100, r[Dials.VIGNETTE_SIZE] / 100, r[Dials.VIGNETTE_FEATHER] / 100)
            // Sized by the picture, so grain looks the same on 2 and on 50 megapixels.
            val cell = maxOf(geometry.outWidth, geometry.outHeight) / 2400f * (0.5f + r[Dials.GRAIN_SIZE] / 50)
            GLES30.glUniform2f(p.uniform("uGrain"), grain, cell.coerceAtLeast(1f))
        }
        if (spots.isNotEmpty()) spots(p, spots, spotLook)
        if (areas.isNotEmpty()) {
            prepareMasks(r, width, height)
            bind(p, "uMasks", GLES30.GL_TEXTURE_2D, masks, 4)
            GLES30.glUniform1i(p.uniform("uMaskCount"), areas.size)
            GLES30.glUniform1i(p.uniform("uShowMask"), showMask)
            areas.forEachIndexed { i, m ->
                GLES30.glUniform4f(p.uniform("uMaskLight[$i]"), m[Dials.EXPOSURE], m[Dials.CONTRAST] / 100, m[Dials.HIGHLIGHTS] / 100, m[Dials.SHADOWS] / 100)
                GLES30.glUniform3fv(p.uniform("uMaskGain[$i]"), 1, Develop.whiteBalance(m[Dials.WARMTH], m[Dials.TINT], shot), 0)
                GLES30.glUniform4f(p.uniform("uMaskMore[$i]"), m[Dials.SATURATION] / 100, m[Dials.CLARITY] / 100, m.low, m.high)
            }
        }
        bind(p, "uPicture", GLES30.GL_TEXTURE_2D, source.texture, 0)
        GLES30.glUniformMatrix3fv(p.uniform("uStored"), 1, true, upright.toStored, 0)
        GLES30.glUniform4f(p.uniform("uLoaded"), source.left, source.top, source.width, source.height)
        if (key.map) bind(p, "uMap", GLES30.GL_TEXTURE_2D, map, 1)
        if (key.curve) bind(p, "uCurve", GLES30.GL_TEXTURE_2D, curve, 2)
        if (key.lut) {
            bind(p, "uLut", GLES30.GL_TEXTURE_3D, lut, 3)
            GLES30.glUniform1f(p.uniform("uLutSize"), Develop.LUT_POINTS.toFloat())
            GLES30.glUniform3f(p.uniform("uLutMin"), 0f, 0f, 0f)
            GLES30.glUniform3f(p.uniform("uLutMax"), 1f, 1f, 1f)
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    private fun spots(p: GlProgram, spots: List<Spot>, look: FloatArray) {
        GLES30.glUniform1i(p.uniform("uSpotCount"), spots.size)
        spots.forEachIndexed { i, s ->
            GLES30.glUniform4f(p.uniform("uSpots[$i]"), s.at.x, s.at.y, s.from.x - s.at.x, s.from.y - s.at.y)
            fun k(c: Int) = look.getOrElse(i * 3 + c) { 1f }
            GLES30.glUniform4f(p.uniform("uSpotLook[$i]"), k(0), k(1), k(2), s.radius)
        }
    }

    private fun prepareCurve(r: Recipe): Boolean {
        val key = listOf<Any>(r.curves, r[Dials.CONTRAST], r[Dials.WHITES], r[Dials.BLACKS])
        val table = if (key == curveFor && curve != 0) return true else Develop.curves(r) ?: return false
        if (curve == 0) curve = texture(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, curve)
        val rgba = FloatArray(Develop.CURVE_POINTS * 4) { if (it % 4 == 3) 1f else table[it / 4 * 3 + it % 4] }
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, Develop.CURVE_POINTS, 1, 0, GLES30.GL_RGBA, GLES30.GL_FLOAT, floats(rgba))
        curveFor = key
        return true
    }

    private fun prepareLut(r: Recipe, look: CubeLut?) {
        val key = listOf(r.style, r.lutStrength, look, r.values.filterKeys { k -> k == Dials.VIBRANCE.key || k == Dials.SATURATION.key || k.startsWith("mix.") || k.startsWith("grade") })
        if (key == lutFor) return
        val table = Develop.table(r, look)
        hasLut = table != null
        lutFor = key
        if (table == null) return
        if (lut == 0) lut = texture(GLES30.GL_TEXTURE_3D, GLES30.GL_NEAREST)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_3D, lut)
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
        GLES30.glTexImage3D(GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB16F, table.size, table.size, table.size, 0, GLES30.GL_RGB, GLES30.GL_FLOAT, floats(table.data))
    }

    private fun prepareMasks(r: Recipe, width: Int, height: Int) {
        // Only the area counts here. Its values are plain numbers for the shader.
        val key = r.masks.map { it.copy(values = emptyMap(), low = 0f, high = 1f) } to (width to height)
        if (key == masksFor && masks != 0) return
        val scale = MASK_SIZE.toFloat() / maxOf(width, height)
        val w = (width * scale).toInt().coerceAtLeast(1)
        val h = (height * scale).toInt().coerceAtLeast(1)
        if (masks == 0) masks = texture(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, masks)
        val data = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
        data.put(MaskPainter.paint(r.masks, w, h)).flip()
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, w, h, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, data)
        masksFor = key
    }

    private fun bind(p: GlProgram, name: String, target: Int, texture: Int, unit: Int) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(target, texture)
        GLES30.glUniform1i(p.uniform(name), unit)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
    }

    private fun clearPrograms() {
        programs.values.forEach { it.release() }
        programs.clear()
    }

    fun release() {
        clearPrograms()
        listOf(curve, lut, masks, map).forEach(::delete)
    }

    private fun delete(texture: Int) {
        if (texture != 0) GLES30.glDeleteTextures(1, intArrayOf(texture), 0)
    }

    /** A target of [width] by [height] that can be read back. With [linear] it takes and gives linear light, as a photo does. */
    class Canvas(val width: Int, val height: Int, linear: Boolean = false) {
        val texture = texture(GLES30.GL_TEXTURE_2D, if (linear) GLES30.GL_LINEAR else GLES30.GL_NEAREST)
        private val frame = IntArray(1).also { GLES30.glGenFramebuffers(1, it, 0) }[0]
        private val pixels: ByteBuffer by lazy { ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder()) }

        init {
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, if (linear) GLES30.GL_SRGB8_ALPHA8 else GLES30.GL_RGBA8, width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null)
            use {
                GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture, 0)
                if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) throw GlException("The GPU refused a picture of $width x $height")
            }
        }

        fun use(block: () -> Unit) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, frame)
            GLES30.glViewport(0, 0, width, height)
            try {
                block()
            } finally {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            }
        }

        fun read(block: () -> Unit): ByteBuffer {
            use {
                block()
                pixels.clear()
                GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 4)
                GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
            }
            val error = GLES30.glGetError()
            if (error != GLES30.GL_NO_ERROR) throw GlException("The GPU could not draw this: 0x${error.toString(16)}")
            pixels.rewind()
            return pixels
        }

        fun release() {
            GLES30.glDeleteFramebuffers(1, intArrayOf(frame), 0)
            GLES30.glDeleteTextures(1, intArrayOf(texture), 0)
        }
    }

    companion object {
        private const val MASK_SIZE = 768

        fun textureRadius(width: Int, height: Int) = (maxOf(width, height) / 700f).coerceAtLeast(2f)

        fun texture(target: Int, filter: Int): Int {
            val id = IntArray(1).also { GLES30.glGenTextures(1, it, 0) }[0]
            GLES30.glBindTexture(target, id)
            GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, filter)
            GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, filter)
            GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
            if (target == GLES30.GL_TEXTURE_3D) GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
            return id
        }

        fun floats(v: FloatArray): java.nio.FloatBuffer =
            ByteBuffer.allocateDirect(v.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(v).also { it.flip() }

        /** The GPU turns sRGB into linear light by itself when it reads such a texture. */
        fun upload(bitmap: Bitmap): Int {
            val data = ByteBuffer.allocateDirect(bitmap.width * bitmap.height * 4).order(ByteOrder.nativeOrder())
            bitmap.copyPixelsToBuffer(data)
            data.rewind()
            val id = texture(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_SRGB8_ALPHA8, bitmap.width, bitmap.height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, data)
            mipmaps()
            return id
        }

        fun upload(linear: FloatArray, width: Int, height: Int): Int {
            val id = texture(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR)
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4)
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, width, height, 0, GLES30.GL_RGBA, GLES30.GL_FLOAT, floats(linear))
            return id
        }

        /** A picture shown smaller than it is would shimmer without these. */
        private fun mipmaps() {
            GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        }
    }
}
