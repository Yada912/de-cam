package io.github.yada912.decam.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import io.github.yada912.decam.core.config.HudConfig
import io.github.yada912.decam.core.config.HudConfigCodec
import io.github.yada912.decam.core.config.StorageConfig
import io.github.yada912.decam.core.library.Album
import io.github.yada912.decam.core.library.DriveException
import io.github.yada912.decam.core.library.DriveUpload
import io.github.yada912.decam.core.library.ExportFormat
import io.github.yada912.decam.core.library.ExportSpec
import io.github.yada912.decam.core.library.Kind
import io.github.yada912.decam.core.library.Library
import io.github.yada912.decam.core.library.LibraryFilter
import io.github.yada912.decam.core.library.LibraryItem
import io.github.yada912.decam.core.library.Mark
import io.github.yada912.decam.core.library.MarkColor
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import kotlin.random.Random

class LibraryTest {
    private fun item(name: String, time: Long, mime: String = "image/jpeg", folder: String = "de-cam") = LibraryItem(if (folder == "de-cam") "content://$name" else "content://$folder/$name", name, mime, time, folder = folder)

    @Test fun rawGoesBehindItsPhoto() {
        val list = Library.arrange(listOf(
            item("A.jpg", 1), item("A.dng", 1, "image/x-adobe-dng"), item("B.dng", 3, "image/x-adobe-dng"), item("C.mp4", 2, "video/mp4"),
            item("A.dng", 5, "image/x-adobe-dng", "Other"),
        ))
        assertEquals(listOf("A.dng", "B.dng", "C.mp4", "A.jpg"), list.map { it.name })
        assertEquals("Other", list[0].folder)
        assertEquals("content://A.dng", list.last().raw)
    }

    @Test fun labelsAreCleanAndNotDoubled() {
        val m = Mark().with("  Bali   trip ").with("bali trip").with("   ")
        assertEquals(listOf("Bali trip"), m.labels)
        assertTrue(m.toggle("BALI TRIP").isEmpty)
        assertEquals(30, Mark.cleanLabel("x".repeat(99))!!.length)
        assertEquals(listOf("Work", "Home"), Library.labels(listOf(Mark(labels = listOf("Work", "Home")), Mark(labels = listOf("work")))))
    }

    @Test fun filtersCombine() {
        val mark = Mark(MarkColor.RED, listOf("Food"), "Lunch with the team")
        val photo = item("DECAM_1.jpg", 1)
        assertTrue(LibraryFilter(Kind.PHOTOS, MarkColor.RED, "food", "de-cam", "team lunch decam").accepts(photo, mark))
        assertFalse(LibraryFilter(Kind.VIDEOS).accepts(photo, mark))
        assertFalse(LibraryFilter(color = MarkColor.BLUE).accepts(photo, mark))
        assertFalse(LibraryFilter(label = "Food").accepts(photo, null))
        assertFalse(LibraryFilter(query = "lunch dinner").accepts(photo, mark))
        assertTrue(LibraryFilter().accepts(photo, null))
    }

    @Test fun exportKeepsShapeAndNeverEnlarges() {
        assertEquals(2048 to 1536, ExportSpec(longSide = 2048).size(4000, 3000))
        assertEquals(1536 to 2048, ExportSpec(longSide = 2048).size(3000, 4000))
        assertEquals(800 to 600, ExportSpec(longSide = 2048).size(800, 600))
        assertEquals(640 to 1, ExportSpec(longSide = 640).size(20_000, 3))
        assertEquals("P_2048.webp", ExportSpec(ExportFormat.WEBP).name("P.jpg"))
        assertEquals("P.jpg", ExportSpec(ExportFormat.ORIGINAL).name("P.jpg"))
    }

    @Test fun albumNames() {
        listOf("de-cam", "Liburan Bali", "2026.12").forEach { assertNull(it, Album.problem(it)) }
        listOf("", " a", "a/b", "..", ".x", "a\u0000", "x".repeat(41)).forEach { assertNotNull(it, Album.problem(it)) }
        assertFalse(HudConfigCodec.validate(HudConfig(storage = StorageConfig(album = "../x"))).isValid)
        assertFalse(HudConfigCodec.validate(HudConfig(storage = StorageConfig(copyFolder = "file:///x"))).isValid)
        assertTrue(HudConfigCodec.validate(HudConfig(storage = StorageConfig(copyFolder = "content://a/tree/b"))).isValid)
        assertFalse("Nothing leaves the phone from the start", HudConfig().storage.drive)
    }

    // Drive, against a small server that keeps Google's rules.

    private val got = ByteArrayOutputStream()
    private val seen = mutableListOf<String>()
    private var before: (HttpExchange) -> Boolean = { false }
    private var folders = """{"files":[]}"""
    private var size = 0L
    private var gone = false
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { x ->
            seen += "${x.requestMethod} ${x.requestURI.path}"
            val body = x.requestBody.readBytes()
            if (!before(x)) answer(x, body)
            x.close()
        }
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}"
    private val data = Random(1).nextBytes(700_000)
    private fun drive() = DriveUpload("secret", base, 256 * 1024)

    @After fun stop() = server.stop(0)

    private fun HttpExchange.say(status: Int, text: String = "") {
        sendResponseHeaders(status, if (text.isEmpty()) -1 else text.length.toLong())
        if (text.isNotEmpty()) responseBody.write(text.toByteArray())
    }

    private fun answer(x: HttpExchange, body: ByteArray) {
        if (x.requestURI.path == "/session") {
            assertNull("The session address is the key, so the token stays out", x.requestHeaders.getFirst("Authorization"))
            if (gone) return x.say(404)
            val range = x.requestHeaders.getFirst("Content-Range")
            if (!range.startsWith("bytes */")) {
                assertEquals(got.size().toLong(), range.removePrefix("bytes ").substringBefore('-').toLong())
                got.write(body)
            }
            if (got.size().toLong() == size) return x.say(200, """{"id":"f"}""")
            if (got.size() > 0) x.responseHeaders.add("Range", "bytes=0-${got.size() - 1}")
            return x.say(308)
        }
        assertEquals("Bearer secret", x.requestHeaders.getFirst("Authorization"))
        when {
            x.requestURI.path.startsWith("/upload") -> {
                size = x.requestHeaders.getFirst("X-Upload-Content-Length").toLong()
                assertTrue(String(body).contains("\"parents\":[\"dir\"]"))
                x.responseHeaders.add("Location", "$base/session")
                x.say(200)
            }
            x.requestMethod == "GET" -> x.say(200, folders)
            else -> x.say(200, """{"id":"dir"}""")
        }
    }

    @Test fun uploadArrivesWhole() {
        val d = drive()
        assertEquals("dir", d.folder("de-cam"))
        val session = d.begin("a.jpg", "image/jpeg", data.size.toLong(), "dir")
        assertTrue(d.send(session, data.size.toLong(), { ByteArrayInputStream(data).apply { skip(it) } }))
        assertArrayEquals(data, got.toByteArray())
        // Asking again after a crash must not send it twice.
        assertTrue(d.send(session, data.size.toLong(), { error("Nothing left to read") }))
    }

    @Test fun uploadGoesOnAfterABreak() {
        val d = drive()
        val session = d.begin("a.jpg", "image/jpeg", data.size.toLong(), "dir")
        var calls = 0
        before = { x -> (++calls == 3).also { if (it) x.say(503) } }
        val e = runCatching { d.send(session, data.size.toLong(), { ByteArrayInputStream(data).apply { skip(it) } }) }.exceptionOrNull() as DriveException
        assertTrue(e.again)
        assertEquals(256 * 1024, got.size())
        assertTrue(d.send(session, data.size.toLong(), { ByteArrayInputStream(data).apply { skip(it) } }))
        assertArrayEquals(data, got.toByteArray())
    }

    @Test fun existingFolderIsUsedAndLostSessionIsReported() {
        folders = """{"files":[{"id":"old"}]}"""
        assertEquals("old", drive().folder("de-cam"))
        assertEquals(listOf("GET /drive/v3/files"), seen)
        gone = true
        assertFalse(drive().send("$base/session", 10, { ByteArrayInputStream(data) }))
    }

    @Test fun filesNeverGoToAnotherServer() {
        before = { x -> x.responseHeaders.add("Location", "http://evil.example/session"); x.say(200); true }
        assertTrue(runCatching { drive().begin("a", "image/jpeg", 1, "dir") }.exceptionOrNull() is DriveException)
        assertFalse(DriveUpload("t").send("https://googleapis.com.evil.example/x", 1, { error("read") }))
    }

    @Test fun problemsAreExplained() {
        assertTrue(DriveUpload.problem(401, "").signIn)
        assertFalse(DriveUpload.problem(403, "storageQuotaExceeded").again)
        assertTrue(DriveUpload.problem(403, "rateLimitExceeded").again)
        assertTrue(DriveUpload.problem(503, "").again)
        assertFalse(DriveUpload.problem(400, "").again)
    }
}
