package com.landrop.desktop.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.ui.graphics.vector.ImageVector
import java.util.Locale

fun fileTypeIcon(name: String, mime: String? = null): ImageVector {
    val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    return when {
        mime?.startsWith("image/") == true -> Icons.Rounded.Image
        mime?.startsWith("video/") == true -> Icons.Rounded.Movie
        mime?.startsWith("audio/") == true -> Icons.Rounded.MusicNote
        extension == "pdf" -> Icons.Rounded.PictureAsPdf
        extension in setOf("zip", "rar", "7z", "tar", "gz") -> Icons.Rounded.FolderZip
        extension == "apk" -> Icons.Rounded.Apps
        extension in setOf("txt", "md", "log", "json", "xml", "csv") ->
            Icons.Rounded.Description
        else -> Icons.AutoMirrored.Rounded.InsertDriveFile
    }
}