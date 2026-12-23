package com.landrop.app.core

import java.io.File

object Files {

    private val ILLEGAL = Regex("[\\u0000-\\u001f:*?\"<>|]")

    /**
     * Makes an untrusted incoming file name safe to write on disk:
     * strips path components, control characters and Windows-illegal characters,
     * then truncates on UTF-8 byte boundaries (the filesystem limit is 255 bytes).
     */
    fun safeFileName(raw: String, maxBytes: Int = 200): String {
        val base = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(ILLEGAL, "_")
            .trim()
            .ifBlank { "file_${System.currentTimeMillis()}" }

        if (base.toByteArray(Charsets.UTF_8).size <= maxBytes) return base

        val dot = base.lastIndexOf('.')
        val ext = if (dot > 0) base.substring(dot).take(16) else ""
        val stem = if (dot > 0) base.substring(0, dot) else base
        val extBytes = ext.toByteArray(Charsets.UTF_8).size
        val sb = StringBuilder()
        var used = 0
        for (ch in stem) {
            val size = ch.toString().toByteArray(Charsets.UTF_8).size
            if (used + size > maxBytes - extBytes) break
            sb.append(ch)
            used += size
        }
        return (sb.toString().ifBlank { "file" }) + ext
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
}