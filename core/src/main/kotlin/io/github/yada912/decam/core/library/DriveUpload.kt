package io.github.yada912.decam.core.library

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.net.URLEncoder

/** Why an upload ended. [again] means that waiting may help. */
class DriveException(message: String, val again: Boolean, val signIn: Boolean = false) : IOException(message)

/**
 * Google Drive's resumable upload over plain HTTP, so that no Drive library is needed. A long video goes on where
 * it stopped, also after the app was closed, because the address of the session is all that has to be remembered.
 * https://developers.google.com/workspace/drive/api/guides/manage-uploads
 */
class DriveUpload(private val token: String, private val base: String = "https://www.googleapis.com", private val chunk: Int = 8 * 1024 * 1024) {
    init {
        require(chunk % (256 * 1024) == 0) { "Drive takes parts in steps of 256 KB" }
    }

    /** The folder [name] that this app made. The permission it asks for shows it no other files. */
    fun folder(name: String): String {
        val quoted = name.replace("\\", "\\\\").replace("'", "\\'")
        val q = URLEncoder.encode("name = '$quoted' and mimeType = '$FOLDER' and trashed = false", "UTF-8")
        val found = call("GET", "$base/drive/v3/files?q=$q&fields=files(id)&pageSize=1").let { it.json()["files"] as? JsonArray }
        found?.firstOrNull()?.let { return it.jsonObject.text("id")!! }
        val body = buildJsonObject {
            put("name", JsonPrimitive(name))
            put("mimeType", JsonPrimitive(FOLDER))
        }
        return call("POST", "$base/drive/v3/files?fields=id", body.toString()).json().text("id") ?: throw DriveException("Drive gave no folder", again = true)
    }

    /** Opens a session and returns its address. */
    fun begin(name: String, mime: String, size: Long, folder: String): String {
        val body = buildJsonObject {
            put("name", JsonPrimitive(name))
            put("parents", JsonArray(listOf(JsonPrimitive(folder))))
        }
        val answer = call("POST", "$base/upload/drive/v3/files?uploadType=resumable&fields=id", body.toString(), mapOf("X-Upload-Content-Type" to mime, "X-Upload-Content-Length" to "$size"))
        return answer.location?.takeIf(::trusted) ?: throw DriveException("Drive gave no address for the upload", again = true)
    }

    /**
     * Sends what is still missing. [open] starts reading at a position. False means that the session is gone and a
     * new one is needed.
     */
    fun send(session: String, size: Long, open: (Long) -> InputStream, stopped: () -> Boolean = { false }, progress: (Long) -> Unit = {}): Boolean {
        if (!trusted(session)) return false
        var at = when (val state = put(session, 0, 0, size, null)) {
            is Part.Next -> state.at
            Part.Done -> return true
            Part.Gone -> return false
        }
        var stuck = 0
        while (true) {
            if (stopped()) throw DriveException("Stopped", again = true)
            val length = minOf(chunk.toLong(), size - at).toInt()
            val state = open(at).use { put(session, at, length, size, it) }
            when (state) {
                is Part.Next -> {
                    if (state.at <= at) { if (++stuck >= 3) throw DriveException("Drive takes no more data", again = true) } else stuck = 0
                    at = state.at
                    progress(at)
                }
                Part.Done -> return true
                Part.Gone -> return false
            }
        }
    }

    private sealed interface Part {
        class Next(val at: Long) : Part
        data object Done : Part
        data object Gone : Part
    }

    /** Without [data] this only asks how much has arrived. */
    private fun put(session: String, at: Long, length: Int, size: Long, data: InputStream?): Part {
        val c = URL(session).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "PUT"
            c.instanceFollowRedirects = false // 308 means "go on" here.
            c.connectTimeout = TIMEOUT
            c.readTimeout = TIMEOUT * 2
            c.doOutput = true
            c.setFixedLengthStreamingMode(if (data == null) 0 else length)
            c.setRequestProperty("Content-Range", if (data == null || length == 0) "bytes */$size" else "bytes $at-${at + length - 1}/$size")
            c.outputStream.use { out ->
                val buffer = ByteArray(64 * 1024)
                var left = if (data == null) 0 else length
                while (left > 0) {
                    val n = data!!.read(buffer, 0, minOf(buffer.size, left))
                    if (n < 0) throw EOFException("The file became shorter")
                    out.write(buffer, 0, n)
                    left -= n
                }
            }
            return when (val status = c.responseCode) {
                200, 201 -> Part.Done
                308 -> Part.Next(c.getHeaderField("Range")?.substringAfterLast('-')?.trim()?.toLongOrNull()?.plus(1) ?: 0)
                404, 410 -> Part.Gone
                else -> throw problem(status, c.errorStream.short())
            }
        } finally {
            c.disconnect()
        }
    }

    private class Answer(val body: String, val location: String?) {
        fun json(): JsonObject = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrElse { throw DriveException("Drive gave an unreadable answer", again = true) }
    }

    private fun call(method: String, url: String, body: String? = null, headers: Map<String, String> = emptyMap()): Answer {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.instanceFollowRedirects = false
            c.connectTimeout = TIMEOUT
            c.readTimeout = TIMEOUT
            c.setRequestProperty("Authorization", "Bearer $token")
            headers.forEach(c::setRequestProperty)
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = c.responseCode
            if (status !in 200..299) throw problem(status, c.errorStream.short())
            return Answer(c.inputStream.short(), c.getHeaderField("Location"))
        } finally {
            c.disconnect()
        }
    }

    /** The file goes to this address, so it has to be Google's, or the test's own. */
    private fun trusted(url: String) = runCatching {
        val u = URI(url)
        val b = URI(base)
        u.scheme == b.scheme && (u.host == b.host && u.port == b.port || b.host.endsWith("googleapis.com") && u.host.endsWith(".googleapis.com"))
    }.getOrDefault(false)

    companion object {
        private const val FOLDER = "application/vnd.google-apps.folder"
        private const val TIMEOUT = 30_000

        fun problem(status: Int, body: String): DriveException = when {
            status == 401 -> DriveException("Sign in to Google Drive again", again = false, signIn = true)
            "storageQuotaExceeded" in body -> DriveException("Your Google Drive is full", again = false)
            "accessNotConfigured" in body || "SERVICE_DISABLED" in body -> DriveException("The Drive API is not switched on for de-cam's Google project", again = false)
            status == 403 && ("insufficient" in body || "ACCESS_TOKEN_SCOPE" in body) -> DriveException("de-cam has no permission for Drive. Connect it again", again = false, signIn = true)
            status == 403 || status == 429 || status >= 500 -> DriveException("Google Drive is busy ($status)", again = true)
            else -> DriveException("Google Drive refused the file ($status)", again = false)
        }

        private fun InputStream?.short(): String = this?.use { s ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (out.size() < 256 * 1024) {
                val n = s.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            out.toString("UTF-8")
        }.orEmpty()

        private fun JsonObject.text(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull
    }
}
