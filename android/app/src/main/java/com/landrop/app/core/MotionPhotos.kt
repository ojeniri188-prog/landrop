package com.landrop.app.core

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.Locale

/**
 * Motion ("live") photos are a still image with a short video appended. They are
 * stored as one file (JPEG + MP4, or an ISO-BMFF/HEIF container with a video
 * track), but some gallery/file providers report a size that does not match what
 * a single stream read delivers. Those files are therefore always staged as one
 * verified local copy before sending.
 *
 * Detection cannot rely on the name or MIME type: OEMs use different extensions
 * and sometimes a generic "image/jpeg". The XMP markers below are written by
 * Google, Samsung, Huawei and vivo; the structural checks work on the cached
 * copy so a provider that only serves the still frame is not mistaken for a
 * complete motion photo.
 */
object MotionPhotos {

    /** XMP sits in the first APP1 segment, well within this window. */
    private const val SNIFF_BYTES = 512 * 1024
    private const val SCAN_CHUNK = 1024 * 1024
    private const val MAX_FTYP_HITS = 32
    private const val MAX_BOXES = 10_000
    private const val MAX_META_BYTES = 8L * 1024 * 1024
    private const val MAX_TRAILING_BYTES = 1024L * 1024

    private val MARKERS = listOf(
        "microvideo",     // Google Motion Photo v1
        "motionphoto",    // Google v2, Samsung, Huawei, vivo
        "motion_photo",
        "livephoto",
        "live_photo",
        "dynamicphoto",
        "dynamic_photo"
    )

    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "heic", "heif", "webp")

    /**
     * Cheap pre-send check: true when the picked image advertises itself as a
     * motion photo. A provider that truncates right after the still frame is
     * still detected because the XMP header comes before the image data.
     */
    fun isMotionPhoto(context: Context, uri: Uri, name: String, mime: String?): Boolean {
        if (!looksLikeImage(name, mime)) return false
        val head = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readAtMost(SNIFF_BYTES) }
        }.getOrNull() ?: return false
        return containsMarker(head)
    }

    /**
     * True when [file] holds both the still and its appended video and the video
     * container ends at EOF. A copy that stops at the JPEG EOI (some gallery
     * providers do this) returns false.
     */
    fun isComplete(file: File): Boolean {
        if (file.length() < 32L) return false
        return runCatching {
            val head = file.inputStream().use { it.readAtMost(SNIFF_BYTES) }
            when {
                isJpeg(head) -> hasCompleteVideoTrailer(file)
                isIsoBmff(head) -> hasCompleteVideoTrack(file)
                else -> false
            }
        }.getOrDefault(false)
    }

    fun looksLikeImage(name: String, mime: String?): Boolean {
        if (mime?.startsWith("image/") == true) return true
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in IMAGE_EXTENSIONS
    }

    /**
     * True when [file] is a self-contained image, even if it is not a motion
     * photo. Providers sometimes declare a size that includes an embedded video
     * they never serve, and Huawei's gallery appends a short proprietary trailer
     * after the EOI marker, so trailing bytes are allowed as long as the picture
     * itself is complete. A stream cut inside the picture has no terminator.
     */
    fun isCompleteImage(file: File): Boolean {
        if (file.length() < 4L) return false
        return runCatching {
            val head = file.inputStream().use { it.readAtMost(32) }
            when {
                isJpeg(head) -> jpegHasEoi(file)
                isIsoBmff(head) -> bmffEndsAtEof(file)
                else -> false
            }
        }.getOrDefault(false)
    }

    /** True when the bytes start like a picture, whatever the file name says. */
    fun hasImageHeader(file: File): Boolean {
        if (file.length() < 4L) return false
        return runCatching {
            val head = file.inputStream().use { it.readAtMost(32) }
            isJpeg(head) || isIsoBmff(head) || isPng(head) || isGif(head)
        }.getOrDefault(false)
    }

    private fun isPng(head: ByteArray): Boolean =
        head.size >= 8 &&
            head[0] == 0x89.toByte() &&
            String(head, 1, 3, Charsets.US_ASCII) == "PNG"

    private fun isGif(head: ByteArray): Boolean =
        head.size >= 4 && String(head, 0, 3, Charsets.US_ASCII) == "GIF"

    private fun isJpeg(head: ByteArray): Boolean =
        head.size >= 3 &&
            head[0] == 0xFF.toByte() &&
            head[1] == 0xD8.toByte()

    private fun isIsoBmff(head: ByteArray): Boolean =
        head.size >= 12 && String(head, 4, 4, Charsets.US_ASCII) == "ftyp"

    private fun containsMarker(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val text = String(bytes, Charsets.ISO_8859_1).lowercase(Locale.ROOT)
        return MARKERS.any { text.contains(it) }
    }

    private fun containsAscii(bytes: ByteArray, token: String): Boolean {
        if (bytes.size < token.length) return false
        val text = String(bytes, Charsets.ISO_8859_1)
        return text.contains(token, ignoreCase = true)
    }

    /** JPEG end-of-image marker in the tail, i.e. the picture itself is intact. */
    private fun jpegHasEoi(file: File): Boolean {
        val length = file.length()
        if (length < 4L) return false
        RandomAccessFile(file, "r").use { raf ->
            val tailSize = minOf(length, MAX_TRAILING_BYTES).toInt()
            raf.seek(length - tailSize)
            val tail = ByteArray(tailSize)
            raf.readFully(tail)
            for (i in tail.size - 2 downTo 0) {
                if (tail[i] == 0xFF.toByte() && tail[i + 1] == 0xD9.toByte()) return true
            }
        }
        return false
    }

    /** ISO-BMFF/HEIF whose top-level box chain ends exactly at EOF. */
    private fun bmffEndsAtEof(file: File): Boolean {
        val end = file.length()
        RandomAccessFile(file, "r").use { raf ->
            var pos = 0L
            var boxes = 0
            var first = true
            while (pos + 8 <= end) {
                if (boxes > MAX_BOXES) return false
                raf.seek(pos)
                val size32 = raf.readInt().toLong() and 0xFFFFFFFFL
                val type = ByteArray(4)
                raf.readFully(type)
                if (first && String(type, Charsets.US_ASCII) != "ftyp") return false
                first = false
                if (!type.all { it in 0x20..0x7e }) return false

                var header = 8L
                val size = when {
                    size32 == 0L -> end - pos
                    size32 == 1L -> {
                        if (pos + 16 > end) return false
                        header = 16L
                        raf.readLong()
                    }
                    size32 >= 8L -> size32
                    else -> return false
                }
                if (size < header || size > end - pos) return false
                pos += size
                boxes++
            }
            return pos == end && boxes >= 2
        }
    }

    /** JPEG with an ISO-BMFF video appended after the still image. */
    private fun hasCompleteVideoTrailer(file: File): Boolean {
        val length = file.length()
        if (length < 32L) return false
        RandomAccessFile(file, "r").use { raf ->
            val buffer = ByteArray(SCAN_CHUNK)
            var readFrom = 0L
            var hits = 0
            while (readFrom + 8 <= length && hits < MAX_FTYP_HITS) {
                raf.seek(readFrom)
                val want = minOf(buffer.size.toLong(), length - readFrom).toInt()
                val n = raf.read(buffer, 0, want)
                if (n < 8) break

                // On the first chunk leave four bytes for the box size prefix; later
                // chunks re-read three bytes and can start at zero.
                var i = if (readFrom == 0L) 4 else 0
                while (i <= n - 4 && hits < MAX_FTYP_HITS) {
                    if (buffer[i] == 'f'.code.toByte() &&
                        buffer[i + 1] == 't'.code.toByte() &&
                        buffer[i + 2] == 'y'.code.toByte() &&
                        buffer[i + 3] == 'p'.code.toByte()
                    ) {
                        hits++
                        if (isMp4ToEof(raf, readFrom + i - 4, length)) return true
                    }
                    i++
                }

                if (want < buffer.size) break
                // Overlap three bytes so a marker spanning two chunks is seen.
                readFrom += (n - 3).toLong()
            }
        }
        return false
    }

    /** Walks top-level boxes from [start] and requires them to end at [end]. */
    private fun isMp4ToEof(raf: RandomAccessFile, start: Long, end: Long): Boolean {
        if (start < 0L || start + 8 > end) return false
        var pos = start
        var boxes = 0
        var first = true
        while (pos + 8 <= end) {
            if (boxes > MAX_BOXES) return false
            val remaining = end - pos
            raf.seek(pos)
            val size32 = raf.readInt().toLong() and 0xFFFFFFFFL
            val type = ByteArray(4)
            raf.readFully(type)
            if (first && String(type, Charsets.US_ASCII) != "ftyp") return false
            first = false

            // Non-box bytes at the end are a vendor trailer (Samsung appends
            // "MotionPhoto_Data"); checked after the loop.
            if (!type.all { it in 0x20..0x7e }) break

            var header = 8L
            val size = when {
                size32 == 0L -> remaining
                size32 == 1L -> {
                    if (pos + 16 > end) break
                    header = 16L
                    raf.readLong()
                }
                size32 >= 8L -> size32
                else -> break
            }
            if (size < header || size > remaining) break
            pos += size
            boxes++
        }
        if (boxes < 2) return false

        val remaining = end - pos
        if (remaining <= 0L) return true
        if (remaining > MAX_TRAILING_BYTES) return false
        raf.seek(pos)
        val tail = ByteArray(remaining.toInt())
        raf.readFully(tail)
        // Some OEMs pad the video or append a marker after it.
        return tail.all { it == 0.toByte() } || containsMarker(tail)
    }

    /** HEIF/ISO-BMFF container that carries a video track (e.g. Apple-style live photo). */
    private fun hasCompleteVideoTrack(file: File): Boolean {
        val end = file.length()
        RandomAccessFile(file, "r").use { raf ->
            var pos = 0L
            var metaStart = -1L
            var metaEnd = -1L
            var hasData = false
            var boxes = 0

            while (pos + 8 <= end) {
                if (boxes > MAX_BOXES) return false
                raf.seek(pos)
                val size32 = raf.readInt().toLong() and 0xFFFFFFFFL
                val type = ByteArray(4)
                raf.readFully(type)
                val name = String(type, Charsets.US_ASCII)
                if (name == "mdat") hasData = true

                var header = 8L
                val size = when {
                    size32 == 0L -> end - pos
                    size32 == 1L -> {
                        if (pos + 16 > end) return false
                        header = 16L
                        raf.readLong()
                    }
                    size32 >= 8L -> size32
                    else -> return false
                }
                if (size < header || size > end - pos) return false
                if (name == "meta") {
                    metaStart = pos + header
                    metaEnd = pos + size
                }
                pos += size
                boxes++
            }

            if (pos != end || metaStart < 0L || !hasData) return false
            val metaSize = metaEnd - metaStart
            if (metaSize <= 0L || metaSize > MAX_META_BYTES) return false

            raf.seek(metaStart)
            val meta = ByteArray(metaSize.toInt())
            raf.readFully(meta)
            // "vide" is the handler type of a real video track; still HEIF images
            // use "pict", so this separates the two.
            return containsAscii(meta, "vide")
        }
    }

    private fun InputStream.readAtMost(max: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(max, 64 * 1024))
        val buffer = ByteArray(64 * 1024)
        var total = 0
        while (total < max) {
            val read = read(buffer, 0, minOf(buffer.size, max - total))
            if (read < 0) break
            out.write(buffer, 0, read)
            total += read
        }
        return out.toByteArray()
    }
}