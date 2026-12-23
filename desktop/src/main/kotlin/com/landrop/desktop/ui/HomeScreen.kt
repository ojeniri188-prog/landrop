package com.landrop.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.landrop.desktop.core.CoreStatus
import com.landrop.desktop.core.Peer
import com.landrop.desktop.core.PendingFile
import com.landrop.desktop.core.TransferItem
import java.io.File
import java.util.Locale

@Composable
fun HomeScreen(
    peers: List<Peer>,
    status: CoreStatus,
    pendingFiles: List<PendingFile>,
    selectedPeerId: String?,
    activeTransfers: List<TransferItem>,
    onSelectPeer: (Peer) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenReceivedFiles: () -> Unit,
    onPickFiles: () -> Unit,
    onFilesDropped: (List<File>) -> Unit,
    onClearPending: () -> Unit,
    onRemovePending: (String) -> Unit,
    onSend: () -> Unit,
    onCancelTransfer: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedPeer = peers.firstOrNull { it.id == selectedPeerId }
    val selectedMissing = selectedPeerId != null && selectedPeer == null
    val canSend = pendingFiles.isNotEmpty() && selectedPeer != null && status.onLan

    Box(modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 190.dp)
        ) {
            item {
                HomeHeader(
                    status = status,
                    onOpenHistory = onOpenHistory,
                    onOpenSettings = onOpenSettings
                )
            }
            if (!status.onLan) {
                item {
                    OfflineBanner(
                        Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                    )
                }
            }
            item {
                ActionRow(
                    clearEnabled = pendingFiles.isNotEmpty(),
                    onPickFiles = onPickFiles,
                    onOpenReceivedFiles = onOpenReceivedFiles,
                    onClearPending = onClearPending
                )
            }
            item { Spacer(Modifier.height(8.dp)) }
            item {
                StagingBox(
                    files = pendingFiles,
                    onRemove = onRemovePending,
                    onFilesDropped = onFilesDropped,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(286.dp)
                        .padding(horizontal = 20.dp)
                )
            }
            item { Spacer(Modifier.height(10.dp)) }
            item { SectionLabel(title = "附近的设备", count = peers.size) }
            if (peers.isEmpty()) {
                item {
                    NoDevicesHint(
                        onLan = status.onLan,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
            } else {
                items(peers, key = { it.id }) { peer ->
                    DeviceCard(
                        peer = peer,
                        selected = peer.id == selectedPeerId,
                        onClick = { onSelectPeer(peer) },
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 5.dp)
                    )
                }
            }
            item { Spacer(Modifier.height(10.dp)) }
        }

        BottomSendBar(
            activeTransfers = activeTransfers,
            pendingCount = pendingFiles.size,
            selectedName = selectedPeer?.name,
            selectedMissing = selectedMissing,
            onLan = status.onLan,
            canSend = canSend,
            onSend = onSend,
            onCancel = onCancelTransfer,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun HomeHeader(
    status: CoreStatus,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "LAN DROP",
                    fontSize = 27.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 4.sp,
                    color = colors.onBackground
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = "桌面版",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 1.5.sp,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.surfaceVariant.copy(alpha = 0.6f))
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                )
            }
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(
                            if (status.onLan) colors.secondary
                            else colors.onSurfaceVariant.copy(alpha = 0.45f)
                        )
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (status.onLan) {
                        "${status.localIp ?: "局域网已连接"} · 可被发现 · ${status.deviceName}"
                    } else {
                        "未连接局域网 · ${status.deviceName}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        GlassIconButton(
            icon = Icons.Rounded.History,
            contentDescription = "传输记录",
            onClick = onOpenHistory
        )
        Spacer(Modifier.width(10.dp))
        GlassIconButton(
            icon = Icons.Rounded.Settings,
            contentDescription = "设置",
            onClick = onOpenSettings
        )
    }
}

@Composable
private fun ActionRow(
    clearEnabled: Boolean,
    onPickFiles: () -> Unit,
    onOpenReceivedFiles: () -> Unit,
    onClearPending: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TopActionButton(
            label = "添加文件",
            icon = Icons.Rounded.Add,
            filled = true,
            enabled = true,
            onClick = onPickFiles,
            modifier = Modifier.weight(1f)
        )
        TopActionButton(
            label = "管理接收文件",
            icon = Icons.Rounded.Inbox,
            filled = false,
            enabled = true,
            onClick = onOpenReceivedFiles,
            modifier = Modifier.weight(1f)
        )
        TopActionButton(
            label = "清空列表",
            icon = Icons.Rounded.DeleteSweep,
            filled = false,
            enabled = clearEnabled,
            onClick = onClearPending,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TopActionButton(
    label: String,
    icon: ImageVector,
    filled: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val content: @Composable () -> Unit = {
        Row(
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    if (filled) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier
                .height(56.dp)
                .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default),
            shape = shape,
            contentPadding = PaddingValues(horizontal = 6.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
                disabledContainerColor = colors.surfaceVariant,
                disabledContentColor = colors.onSurfaceVariant.copy(alpha = 0.55f)
            )
        ) {
            content()
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier
                .height(56.dp)
                .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default),
            shape = shape,
            contentPadding = PaddingValues(horizontal = 6.dp),
            border = BorderStroke(
                1.dp,
                if (enabled) colors.primary.copy(alpha = 0.55f)
                else colors.outline.copy(alpha = 0.6f)
            ),
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = colors.primary,
                disabledContentColor = colors.onSurfaceVariant.copy(alpha = 0.45f)
            )
        ) {
            content()
        }
    }
}

@Composable
private fun StagingBox(
    files: List<PendingFile>,
    onRemove: (String) -> Unit,
    onFilesDropped: (List<File>) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(22.dp)
    var dropHover by remember { mutableStateOf(false) }
    val borderColor = colors.primary.copy(alpha = if (dropHover) 1f else 0.62f)
    val totalBytes = files.sumOf { it.size }

    Box(
        modifier.fileDropTarget(
            onFiles = onFilesDropped,
            onHoverChanged = { dropHover = it }
        )
    ) {
        Box(
            Modifier
                .matchParentSize()
                .clip(shape)
                .background(
                    if (dropHover) colors.primary.copy(alpha = 0.10f)
                    else colors.surface.copy(alpha = 0.42f)
                )
        )
        Canvas(Modifier.matchParentSize()) {
            val stroke = (if (dropHover) 2.2.dp else 1.4.dp).toPx()
            drawRoundRect(
                color = borderColor,
                topLeft = Offset(stroke / 2f, stroke / 2f),
                size = Size(size.width - stroke, size.height - stroke),
                cornerRadius = CornerRadius(22.dp.toPx()),
                style = Stroke(
                    width = stroke,
                    pathEffect = PathEffect.dashPathEffect(
                        intervals = floatArrayOf(9.dp.toPx(), 7.dp.toPx()),
                        phase = 0f
                    )
                )
            )
        }

        Column(
            Modifier
                .fillMaxSize()
                .padding(16.dp)
        ) {
            if (files.isEmpty()) {
                EmptyStaging(Modifier.fillMaxSize())
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "待发送 ${files.size} 个，共 ${formatTotalSize(totalBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "可继续拖入文件",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.7f)
                    )
                }
                Spacer(Modifier.height(6.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    itemsIndexed(files, key = { _, file -> file.id }) { index, file ->
                        PendingFileRow(
                            file = file,
                            onRemove = { onRemove(file.id) }
                        )
                        if (index != files.lastIndex) {
                            HorizontalDivider(
                                color = colors.outline.copy(alpha = 0.55f),
                                thickness = 1.dp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStaging(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.NoteAdd,
            contentDescription = null,
            tint = colors.primary.copy(alpha = 0.85f),
            modifier = Modifier.size(40.dp)
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "暂无待发送文件",
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface
        )
        Spacer(Modifier.height(5.dp))
        Text(
            text = "把文件 / 文件夹拖到这个虚线框里，或点「添加文件」。",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun PendingFileRow(
    file: PendingFile,
    onRemove: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surfaceVariant.copy(alpha = 0.6f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = fileTypeIcon(file.name, file.mime),
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(17.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = file.name,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${formatBytes(file.size)} · ${file.path}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "移除",
                tint = colors.onSurfaceVariant.copy(alpha = 0.75f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun NoDevicesHint(
    onLan: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surfaceVariant.copy(alpha = 0.30f))
            .border(1.dp, colors.outline.copy(alpha = 0.6f), shape)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = colors.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (onLan) {
                "正在搜索附近设备… 若长时间无设备，请检查防火墙是否允许 LAN Drop"
            } else {
                "未发现设备 · 请把电脑和手机连到同一 Wi-Fi 或热点"
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        if (onLan) {
            PulsingDot(color = colors.secondary)
        } else {
            Box(
                Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(colors.onSurfaceVariant.copy(alpha = 0.4f))
            )
        }
    }
}

@Composable
private fun BottomSendBar(
    activeTransfers: List<TransferItem>,
    pendingCount: Int,
    selectedName: String?,
    selectedMissing: Boolean,
    onLan: Boolean,
    canSend: Boolean,
    onSend: () -> Unit,
    onCancel: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val label = when {
        pendingCount == 0 -> "先添加待发送文件"
        !onLan -> "未连接局域网"
        selectedMissing -> "接收设备已离线，等待重连"
        selectedName == null -> "请选择接收设备"
        else -> "发送 $pendingCount 个文件给 $selectedName"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Transparent,
                        colors.background.copy(alpha = 0.94f),
                        colors.background
                    )
                )
            )
            .padding(horizontal = 20.dp)
            .padding(top = 22.dp, bottom = 18.dp)
    ) {
        activeTransfers.firstOrNull()?.let { item ->
            TransferCard(
                item = item,
                onCancel = { onCancel(item.id) }
            )
            Spacer(Modifier.height(10.dp))
        }
        if (activeTransfers.size > 1) {
            Text(
                text = "另有 ${activeTransfers.size - 1} 个传输进行中",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
            )
        }
        Button(
            onClick = onSend,
            enabled = canSend,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .pointerHoverIcon(if (canSend) PointerIcon.Hand else PointerIcon.Default),
            shape = RoundedCornerShape(17.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
                disabledContainerColor = colors.surfaceVariant,
                disabledContentColor = colors.onSurfaceVariant.copy(alpha = 0.55f)
            ),
            elevation = ButtonDefaults.buttonElevation(
                defaultElevation = 0.dp,
                pressedElevation = 0.dp,
                disabledElevation = 0.dp
            )
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.Send,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatTotalSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    return String.format(Locale.US, "%.1f MB", kb / 1024.0)
}