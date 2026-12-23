package com.landrop.app.util

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import java.io.File
import java.util.Locale

sealed interface SaveResult {
    data class Success(val message: String) : SaveResult
    data class Failure(val message: String) : SaveResult
}

/** Copies a received file into the selected preset save location, without a dialog. */
object ReceivedFileSaver {

    fun save(context: Context, source: File): SaveResult {
        if (!source.isFile) return SaveResult.Failure("文件已被删除")
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveViaMediaStore(context, source)
        } else {
            // Public Downloads needs storage permission on API < 29.
            saveToAppDownloads(context, source)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveViaMediaStore(context: Context, source: File): SaveResult {
        val resolver = context.contentResolver
        val mime = mimeOf(source)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, source.name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(
                MediaStore.Downloads.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/LanDrop"
            )
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = runCatching {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return SaveResult.Failure("无法在系统下载目录创建文件")

        return try {
            resolver.openOutputStream(uri)?.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("无法写入系统下载目录")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            SaveResult.Success("已保存到 下载/LanDrop/${source.name}")
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            SaveResult.Failure("保存失败：${e.message ?: "未知错误"}")
        }
    }

    private fun saveToAppDownloads(context: Context, source: File): SaveResult = try {
        val root = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: context.filesDir
        val dir = File(root, "LanDrop")
        if (!dir.exists() && !dir.mkdirs()) {
            SaveResult.Failure("无法创建保存目录")
        } else {
            val target = uniqueFile(dir, source.name)
            source.copyTo(target, overwrite = false)
            SaveResult.Success("已保存到 ${target.absolutePath}")
        }
    } catch (e: Exception) {
        SaveResult.Failure("保存失败：${e.message ?: "未知错误"}")
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        var index = 1
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        while (candidate.exists()) {
            candidate = File(dir, "$stem ($index)$ext")
            index++
        }
        return candidate
    }

    private fun mimeOf(file: File): String =
        MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(file.extension.lowercase(Locale.ROOT))
            ?: "application/octet-stream"
}