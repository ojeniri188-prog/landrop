package com.landrop.desktop.core

import java.io.File
import java.util.Locale

object Files {

    private val ILLEGAL = Regex("[\\u0000-\\u001f:*?\"<>|]")

    /** Windows refuses these as file names, with or without an extension. */
    private val RESERVED = setOf(
        "con", "prn", "aux", "nul",
        "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
        "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9"
    )

    /**
     * Makes an untrusted incoming file name safe to write on disk:
     * strips path components, control characters and Windows-illegal characters,
     * avoids reserved device names, and truncates on UTF-8 byte boundaries.
     */
    fun safeFileName(raw: String, maxBytes: Int = 200): String {
        var base = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(ILLEGAL, "_")
            .trim()
            .trimEnd('.', ' ')
            .ifBlank { "file_${System.currentTimeMillis()}" }

        val stem = base.substringBeforeLast('.', base)
        if (stem.lowercase(Locale.ROOT) in RESERVED) {
            base = "_$base"
        }

        if (base.toByteArray(Charsets.UTF_8).size <= maxBytes) return base

        val dot = base.lastIndexOf('.')
        val ext = if (dot > 0) base.substring(dot).take(16) else ""
        val name = if (dot > 0) base.substring(0, dot) else base
        val extBytes = ext.toByteArray(Charsets.UTF_8).size
        val builder = StringBuilder()
        var used = 0
        for (ch in name) {
            val size = ch.toString().toByteArray(Charsets.UTF_8).size
            if (used + size > maxBytes - extBytes) break
            builder.append(ch)
            used += size
        }
        return (builder.toString().ifBlank { "file" }) + ext
    }

    /** Returns a non-existing file in [dir] derived from [name], e.g. "a (1).txt". */
    @Synchronized
    fun uniqueFile(dir: File, name: String): File {
        val first = File(dir, name)
        if (!first.exists()) return first

        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (true) {
            val candidate = File(dir, "$stem ($index)$ext")
            if (!candidate.exists()) return candidate
            index++
        }
    }

    /** Best-effort MIME lookup for outgoing offers (extension only, fast for bulk adds). */
    fun mimeType(file: File): String {
        return when (file.extension.lowercase(Locale.ROOT)) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "heic" -> "image/heic"
            "mp4" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "mov" -> "video/quicktime"
            "mp3" -> "audio/mpeg"
            "flac" -> "audio/flac"
            "wav" -> "audio/wav"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "rar" -> "application/vnd.rar"
            "7z" -> "application/x-7z-compressed"
            "apk" -> "application/vnd.android.package-archive"
            "txt" -> "text/plain"
            "md" -> "text/markdown"
            "json" -> "application/json"
            "xml" -> "application/xml"
            "csv" -> "text/csv"
            "doc" -> "application/msword"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "xls" -> "application/vnd.ms-excel"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "ppt" -> "application/vnd.ms-powerpoint"
            "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
            else -> "application/octet-stream"
        }
    }
}