package io.github.yada912.decam.core.image

import io.github.yada912.decam.core.pano.SphereCrop
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Reads and writes the metadata blocks at the front of a JPEG without touching the picture. */
object JpegTags {
    private val EXIF = "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1)
    private val XMP = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1)

    /** The Exif block of [jpeg] including its marker, or null. */
    fun exif(jpeg: ByteArray) = block(jpeg, EXIF)

    /** The XMP block of [jpeg] including its marker, or null. Photo spheres keep their shape there. */
    fun xmp(jpeg: ByteArray) = block(jpeg, XMP)

    private fun block(jpeg: ByteArray, name: ByteArray): ByteArray? {
        var i = 2
        while (i + 4 <= jpeg.size && jpeg[i] == 0xFF.toByte()) {
            val marker = jpeg[i + 1].toInt() and 0xFF
            if (marker == 0xDA) return null
            val length = u16(jpeg, i + 2)
            if (length < 2 || i + 2 + length > jpeg.size) return null
            if (marker == 0xE1 && length >= name.size + 2 && name.indices.all { jpeg[i + 4 + it] == name[it] }) return jpeg.copyOfRange(i, i + 2 + length)
            i += 2 + length
        }
        return null
    }

    /** Cuts the link to the small preview inside an Exif block. After an edit it would show the old picture. */
    fun withoutThumbnail(exif: ByteArray): ByteArray {
        val out = exif.copyOf()
        val tiff = 4 + EXIF.size
        if (out.size < tiff + 8) return out
        val little = out[tiff] == 'I'.code.toByte()
        fun byte(at: Int) = out[at].toInt() and 0xFF
        fun short(at: Int) = if (little) byte(at) or (byte(at + 1) shl 8) else (byte(at) shl 8) or byte(at + 1)
        val first = tiff + if (little) short(tiff + 4) or (short(tiff + 6) shl 16) else (short(tiff + 4) shl 16) or short(tiff + 6)
        if (first < tiff || first + 2 > out.size) return out
        val next = first + 2 + 12 * short(first)
        if (next + 4 <= out.size) out.fill(0, next, next + 4)
        return out
    }

    /** Marks an Exif block as upright, for pixels that were turned already. A block without the tag needs no change. */
    fun upright(exif: ByteArray): ByteArray {
        val out = exif.copyOf()
        val tiff = 4 + EXIF.size
        if (out.size < tiff + 8) return out
        val little = out[tiff] == 'I'.code.toByte()
        fun byte(at: Int) = out[at].toInt() and 0xFF
        fun short(at: Int) = if (little) byte(at) or (byte(at + 1) shl 8) else (byte(at) shl 8) or byte(at + 1)
        val first = tiff + if (little) short(tiff + 4) or (short(tiff + 6) shl 16) else (short(tiff + 4) shl 16) or short(tiff + 6)
        if (first < tiff || first + 2 > out.size) return out
        for (i in 0 until short(first)) {
            val entry = first + 2 + i * 12
            if (entry + 12 > out.size) break
            if (short(entry) != 0x0112) continue
            out[entry + 8] = if (little) 1 else 0
            out[entry + 9] = if (little) 0 else 1
        }
        return out
    }

    /**
     * Adds the time zone to the time a photo was taken, unless it is there. Without it Android works the zone out
     * from the age of the file, so a copy made an hour later would be listed an hour late.
     */
    fun zoned(exif: ByteArray, zone: ZoneId = ZoneId.systemDefault()): ByteArray = runCatching { withZone(exif, zone) }.getOrNull() ?: exif

    private fun withZone(exif: ByteArray, zone: ZoneId): ByteArray? {
        val start = 4 + EXIF.size
        val tiff = ByteBuffer.wrap(exif, start, exif.size - start).slice()
        tiff.order(if (tiff[0] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        fun entries(at: Int) = List(tiff.getShort(at).toInt() and 0xFFFF) { at + 2 + 12 * it }
        fun tag(entry: Int) = tiff.getShort(entry).toInt() and 0xFFFF
        val link = entries(tiff.getInt(4)).firstOrNull { tag(it) == 0x8769 } ?: return null
        val directory = tiff.getInt(link + 8)
        val old = entries(directory)
        if (old.any { tag(it) == OFFSET_ORIGINAL }) return null
        val taken = old.firstOrNull { tag(it) == 0x9003 } ?: return null
        val text = String(ByteArray(19) { tiff[tiff.getInt(taken + 8) + it] }, Charsets.US_ASCII)
        val offset = zone.rules.getOffset(LocalDateTime.parse(text, DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss")))

        // A directory cannot grow where it is, so a longer copy goes to the end. Everything it points at stays put.
        val at = (tiff.capacity() + 1) / 2 * 2
        val grown = ByteBuffer.allocate(at + 8 + 2 + 12 * (old.size + 1) + 4).order(tiff.order())
        if (start + grown.capacity() - 2 > 0xFFFF) return null
        grown.put(ByteArray(tiff.capacity()) { tiff[it] })
        grown.position(at)
        grown.put(DateTimeFormatter.ofPattern("xxx").format(offset).toByteArray(Charsets.US_ASCII)).put(0).put(0)
        grown.putShort((old.size + 1).toShort())
        val (before, after) = old.partition { tag(it) < OFFSET_ORIGINAL }
        fun copy(entry: Int) = grown.put(ByteArray(12) { tiff[entry + it] })
        before.forEach(::copy)
        grown.putShort(OFFSET_ORIGINAL.toShort()).putShort(2).putInt(7).putInt(at)
        after.forEach(::copy)
        grown.putInt(tiff.getInt(directory + 2 + 12 * old.size))
        grown.putInt(link + 8, at + 8)
        val out = exif.copyOf(start) + grown.array()
        out[2] = ((out.size - 2) shr 8).toByte()
        out[3] = (out.size - 2).toByte()
        return out
    }

    private const val OFFSET_ORIGINAL = 0x9011

    /** Puts whole metadata blocks right after the start marker, where readers look first. */
    fun insert(jpeg: ByteArray, vararg blocks: ByteArray?): ByteArray {
        require(jpeg.size > 2 && jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte()) { "Not a JPEG" }
        return blocks.filterNotNull().fold(jpeg.copyOfRange(0, 2)) { a, b -> a + b } + jpeg.copyOfRange(2, jpeg.size)
    }

    /** A minimal Exif block with only an orientation, 1 to 8. */
    fun orientation(tag: Int): ByteArray = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), 0, 34) + EXIF + byteArrayOf(
        'M'.code.toByte(), 'M'.code.toByte(), 0, 42, 0, 0, 0, 8, // TIFF header, first directory at 8
        0, 1, // one entry
        0x01, 0x12, 0, 3, 0, 0, 0, 1, 0, tag.toByte(), 0, 0, // Orientation, SHORT, count 1
        0, 0, 0, 0, // no next directory
    )

    /**
     * Photo Sphere metadata, which makes galleries and maps open the picture as a panorama to look around in.
     * https://developers.google.com/streetview/spherical-metadata
     */
    fun sphere(crop: SphereCrop): ByteArray {
        val tags = listOf(
            "ProjectionType" to "equirectangular", "UsePanoramaViewer" to "True",
            "FullPanoWidthPixels" to crop.fullWidth, "FullPanoHeightPixels" to crop.fullHeight,
            "CroppedAreaLeftPixels" to crop.left, "CroppedAreaTopPixels" to crop.top,
            "CroppedAreaImageWidthPixels" to crop.width, "CroppedAreaImageHeightPixels" to crop.height,
        ).joinToString(" ") { (k, v) -> "GPano:$k=\"$v\"" }
        val packet = "<?xpacket begin=\"\uFEFF\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?><x:xmpmeta xmlns:x=\"adobe:ns:meta/\">" +
            "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"><rdf:Description rdf:about=\"\" " +
            "xmlns:GPano=\"http://ns.google.com/photos/1.0/panorama/\" $tags/></rdf:RDF></x:xmpmeta><?xpacket end=\"r\"?>"
        val body = XMP + packet.toByteArray(Charsets.UTF_8)
        val length = body.size + 2
        return byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) + body
    }

    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF)
}
