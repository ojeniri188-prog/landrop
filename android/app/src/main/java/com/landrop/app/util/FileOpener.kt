package com.landrop.app.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

object FileOpener {

    /** Returns an error message for the UI, or null when an intent was launched. */
    fun open(context: Context, file: File): String? {
        if (!file.exists()) return "文件已被删除"
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val mime = MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(file.extension.lowercase(Locale.ROOT))
                ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(intent)
            null
        } catch (_: ActivityNotFoundException) {
            "没有可以打开 ${file.extension.uppercase(Locale.ROOT)} 文件的应用"
        } catch (_: Exception) {
            "无法打开该文件"
        }
    }
}