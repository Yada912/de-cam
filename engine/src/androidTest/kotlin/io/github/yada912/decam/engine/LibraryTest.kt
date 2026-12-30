package io.github.yada912.decam.engine

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.yada912.decam.core.image.JpegTags
import io.github.yada912.decam.core.library.DriveUpload
import io.github.yada912.decam.core.library.ExportFormat
import io.github.yada912.decam.core.library.ExportSpec
import io.github.yada912.decam.core.library.LibraryItem
import io.github.yada912.decam.core.library.Mark
import io.github.yada912.decam.core.library.MarkColor
import io.github.yada912.decam.core.pano.SphereCrop
import io.github.yada912.decam.engine.library.Copies
import io.github.yada912.decam.engine.library.Exporter
import io.github.yada912.decam.engine.library.LibraryStore
import io.github.yada912.decam.engine.library.MediaLibrary
import io.github.yada912.decam.engine.record.MediaStoreOutput
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class LibraryTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = MediaLibrary(context)
    private val exporter = Exporter(context)
    private val made = mutableListOf<Uri>()

    @After fun clean() {
        MediaStoreOutput.album = "de-cam"
        made.forEach { runCatching { context.contentResolver.delete(it, null, null) } }
    }

    /** Red on the left and blue on the right, as stored. */
    private fun jpeg(w: Int, h: Int, vararg tags: ByteArray): ByteArray {
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(Color.RED); drawRect(w / 2f, 0f, w.toFloat(), h.toFloat(), Paint().apply { color = Color.BLUE }) }
        val out = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, 95, out)
        return JpegTags.insert(out.toByteArray(), *tags)
    }

    private fun save(name: String, data: ByteArray, mime: String = "image/jpeg"): Uri = MediaStoreOutput(context).save(name, mime, data)!!.also(made::add)
    private fun read(uri: Uri) = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
    private fun find(uri: Uri): LibraryItem = runBlocking { library.items().first { it.uri == uri.toString() } }
    private fun near(expected: Int, seen: Int) = listOf(16, 8, 0).all { abs((expected shr it and 255) - (seen shr it and 255)) < 24 }

    @Test fun galleryListsOwnPhotosUnderTheAddressSavingGave() = runBlocking {
        MediaStoreOutput.album = "Liburan Bali"
        val stamp = System.currentTimeMillis()
        val photo = save("T$stamp.jpg", jpeg(400, 300, JpegTags.orientation(6)))
        val item = find(photo)
        assertEquals("Liburan Bali", item.folder)
        assertTrue(item.own)
        assertEquals("Upright size", 300 to 400, item.width to item.height)
        assertNotNull(library.thumbnail(item, 200))
        val shown = library.picture(item, 200)!!
        assertEquals(150 to 200, shown.width to shown.height)
        assertTrue("Turned upright, red is on top", near(Color.RED, shown.getPixel(75, 40)) && near(Color.BLUE, shown.getPixel(75, 160)))
    }

    @Test fun exportsAreSmallerUprightAndInTheChosenFormat() = runBlocking {
        val original = jpeg(1600, 1200, JpegTags.orientation(6))
        val item = find(save("E${System.currentTimeMillis()}.jpg", original))
        for ((format, magic) in listOf(ExportFormat.JPEG to "FFD8", ExportFormat.WEBP to "52494646", ExportFormat.PNG to "89504E47")) {
            val r = exporter.save(item, ExportSpec(format, 640, 80))
            made += r.uri
            val bytes = read(r.uri)
            assertEquals(r.bytes, bytes.size.toLong())
            assertTrue("$format", bytes.take(4).joinToString("") { "%02X".format(it) }.startsWith(magic))
            val b = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertEquals("$format", 480 to 640, b.width to b.height)
            assertTrue("$format", near(Color.RED, b.getPixel(240, 100)) && near(Color.BLUE, b.getPixel(240, 540)))
            assertEquals(format.mime, find(r.uri).mime)
        }
        assertArrayEquals("The photo itself stays as it was", original, read(Uri.parse(item.uri)))
    }

    @Test fun detailsAreKeptOnlyWhenWantedAndSpheresOnlyWhenWhole() {
        val sphere = JpegTags.sphere(SphereCrop(800, 0, 0, 800, 400))
        val item = find(save("S${System.currentTimeMillis()}.jpg", jpeg(800, 400, JpegTags.orientation(1), sphere)))
        fun out(spec: ExportSpec) = exporter.encode(item, spec)
        assertNotNull(JpegTags.exif(out(ExportSpec(longSide = null))))
        assertNull(JpegTags.exif(out(ExportSpec(longSide = null, keepDetails = false))))
        assertNotNull(JpegTags.xmp(out(ExportSpec(longSide = null))))
        assertNull(JpegTags.xmp(out(ExportSpec(longSide = 640))))
    }

    @Test fun copiesKeepTheHourThePhotoWasTaken() = runBlocking {
        // Taken five and a half hours ago, by a camera that wrote no time zone.
        val taken = System.currentTimeMillis() / 1000 * 1000 - 19_800_000
        val file = java.io.File(context.cacheDir, "taken.jpg").apply { writeBytes(jpeg(400, 300)) }
        android.media.ExifInterface(file).apply {
            setAttribute("DateTimeOriginal", java.text.SimpleDateFormat("yyyy:MM:dd HH:mm:ss", java.util.Locale.US).format(java.util.Date(taken)))
            setAttribute("Model", "Test")
            saveAttributes()
        }
        val item = find(save("DECAM_TEST_hour.jpg", file.readBytes()))
        val copy = exporter.save(item, ExportSpec(longSide = null)).uri.also(made::add)
        assertEquals(taken, find(copy).time)
        assertEquals("Test", android.media.ExifInterface(read(copy).inputStream()).getAttribute("Model"))
    }

    @Test fun seeThroughPartsBecomeWhiteInJpeg() {
        val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val out = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val item = find(save("A${System.currentTimeMillis()}.png", out.toByteArray(), "image/png"))
        val bytes = exporter.encode(item, ExportSpec(longSide = null))
        assertTrue(near(Color.WHITE, BitmapFactory.decodeByteArray(bytes, 0, bytes.size).getPixel(32, 32)))
    }

    @Test fun marksComeBackAndEmptyOnesGo() {
        val store = LibraryStore.temporary(context)
        val mark = Mark(MarkColor.GREEN, listOf("Food", "Bali 2026"), "Two lines\nand an emoji 🌴")
        store.write(mapOf("a" to mark, "b" to Mark(note = "x")))
        store.write(mapOf("b" to Mark()))
        assertEquals(mapOf("a" to mark), store.marks())
    }

    /** Takes what [DriveUpload] sends, and breaks the first connection in the middle when asked to. */
    private class FakeDrive(var breakAt: Int = -1, var signedOut: Boolean = false) {
        val socket = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val base = "http://127.0.0.1:${socket.localPort}"
        val got = ByteArrayOutputStream()
        var size = -1L
        var sessions = 0

        init {
            thread(isDaemon = true) { while (!socket.isClosed) runCatching { socket.accept().use(::serve) } }
        }

        private fun serve(s: java.net.Socket) {
            val input = BufferedInputStream(s.getInputStream())
            fun line() = buildString { while (true) { val c = input.read(); if (c < 0 || c == 10) break; if (c != 13) append(c.toChar()) } }
            val first = line()
            val headers = generateSequence { line().ifEmpty { null } }.associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
            val length = headers["content-length"]?.toInt() ?: 0
            val body = ByteArray(length)
            var n = 0
            while (n < length) {
                val r = input.read(body, n, length - n)
                if (r < 0) break
                n += r
                if (breakAt in 1..got.size() + n) { breakAt = -1; return } // Gone without an answer.
            }
            var extra = ""
            var text = "{}"
            val status = when {
                signedOut -> 401
                first.startsWith("GET /drive") -> { text = """{"files":[{"id":"dir"}]}"""; 200 }
                first.startsWith("POST /upload") -> { sessions++; size = headers.getValue("x-upload-content-length").toLong(); extra = "Location: $base/session\r\n"; 200 }
                else -> {
                    if (!headers.getValue("content-range").startsWith("bytes */")) got.write(body, 0, n)
                    if (got.size() > 0) extra = "Range: bytes=0-${got.size() - 1}\r\n"
                    if (got.size().toLong() == size) 200 else 308
                }
            }
            s.getOutputStream().apply { write("HTTP/1.1 $status X\r\n${extra}Content-Length: ${text.length}\r\nConnection: close\r\n\r\n$text".toByteArray()); flush() }
        }
    }

    @Test fun driveCopiesGoOnAfterABreakAndHappenOnce() {
        val data = jpeg(3000, 2000) + ByteArray(900_000) { it.toByte() }
        val photo = save("D${System.currentTimeMillis()}.jpg", data)
        val store = LibraryStore.temporary(context)
        val copies = Copies(context, store)
        val drive = FakeDrive(breakAt = 600_000)
        val connect = { DriveUpload("token", drive.base, 256 * 1024) }
        connect().folder("de-cam") // Shows a problem with the stand-in server by itself.
        assertTrue(store.add("$photo", "D.jpg", "image/jpeg", Copies.DRIVE, ""))
        assertFalse("Only once", store.add("$photo", "D.jpg", "image/jpeg", Copies.DRIVE, ""))
        assertTrue("A broken connection is tried again later", copies.run(Copies.DRIVE, { false }, connect))
        assertTrue(drive.got.size() in 1 until data.size)
        assertFalse(copies.run(Copies.DRIVE, { false }, connect))
        assertArrayEquals(data, drive.got.toByteArray())
        assertEquals("It went on and did not start again", 1, drive.sessions)
        assertEquals(listOf(Copies.DRIVE), store.places("$photo"))
        assertEquals(1, copies.state.value.inDrive)
        drive.socket.close()
    }

    @Test fun aLostSignInKeepsTheListAndARemovedPhotoLeavesIt() {
        val photo = save("L${System.currentTimeMillis()}.jpg", jpeg(64, 64))
        val store = LibraryStore.temporary(context)
        val copies = Copies(context, store)
        val drive = FakeDrive(signedOut = true)
        val connect = { DriveUpload("token", drive.base, 256 * 1024) }
        store.add("$photo", "L.jpg", "image/jpeg", Copies.DRIVE, "")
        assertFalse(copies.run(Copies.DRIVE, { false }, connect))
        assertTrue(copies.state.value.signIn)
        assertEquals(1, copies.state.value.waiting)
        context.contentResolver.delete(photo, null, null)
        drive.signedOut = false
        assertFalse(copies.run(Copies.DRIVE, { false }, connect))
        assertEquals(0, copies.state.value.waiting + copies.state.value.failed + copies.state.value.inDrive)
        drive.socket.close()
    }
}
