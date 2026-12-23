package com.landrop.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.landrop.app.core.HistoryEntry
import com.landrop.app.core.TransferItem
import com.landrop.app.ui.components.GlassIconButton
import com.landrop.app.ui.components.HistoryCard
import com.landrop.app.ui.components.TransferCard

@Composable
fun HistoryScreen(
    entries: List<HistoryEntry>,
    activeTransfers: List<TransferItem>,
    onBack: () -> Unit,
    onOpen: (HistoryEntry) -> Unit,
    onClearHistory: () -> Unit,
    onCancelTransfer: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
    val visibleEntries = entries.filter { it.timestamp >= cutoff }
    var showClearDialog by remember { mutableStateOf(false) }

    Column(modifier) {
        HistoryHeader(
            count = visibleEntries.size,
            onBack = onBack,
            onClear = { if (visibleEntries.isNotEmpty()) showClearDialog = true },
            clearEnabled = visibleEntries.isNotEmpty()
        )
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (activeTransfers.isNotEmpty()) {
                item {
                    Text(
                        text = "正在传输",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                    )
                }
                items(activeTransfers, key = { "active-${it.id}" }) { item ->
                    TransferCard(
                        item = item,
                        onCancel = { onCancelTransfer(item.id) }
                    )
                }
                item { Spacer(Modifier.height(6.dp)) }
            }

            if (visibleEntries.isEmpty()) {
                item { EmptyHistory(Modifier.padding(top = 48.dp)) }
            } else {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "最近传输",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = visibleEntries.size.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
                items(visibleEntries, key = { it.id }) { entry ->
                    HistoryCard(entry = entry, onOpen = onOpen)
                }
                item {
                    Text(
                        text = "仅显示最近 7 天的记录 · 接收文件保存在应用专属 Download/LanDrop 目录",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.65f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 20.dp)
                    )
                }
            }
        }
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = {
                Text(text = "删除全部记录？", color = colors.onBackground)
            },
            text = {
                Text(
                    text = "将清空最近 7 天的传输记录，已接收的文件不会被删除。",
                    color = colors.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearDialog = false
                        onClearHistory()
                    }
                ) {
                    Text("删除", color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) {
                    Text("取消", color = colors.onSurfaceVariant)
                }
            },
            containerColor = colors.surface,
            titleContentColor = colors.onBackground,
            textContentColor = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun HistoryHeader(
    count: Int,
    onBack: () -> Unit,
    onClear: () -> Unit,
    clearEnabled: Boolean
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
                text = "传输记录",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.onBackground
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "最近 7 天 · $count 条记录",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant
            )
        }
        GlassIconButton(
            icon = Icons.Rounded.DeleteSweep,
            contentDescription = "删除记录",
            onClick = onClear,
            enabled = clearEnabled
        )
    }
}

@Composable
private fun EmptyHistory(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth(),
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
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = colors.onSurfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "最近 7 天没有传输记录",
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "选择一台附近设备开始发送，或等待其他设备发来文件",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 30.dp)
        )
    }
}