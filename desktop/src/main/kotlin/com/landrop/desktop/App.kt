package com.landrop.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.landrop.desktop.core.DesktopCore
import com.landrop.desktop.ui.HistoryScreen
import com.landrop.desktop.ui.HomeScreen
import com.landrop.desktop.ui.ReceivedFilesScreen
import com.landrop.desktop.ui.SettingsPanel
import com.landrop.desktop.ui.fileDropTarget
import com.landrop.desktop.ui.theme.LanDropTheme
import com.landrop.desktop.ui.theme.lanDropBackground
import kotlinx.coroutines.delay

private enum class Page { HOME, HISTORY, RECEIVED }

private data class ToastMessage(val text: String, val id: Long)

@Composable
fun App(onPickFiles: () -> Unit, onChooseFolder: () -> Unit) {
    val status by DesktopCore.status.collectAsState()
    val peers by DesktopCore.peers.collectAsState()
    val transfers by DesktopCore.transfers.collectAsState()
    val history by DesktopCore.history.collectAsState()
    val pending by DesktopCore.pendingFiles.collectAsState()
    val received by DesktopCore.receivedFiles.collectAsState()

    var page by remember { mutableStateOf(Page.HOME) }
    var settingsOpen by remember { mutableStateOf(false) }
    var selectedPeerId by remember { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<ToastMessage?>(null) }

    LaunchedEffect(Unit) {
        DesktopCore.init()
        DesktopCore.start()
    }

    LaunchedEffect(peers) {
        // Only pick a device when nothing is selected. If the selected device
        // drops out for a heartbeat (lost beacon, rename, Wi-Fi power save),
        // keep its id so it is selected again when it returns.
        if (selectedPeerId == null) {
            selectedPeerId = peers.firstOrNull()?.id
        }
    }

    LaunchedEffect(Unit) {
        DesktopCore.events.collect { message ->
            toast = ToastMessage(message, System.nanoTime())
        }
    }

    LaunchedEffect(toast) {
        val current = toast ?: return@LaunchedEffect
        delay(2800)
        if (toast?.id == current.id) toast = null
    }

    fun notify(message: String) {
        toast = ToastMessage(message, System.nanoTime())
    }

    LanDropTheme(status.themeMode) {
        val colors = MaterialTheme.colorScheme
        Box(
            Modifier
                .fillMaxSize()
                .lanDropBackground()
                // Dropping anywhere on the window still stages files. The
                // staging box has its own target for the highlight feedback.
                .fileDropTarget(onFiles = { DesktopCore.addFiles(it) })
        ) {
            PageColumn {
                HomeScreen(
                    peers = peers,
                    status = status,
                    pendingFiles = pending,
                    selectedPeerId = selectedPeerId,
                    activeTransfers = transfers,
                    onSelectPeer = { selectedPeerId = it.id },
                    onOpenHistory = { page = Page.HISTORY },
                    onOpenSettings = { settingsOpen = true },
                    onOpenReceivedFiles = {
                        DesktopCore.refreshReceived()
                        page = Page.RECEIVED
                    },
                    onPickFiles = onPickFiles,
                    onFilesDropped = { DesktopCore.addFiles(it) },
                    onClearPending = { DesktopCore.clearPendingFiles() },
                    onRemovePending = { DesktopCore.removePendingFile(it) },
                    onSend = {
                        peers.firstOrNull { it.id == selectedPeerId }?.let { peer ->
                            DesktopCore.sendPending(peer)
                        }
                    },
                    onCancelTransfer = { DesktopCore.cancelTransfer(it) },
                    modifier = Modifier.fillMaxSize()
                )
            }

            AnimatedVisibility(
                visible = page == Page.HISTORY,
                enter = slideInHorizontally(
                    animationSpec = tween(300, easing = FastOutSlowInEasing)
                ) { it },
                exit = slideOutHorizontally(
                    animationSpec = tween(260, easing = FastOutSlowInEasing)
                ) { it }
            ) {
                Box(Modifier.fillMaxSize().background(colors.background)) {
                    PageColumn {
                        HistoryScreen(
                            history = history,
                            onBack = { page = Page.HOME },
                            onClear = {
                                DesktopCore.clearHistory()
                                notify("已清空传输记录")
                            },
                            onOpenEntry = { entry ->
                                val path = entry.path
                                if (path.isNullOrBlank()) {
                                    notify("文件已被删除")
                                } else {
                                    DesktopCore.openReceivedFile(path)
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = page == Page.RECEIVED,
                enter = slideInHorizontally(
                    animationSpec = tween(300, easing = FastOutSlowInEasing)
                ) { it },
                exit = slideOutHorizontally(
                    animationSpec = tween(260, easing = FastOutSlowInEasing)
                ) { it }
            ) {
                Box(Modifier.fillMaxSize().background(colors.background)) {
                    PageColumn {
                        ReceivedFilesScreen(
                            files = received,
                            receiveDir = status.receiveDir,
                            onBack = { page = Page.HOME },
                            onOpenFolder = { DesktopCore.openReceiveDir() },
                            onOpenFile = { DesktopCore.openReceivedFile(it.path) },
                            onReveal = { DesktopCore.showInExplorer(it.path) },
                            onDelete = { file ->
                                if (DesktopCore.deleteReceivedFile(file.path)) {
                                    notify("已删除 ${file.name}")
                                } else {
                                    notify("删除失败，文件可能已被占用")
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = settingsOpen,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.42f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { settingsOpen = false }
                )
            }

            AnimatedVisibility(
                visible = settingsOpen,
                enter = slideInHorizontally(
                    animationSpec = tween(300, easing = FastOutSlowInEasing)
                ) { it },
                exit = slideOutHorizontally(
                    animationSpec = tween(260, easing = FastOutSlowInEasing)
                ) { it },
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                SettingsPanel(
                    status = status,
                    onClose = { settingsOpen = false },
                    onRename = {
                        DesktopCore.setDeviceName(it)
                        notify("设备名称已更新")
                    },
                    onToggleReceiving = { DesktopCore.setReceivingEnabled(it) },
                    onTheme = { DesktopCore.setThemeMode(it) },
                    onOpenFolder = { DesktopCore.openReceiveDir() },
                    onChooseFolder = onChooseFolder
                )
            }

            AnimatedVisibility(
                visible = toast != null,
                enter = fadeIn(tween(160)) + slideInVertically(tween(200)) { it / 2 },
                exit = fadeOut(tween(160)),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 104.dp)
            ) {
                toast?.let { message ->
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(colors.surface)
                            .border(
                                1.dp,
                                colors.outline.copy(alpha = 0.7f),
                                RoundedCornerShape(20.dp)
                            )
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = message.text,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PageColumn(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(
            Modifier
                .widthIn(max = 960.dp)
                .fillMaxHeight()
        ) {
            content()
        }
    }
}