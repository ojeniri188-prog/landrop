package com.landrop.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landrop.app.core.LanDropCore
import com.landrop.app.core.ReceivedFile
import com.landrop.app.ui.components.GlassIconButton
import com.landrop.app.util.ReceivedFileSaver
import com.landrop.app.util.SaveResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun ReceivedFilesScreen(
    receivedDir: String,
    onBack: () -> Unit,
    onOpenFile: (ReceivedFile) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme

    var files by remember { mutableStateOf<List<ReceivedFile>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var pendingDelete by remember { mutableStateOf<ReceivedFile?>(null) }

    LaunchedEffect(refreshKey) {
        loading = true
        files = withContext(Dispatchers.IO) { LanDropCore.listReceivedFiles() }
        loading = false
    }

    fun saveTo(file: ReceivedFile) {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ReceivedFileSaver.save(context, File(file.path))
            }
            onMessage(
                when (result) {
                    is SaveResult.Success -> result.message
                    is SaveResult.Failure -> result.message
                }
            )
        }
    }

    Column(modifier.fillMaxSize()) {
        ReceivedFilesHeader(
            count = files.size,
            totalBytes = files.sumOf { it.size },
            onBack = onBack,
            onRefresh = { refreshKey++ }
        )

        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 12.dp)
                .padding(bottom = 14.dp)
        ) {
            val frameShape = RoundedCornerShape(22.dp)
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(frameShape)
                    .background(colors.surface.copy(alpha = 0.42f))
                    .border(
                        width = 1.5.dp,
                        color = colors.primary.copy(alpha = 0.60f),
                        shape = frameShape
                    )
            ) {
                when {
                    loading -> CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(28.dp),
                        color = colors.primary,
                        strokeWidth = 2.dp
                    )

                    files.isEmpty() -> EmptyReceivedFiles(Modifier.align(Alignment.Center))

                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = 12.dp,
                            bottom = 14.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(files, key = { it.path }) { file ->
                            ReceivedFileCard(
                                file = file,
                                onOpen = { onOpenFile(file) },
                                onExport = { saveTo(file) },
                                onDelete = { pendingDelete = file }
                            )
                        }
                        item {
                            Text(
                                text = "文件保存在应用专属目录：\n$receivedDir",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant.copy(alpha = 0.65f),
                                fontFamily = FontFamily.Monospace,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 16.dp)
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { file ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = {
                Text(text = "删除文件？", color = colors.onSurface)
            },
            text = {
                Text(
                    text = "将从本机删除「${file.name}」。接收记录仍会保留，之后点击记录会提示文件已被删除。",
                    color = colors.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        scope.launch {
                            val deleted = withContext(Dispatchers.IO) {
                                LanDropCore.deleteReceivedFile(file.path)
                            }
                            onMessage(if (deleted) "已删除 ${file.name}" else "删除失败")
                            refreshKey++
                        }
                    }
                ) {
                    Text("删除", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消", color = colors.onSurfaceVariant)
                }
            },
            containerColor = colors.surface,
            titleContentColor = colors.onSurface,
            textContentColor = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun ReceivedFilesHeader(
    count: Int,
    totalBytes: Long,
    onBack: () -> Unit,
    onRefresh: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GlassIconButton(
            icon = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = "返回",
            onClick = onBack
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "接收文件",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.onBackground
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "$count 个 · 共 ${formatBytes(totalBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        GlassIconButton(
            icon = Icons.Rounded.Refresh,
            contentDescription = "刷新",
            onClick = onRefresh
        )
    }
}

@Composable
private fun ReceivedFileCard(
    file: ReceivedFile,
    onOpen: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceVariant.copy(alpha = 0.28f))
            .border(1.dp, colors.outline.copy(alpha = 0.6f), shape)
            .clickable(onClick = onOpen)
            .padding(start = 14.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(colors.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = fileTypeIcon(file.name),
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(17.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = file.name,
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${formatBytes(file.size)} · ${formatTime(file.modifiedAt)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onExport) {
            Icon(
                imageVector = Icons.Rounded.Download,
                contentDescription = "下载到系统下载",
                tint = colors.primary,
                modifier = Modifier.size(19.dp)
            )
        }
        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = "删除",
                tint = colors.error.copy(alpha = 0.85f),
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun EmptyReceivedFiles(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.padding(horizontal = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(colors.surfaceVariant.copy(alpha = 0.4f))
                .border(1.dp, colors.outline.copy(alpha = 0.7f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = colors.onSurfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "还没有接收文件",
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "其他设备发来的文件会出现在这里",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center
        )
    }
}