package io.github.yada912.decam.core

import io.github.yada912.decam.core.color.CubeLut
import io.github.yada912.decam.core.edit.Band
import io.github.yada912.decam.core.edit.Channel
import io.github.yada912.decam.core.edit.Crop
import io.github.yada912.decam.core.edit.Develop
import io.github.yada912.decam.core.edit.Dials
import io.github.yada912.decam.core.edit.EditGeometry
import io.github.yada912.decam.core.edit.History
import io.github.yada912.decam.core.edit.LightMap
import io.github.yada912.decam.core.edit.Mask
import io.github.yada912.decam.core.edit.MaskKind
import io.github.yada912.decam.core.edit.MaskPainter
import io.github.yada912.decam.core.edit.PixelRect
import io.github.yada912.decam.core.edit.Point
import io.github.yada912.decam.core.edit.RawException
import io.github.yada912.decam.core.edit.RawPicture
import io.github.yada912.decam.core.edit.Recipe
import io.github.yada912.decam.core.edit.Shot
import io.github.yada912.decam.core.edit.SmoothCurve
import io.github.yada912.decam.core.edit.Spot
import io.github.yada912.decam.core.edit.Stroke
import io.github.yada912.decam.core.edit.Tool
import io.github.yada912.decam.core.edit.Upright
import io.github.yada912.decam.core.edit.VideoEdit
import io.github.yada912.decam.core.edit.Zone
import io.github.yada912.decam.core.image.JpegTags
import io.github.yada912.decam.core.style.PhotoStyle
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class EditTest {
    // Recipe

    @Test
    fun `an untouched recipe asks for no work at all`() {
        val r = Recipe()
        assertTrue(r.isNeutral)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f), Develop.gains(r), 0f)
        assertNull(Develop.curves(r))
        assertNull(Develop.table(r))
    }

    @Test
    fun `every dial keeps its value and forgets its default`() {
        assertEquals("keys are unique", Dials.ALL.size, Dials.ALL.map { it.key }.toSet().size)
        for (d in Dials.ALL) {
            assertEquals(d.key, d.max, Recipe().with(d, 1e9f)[d], 0f)
            assertEquals(d.key, d.min, Recipe().with(d, -1e9f)[d], 0f)
            assertEquals(d.key, d.default, Recipe().with(d, Float.NaN)[d], 0f)
            assertTrue(d.key, Recipe().with(d, d.max).with(d, d.default).isNeutral)
            assertTrue(d.key, Recipe().with(d, d.max).touches(d.tool))
            assertTrue(d.key, Recipe().with(d, d.max).reset(d.tool).isNeutral)
        }
    }

    @Test
    fun `a recipe survives storage and broken text does not crash`() {
        val r = Recipe(
            curves = mapOf(Channel.RED to listOf(Point(0f, 0.1f), Point(1f, 0.9f))), style = PhotoStyle.PRESETS[1], crop = Crop(0.1f, 0.2f, 0.5f, 0.5f, 1, true),
            masks = listOf(Mask(MaskKind.BRUSH, strokes = listOf(Stroke(listOf(Point(0.1f, 0.1f)), 0.1f)))), spots = listOf(Spot(Point(0.1f, 0.1f), Point(0.2f, 0.2f), 0.02f)), raw = true,
        ).with(Dials.ISO, 1.5f)
        assertEquals(r, Recipe.fromJson(r.toJson()))
        assertNull(Recipe.fromJson("{\"values\": 3"))
        assertNotNull(Recipe.fromJson("{\"somethingNewer\": 3}"))
    }

    @Test
    fun `copying a look leaves crop and masks where they are`() {
        val here = Recipe(crop = Crop(0.1f, 0.1f, 0.5f, 0.5f), masks = listOf(Mask(MaskKind.LINEAR))).with(Dials.ANGLE, 5f).with(Dials.CONTRAST, 10f)
        val there = Recipe(crop = Crop(turns = 2)).with(Dials.SHADOWS, 40f).with(Dials.ANGLE, 20f)
        val r = here.withLook(there)
        assertEquals(here.crop, r.crop)
        assertEquals(1, r.masks.size)
        assertEquals(5f, r[Dials.ANGLE], 0f)
        assertEquals(40f, r[Dials.SHADOWS], 0f)
        assertEquals(0f, r[Dials.CONTRAST], 0f)
    }

    @Test
    fun `a drag is one step back`() {
        val h = History(0)
        for (i in 1..50) h.set(i, "drag")
        h.endGesture()
        h.set(60, "drag")
        h.undo()
        assertEquals(50, h.now)
        h.undo()
        assertEquals(0, h.now)
        assertFalse(h.canUndo)
        h.redo()
        assertEquals(50, h.now)
        h.set(7)
        assertFalse(h.canRedo)
    }

    // Colour

    @Test
    fun `one stop of ISO doubles the light and reads as double the ISO`() {
        val r = Recipe().with(Dials.ISO, 1f)
        assertArrayEquals(floatArrayOf(2f, 2f, 2f), Develop.gains(r), 1e-6f)
        val shot = Shot(iso = 200, exposureSeconds = 1 / 125.0, kelvin = 5000.0)
        assertEquals("400", Develop.describe(Dials.ISO, 1f, shot))
        assertEquals("1/250", Develop.describe(Dials.SHUTTER, -1f, shot))
        assertEquals("5000 K", Develop.describe(Dials.WARMTH, 0f, shot))
        assertEquals("+1.00", Develop.describe(Dials.ISO, 1f))
        assertEquals("0", Develop.describe(Dials.CONTRAST, -0.2f))
    }

    @Test
    fun `warmer light has more red and less blue at the same brightness`() {
        val shot = Shot(kelvin = 5000.0)
        val g = Develop.gains(Recipe().with(Dials.WARMTH, 50f), shot)
        assertTrue("${g.toList()}", g[0] > 1.03f && g[2] < 0.95f)
        assertEquals(1f, 0.2126f * g[0] + 0.7152f * g[1] + 0.0722f * g[2], 1e-4f)
        assertTrue("magenta", Develop.gains(Recipe().with(Dials.TINT, 40f), shot)[1] < 0.99f)
        assertEquals(6500.0, Develop.kelvin(Develop.warmth(6500.0, shot), shot), 1.0)
    }

    @Test
    fun `no slider makes the curve run backwards`() {
        for (c in listOf(-100f, 0f, 100f)) for (w in listOf(-100f, 0f, 100f)) for (b in listOf(-100f, 0f, 100f)) {
            val t = Develop.curves(Recipe().with(Dials.CONTRAST, c).with(Dials.WHITES, w).with(Dials.BLACKS, b)) ?: continue
            for (i in 3 until t.size) assertTrue("$c $w $b at $i", t[i] >= t[i - 3] - 1e-6f)
        }
    }

    @Test
    fun `a drawn curve meets its points and never overshoots`() {
        val points = listOf(Point(0f, 0f), Point(0.25f, 0.1f), Point(0.3f, 0.8f), Point(1f, 0.85f))
        val c = SmoothCurve(points)
        points.forEach { assertEquals(it.y, c.at(it.x), 1e-5f) }
        var last = 0f
        for (i in 0..1000) c.at(i / 1000f).let {
            assertTrue(it >= last - 1e-5f)
            last = it
        }
        val red = Develop.curves(Recipe(curves = mapOf(Channel.RED to points)))!!
        assertEquals("green stays straight", 511 / 1023f, red[511 * 3 + 1], 1e-5f)
    }

    private fun CubeLut.at(r: Float, g: Float, b: Float) = sample(r, g, b).copyOf()

    @Test
    fun `greys stay grey under every colour slider`() {
        var r = Recipe().with(Dials.VIBRANCE, 80f).with(Dials.SATURATION, 60f)
        for (b in Band.entries) r = r.with(Dials.mixHue(b), 70f).with(Dials.mixSaturation(b), 90f).with(Dials.mixLight(b), -50f)
        val t = Develop.table(r)!!
        for (i in 0..10) {
            val v = i / 10f
            assertArrayEquals(floatArrayOf(v, v, v), t.at(v, v, v), 2e-3f)
        }
    }

    @Test
    fun `the mixer changes its own colour and leaves the opposite one`() {
        val t = Develop.table(Recipe().with(Dials.mixSaturation(Band.BLUE), -100f))!!
        val blue = t.at(0.2f, 0.2f, 0.8f)
        assertTrue("${blue.toList()}", blue.max() - blue.min() < 0.05f)
        assertArrayEquals(floatArrayOf(0.8f, 0.6f, 0.2f), t.at(0.8f, 0.6f, 0.2f), 0.02f)
        val turned = Develop.table(Recipe().with(Dials.mixHue(Band.RED), 100f))!!.at(0.8f, 0.2f, 0.2f)
        assertTrue("red moves to orange: ${turned.toList()}", turned[1] > turned[2] + 0.15f)
    }

    @Test
    fun `grading tints its zone and keeps black and white clean`() {
        val t = Develop.table(Recipe().with(Dials.gradeHue(Zone.SHADOWS), 240f).with(Dials.gradeSaturation(Zone.SHADOWS), 100f))!!
        val dark = t.at(0.2f, 0.2f, 0.2f)
        val light = t.at(0.85f, 0.85f, 0.85f)
        assertTrue("${dark.toList()}", dark[2] > dark[0] + 0.08f)
        assertArrayEquals(floatArrayOf(0.85f, 0.85f, 0.85f), light, 0.01f)
        assertArrayEquals(floatArrayOf(0f, 0f, 0f), t.at(0f, 0f, 0f), 1e-3f)
        assertArrayEquals(floatArrayOf(1f, 1f, 1f), t.at(1f, 1f, 1f), 1e-3f)
    }

    @Test
    fun `a style in the editor is the same style as in the camera`() {
        val style = PhotoStyle.PRESETS.first { it.name == "Vivid" }
        val t = Develop.table(Recipe(style = style))!!
        val (r, g, b) = style.apply(0.5f, 0.25f, 0.75f)
        assertArrayEquals(floatArrayOf(r, g, b), t.at(0.5f, 0.25f, 0.75f), 0.01f)
        val half = Develop.table(Recipe(lutStrength = 0.5f), CubeLut.generate(9, "inverse") { x, y, z -> Triple(1 - x, 1 - y, 1 - z) })!!
        assertArrayEquals(floatArrayOf(0.5f, 0.5f, 0.5f), half.at(0.1f, 0.6f, 1f), 1e-3f)
    }

    // Light map and masks

    @Test
    fun `the light map follows a hard edge and smooths fine detail`() {
        val w = 128
        val luma = FloatArray(w * 64) { val x = it % w; (if (x < 64) 0.2f else 0.8f) + if ((x + it / w) % 2 == 0) 0.02f else -0.02f }
        val m = LightMap.of(luma, w, 64)
        fun base(x: Int, y: Int): Float = (y * w + x).let { m.ab[it * 2] * luma[it] + m.ab[it * 2 + 1] }
        assertEquals(0.2f, base(20, 32), 0.02f)
        assertEquals(0.8f, base(100, 32), 0.02f)
        assertTrue("the edge stays: ${base(60, 32)} ${base(67, 32)}", base(67, 32) - base(60, 32) > 0.45f)
        assertTrue("detail goes", kotlin.math.abs(base(20, 32) - base(21, 32)) < 0.012f)
    }

    @Test
    fun `masks land where they were put`() {
        val w = 100
        val h = 50
        val gradient = Mask(MaskKind.LINEAR, Point(0.2f, 0.5f), Point(0.8f, 0.5f))
        val circle = Mask(MaskKind.RADIAL, Point(0.5f, 0.5f), Point(0.7f, 0.9f), invert = true)
        val brush = Mask(
            MaskKind.BRUSH, feather = 0.2f,
            strokes = listOf(Stroke(listOf(Point(0.1f, 0.5f), Point(0.9f, 0.5f)), 0.05f), Stroke(listOf(Point(0.5f, 0.5f)), 0.06f, erase = true)),
        )
        val p = MaskPainter.paint(listOf(gradient, circle, brush), w, h)
        fun at(x: Int, y: Int, c: Int) = p[(y * w + x) * 4 + c].toInt() and 0xFF
        assertEquals(255, at(5, 25, 0))
        assertEquals(0, at(95, 25, 0))
        assertEquals(125, at(50, 10, 0))
        assertTrue(at(50, 25, 1) < 5 && at(2, 2, 1) == 255)
        assertTrue(at(20, 25, 2) > 250 && at(20, 5, 2) == 0 && at(50, 25, 2) < 10)
        assertEquals("an unused channel is empty", 0, at(50, 25, 3))
    }

    private fun assertEquals(expected: Int, actual: Int) = assertTrue("expected about $expected, was $actual", kotlin.math.abs(expected - actual) <= 3)

    // Geometry

    private fun near(x: Float, y: Float, p: Point, e: Float = 1e-3f) = assertTrue("expected $x,$y but was $p", kotlin.math.abs(p.x - x) < e && kotlin.math.abs(p.y - y) < e)

    @Test
    fun `an untouched picture maps onto itself`() {
        val g = EditGeometry(4000, 3000, Recipe())
        near(0f, 0f, g.toPicture(0f, 0f))
        near(0.3f, 0.9f, g.toPicture(0.3f, 0.9f))
        assertEquals(4000 to 3000, g.outWidth to g.outHeight)
    }

    @Test
    fun `a quarter turn goes clockwise and four of them go nowhere`() {
        val once = EditGeometry.turned(Recipe())
        val g = EditGeometry(4000, 3000, once)
        assertEquals(3000 to 4000, g.outWidth to g.outHeight)
        // Clockwise, the old bottom left corner becomes the new top left.
        near(0f, 1f, g.toPicture(0f, 0f))
        near(0f, 0f, g.toPicture(1f, 0f))
        val cropped = Recipe(crop = Crop(0.1f, 0.2f, 0.3f, 0.4f))
        val middle = EditGeometry(4000, 3000, cropped).toPicture(0.5f, 0.5f)
        var r = cropped
        repeat(4) {
            r = EditGeometry.turned(r)
            EditGeometry(4000, 3000, r).toPicture(0.5f, 0.5f).let { near(middle.x, middle.y, it) }
        }
        assertEquals(0, r.crop.turns)
    }

    @Test
    fun `mirroring swaps left and right`() = near(0.8f, 0.3f, EditGeometry(400, 300, Recipe(crop = Crop(flip = true))).toPicture(0.2f, 0.3f))

    @Test
    fun `straightening leaves no empty corner and keeps the shape`() {
        for (angle in listOf(-45f, -7f, 3f, 30f)) for (lean in listOf(0f, 60f, -100f)) {
            val r = EditGeometry.fit(4000, 3000, Recipe().with(Dials.ANGLE, angle).with(Dials.VERTICAL, lean))
            val g = EditGeometry(4000, 3000, r)
            for (i in 0..20) for ((x, y) in listOf(i / 20f to 0f, i / 20f to 1f, 0f to i / 20f, 1f to i / 20f)) {
                val p = g.toPicture(x, y)
                assertTrue("$angle $lean $p", p.x in -0.001f..1.001f && p.y in -0.001f..1.001f)
            }
            assertEquals(4f / 3, g.outWidth.toFloat() / g.outHeight, 0.01f)
        }
    }

    @Test
    fun `a dragged crop stops at the edge of the picture`() {
        val tilted = EditGeometry.fit(4000, 3000, Recipe().with(Dials.ANGLE, 10f))
        val c = tilted.crop
        val r = EditGeometry.drag(4000, 3000, tilted, c.copy(left = 0f, top = 0f, width = c.left + c.width, height = c.top + c.height))
        assertTrue(EditGeometry(4000, 3000, r).covers())
        assertTrue("it moved: ${r.crop}", r.crop.width >= c.width)
        val corner = EditGeometry.fit(4000, 3000, Recipe(crop = Crop(0f, 0f, 0.1f, 0.1f)).with(Dials.ANGLE, 40f))
        assertTrue("an empty corner moves inward: ${corner.crop}", EditGeometry(4000, 3000, corner).covers())
        assertEquals(0.5f, EditGeometry.drag(4000, 3000, Recipe(), Crop(0.1f, 0.1f, 0.5f, 0.5f)).crop.width, 1e-6f)
    }

    @Test
    fun `a chosen shape is exact on a turned picture too`() {
        for (r in listOf(Recipe(), EditGeometry.turned(Recipe()))) for (aspect in listOf(1f, 16f / 9, 4f / 5)) {
            val g = EditGeometry(4000, 3000, EditGeometry.shaped(4000, 3000, r, aspect))
            assertEquals(aspect, g.outWidth.toFloat() / g.outHeight, 0.005f)
        }
    }

    @Test
    fun `a place on the picture can be found again after every change`() {
        val r = Recipe(crop = Crop(0.1f, 0.2f, 0.7f, 0.6f, 1, true)).with(Dials.ANGLE, 8f).with(Dials.VERTICAL, 40f).with(Dials.HORIZONTAL, -30f).with(Dials.DISTORTION, 60f)
        val g = EditGeometry(4000, 3000, r)
        for (x in listOf(0f, 0.25f, 0.9f)) for (y in listOf(0.1f, 0.5f, 1f)) g.fromPicture(g.toPicture(x, y)).let { near(x, y, it, 2e-3f) }
    }

    @Test
    fun `stored pixels are found for every way of holding the phone`() {
        for (exif in 1..8) {
            val u = Upright(exif)
            val m = u.toStored
            // Whatever the turn, the four corners stay corners.
            val corners = listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f).map { (x, y) -> m[0] * x + m[1] * y + m[2] to m[3] * x + m[4] * y + m[5] }.toSet()
            assertEquals(setOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f), corners.map { (x, y) -> x + 0f to y + 0f }.toSet())
        }
        // EXIF 6: the stored picture lies on its left side, so its bottom left corner is the upright top left.
        val g = EditGeometry(3000, 4000, Recipe())
        val part = g.source(0f, 0f, 1f / 3, 0.5f, Upright(6), 0)
        assertTrue("$part", part.left == 0 && part.top in 1999..2000 && part.right in 2000..2001 && part.bottom == 3000)
        val far = g.source(0f, 0f, 0.1f, 0.1f, Upright(1), 0, listOf(Point(0.9f, 0.9f) to 0.01f))
        assertTrue(far.right > 2700 && far.bottom > 3600)
    }

    @Test
    fun `turned pixels lose their turn tag and nothing else`() {
        val before = JpegTags.orientation(6)
        assertArrayEquals(JpegTags.orientation(1), JpegTags.upright(before))
        assertArrayEquals(byteArrayOf(1, 2, 3), JpegTags.upright(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `a photo taken without a time zone gets one and keeps the rest`() {
        for (order in listOf(ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN)) {
            val b = ByteBuffer.allocate(76).order(order)
            b.put((if (order == ByteOrder.LITTLE_ENDIAN) "II" else "MM").toByteArray()).putShort(42).putInt(8)
            b.putShort(1).putShort(0x8769.toShort()).putShort(4).putInt(1).putInt(26).putInt(0)
            b.putShort(2).putShort(0x9003.toShort()).putShort(2).putInt(20).putInt(56)
            b.putShort(0xA001.toShort()).putShort(3).putInt(1).putShort(1).putShort(0).putInt(0)
            b.put("2026:07:01 12:00:00".toByteArray()).put(0)
            val before = byteArrayOf(-1, 0xE1.toByte(), 0, 84) + "Exif\u0000\u0000".toByteArray() + b.array()
            val after = JpegTags.zoned(before, java.time.ZoneId.of("Asia/Kathmandu"))
            assertEquals(after.size - 2, (after[2].toInt() and 255 shl 8) or (after[3].toInt() and 255))
            val t = ByteBuffer.wrap(after, 10, after.size - 10).slice().order(order)
            val at = t.getInt(18)
            assertEquals(3, t.getShort(at).toInt())
            assertEquals(listOf(0x9003, 0x9011, 0xA001), List(3) { t.getShort(at + 2 + 12 * it).toInt() and 0xFFFF })
            assertEquals("+05:45", String(ByteArray(6) { t[t.getInt(at + 2 + 12 + 8) + it] }))
            assertArrayEquals("a zone that is there stays", after, JpegTags.zoned(after, java.time.ZoneId.of("UTC")))
        }
        val none = JpegTags.orientation(1)
        assertArrayEquals(none, JpegTags.zoned(none))
        assertArrayEquals(byteArrayOf(1, 2, 3), JpegTags.zoned(byteArrayOf(1, 2, 3)))
    }

    // Video

    @Test
    fun `cuts and removals keep time straight`() {
        val e = VideoEdit.of(10_000_000).split(4_000_000).split(6_000_000)
        assertEquals(3, e.sections.size)
        val cut = e.toggle(1)
        assertEquals(8_000_000L, cut.outputDuration)
        assertEquals(3_000_000L, cut.outputTime(3_000_000))
        assertNull(cut.outputTime(5_000_000))
        assertEquals(5_000_000L, cut.outputTime(7_000_000))
        assertEquals(6_000_000L, cut.nextKept(4_500_000))
        assertNull(cut.toggle(2).nextKept(4_500_000))
        assertEquals("a removed part comes back", e, cut.toggle(1))
        assertEquals("the last part stays", 1, cut.toggle(0).toggle(2).kept.size)
        assertEquals("too close to a cut", e, e.split(4_050_000))
        assertEquals(2, e.join(0).sections.size)
        assertEquals(4_000_000 + VideoEdit.SHORTEST, e.moveCut(1, 0).sections[1].end)
    }

    @Test
    fun `each section keeps its own look and storage checks the video`() {
        val warm = Recipe().with(Dials.WARMTH, 50f)
        val e = VideoEdit.of(10_000_000).split(5_000_000).style(1, warm)
        assertTrue(e.sections[0].recipe.isNeutral)
        assertEquals(warm, e.split(7_000_000).sections[2].recipe)
        assertEquals(e, VideoEdit.fromJson(e.toJson(), 10_000_000))
        assertNull(VideoEdit.fromJson(e.toJson(), 9_000_000))
        assertNull(VideoEdit.fromJson("[]", 10_000_000))
    }

    // Raw

    /** A DNG laid out as DngCreator does it, with a flat or drawn scene in camera colours 0..1. */
    private fun dng(w: Int, h: Int, neutral: List<Int> = listOf(500, 1000, 800), gain: Float? = null, scene: (Int, Int, Int) -> Float): ByteBuffer {
        val b = ByteBuffer.allocate(4096 + w * h * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("II".toByteArray()).putShort(42).putInt(8)
        val entries = ArrayList<Pair<Int, () -> Unit>>()
        var extra = 1024
        fun store(count: Int, bytes: Int, write: () -> Unit): Int {
            val at = extra
            val back = b.position()
            b.position(at)
            write()
            b.position(back)
            extra += count * bytes
            return at
        }
        fun long(tag: Int, v: Int) = entries.add(tag to { b.putShort(tag.toShort()).putShort(4).putInt(1).putInt(v) })
        fun short(tag: Int, v: Int) = entries.add(tag to { b.putShort(tag.toShort()).putShort(3).putInt(1).putShort(v.toShort()).putShort(0) })
        long(256, w)
        long(257, h)
        short(258, 16)
        short(259, 1)
        short(262, 32803)
        long(273, 4096)
        short(274, 6)
        long(278, h)
        entries += 33422 to { b.putShort(33422.toShort()).putShort(1).putInt(4).put(byteArrayOf(0, 1, 1, 2)) }
        val black = store(4, 8) { repeat(4) { b.putInt(64).putInt(1) } }
        entries += 50714 to { b.putShort(50714.toShort()).putShort(5).putInt(4).putInt(black) }
        long(50717, 1023)
        val n = store(3, 8) { neutral.forEach { b.putInt(it).putInt(1000) } }
        entries += 50728 to { b.putShort(50728.toShort()).putShort(5).putInt(3).putInt(n) }
        if (gain != null) {
            val size = 4 + 16 + 76 + 4 * 4
            val at = store(size, 1) {
                b.order(ByteOrder.BIG_ENDIAN)
                b.putInt(1).putInt(9).putInt(0x01030000).putInt(1).putInt(76 + 16)
                b.putInt(0).putInt(0).putInt(h).putInt(w).putInt(0).putInt(1).putInt(1).putInt(1).putInt(2).putInt(2)
                b.putDouble(1.0).putDouble(1.0).putDouble(0.0).putDouble(0.0).putInt(1)
                b.putFloat(1f).putFloat(gain).putFloat(1f).putFloat(gain)
                b.order(ByteOrder.LITTLE_ENDIAN)
            }
            entries += 51009 to { b.putShort(51009.toShort()).putShort(7).putInt(size).putInt(at) }
        }
        b.position(8)
        b.putShort(entries.size.toShort())
        entries.sortedBy { it.first }.forEach { it.second() }
        b.putInt(0)
        b.position(4096)
        for (y in 0 until h) for (x in 0 until w) {
            val c = if (y % 2 == 0) x % 2 else 1 + x % 2
            b.putShort((64 + (scene(x, y, c) * 959).coerceIn(0f, 959f)).toInt().toShort())
        }
        b.flip()
        return b
    }

    @Test
    fun `a grey card comes out of a DNG grey, at any size`() {
        val p = RawPicture.open(dng(64, 48) { _, _, c -> 0.4f * floatArrayOf(0.5f, 1f, 0.8f)[c] })
        assertEquals(64 to 48, p.width to p.height)
        assertEquals(6, p.orientation)
        for (step in listOf(1, 2, 6)) {
            val out = p.read(PixelRect(0, 0, 64, 48), step)
            assertEquals(RawPicture.size(64, step) * RawPicture.size(48, step) * 4, out.size)
            for (i in out.indices) assertEquals("step $step at $i", if (i % 4 == 3) 1f else 0.4f, out[i], 0.004f)
        }
    }

    @Test
    fun `an edge in a DNG stays an edge`() {
        val p = RawPicture.open(dng(64, 48, listOf(1000, 1000, 1000)) { x, _, _ -> if (x < 32) 0.1f else 0.7f })
        val out = p.read(PixelRect(16, 8, 32, 16), 1)
        val row = 8 * 32 * 4
        assertEquals(0.1f, out[row + 12 * 4 + 1], 0.02f)
        assertEquals(0.7f, out[row + 19 * 4 + 1], 0.02f)
        assertTrue(out[row + 17 * 4 + 1] - out[row + 14 * 4 + 1] > 0.5f)
    }

    @Test
    fun `light beyond white is kept and stays neutral`() {
        val p = RawPicture.open(dng(32, 32) { _, _, _ -> 1f })
        val out = p.read(PixelRect(0, 0, 32, 32), 2)
        assertTrue("brighter than white: ${out[0]}", out[0] > 1.5f)
        assertEquals(out[0], out[1], 0.01f)
        assertEquals(out[2], out[1], 0.01f)
    }

    @Test
    fun `the lens shading map brightens the dark side`() {
        val p = RawPicture.open(dng(64, 32, listOf(1000, 1000, 1000), gain = 2f) { x, _, _ -> 0.4f / (1 + (x + 0.5f) / 64) })
        val out = p.read(PixelRect(0, 0, 64, 32), 2)
        for (x in 0 until 32) assertEquals("column $x", 0.4f, out[(8 * 32 + x) * 4 + 1], 0.01f)
    }

    @Test
    fun `files that cannot be read say why`() {
        assertThrows(RawException::class.java) { RawPicture.open(ByteBuffer.wrap(ByteArray(4))) }
        assertThrows(RawException::class.java) { RawPicture.open(ByteBuffer.wrap("Not a picture at all".toByteArray())) }
        val whole = dng(32, 32) { _, _, _ -> 0.5f }
        val cut = ByteBuffer.wrap(whole.array(), 0, 5000).slice()
        assertThrows(RawException::class.java) { RawPicture.open(cut) }
    }

    @Test
    fun aTypedNumberMeansWhatTheDialShows() {
        val shot = Shot(iso = 400, exposureSeconds = 1 / 60.0, kelvin = 5000.0)
        assertEquals(1f, Develop.read(Dials.ISO, "800", shot)!!, 1e-4f)
        assertEquals(-1f, Develop.read(Dials.SHUTTER, "1/120", shot)!!, 1e-4f)
        assertEquals(6500.0, Develop.kelvin(Develop.read(Dials.WARMTH, "6500 K", shot)!!, shot), 1.0)
        assertEquals(1.5f, Develop.read(Dials.EXPOSURE, "+1,5")!!, 0f)
        assertEquals("the end of the dial", 5f, Develop.read(Dials.EXPOSURE, "99")!!, 0f)
        for (bad in listOf("", "abc", "1/0", "-", "NaN")) assertNull(bad, Develop.read(Dials.SHUTTER, bad, shot))
        assertNull(Develop.read(Dials.ISO, "-100", shot))
        for (d in Dials.ALL) for (v in listOf(d.min, d.default, d.max)) {
            assertEquals("$d at $v", v, Develop.read(d, Develop.describe(d, v))!!, d.step)
        }
    }
}
