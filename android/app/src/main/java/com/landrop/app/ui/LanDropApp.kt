package com.landrop.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.landrop.app.core.CoreStatus
import com.landrop.app.core.HistoryEntry
import com.landrop.app.core.LanDropCore
import com.landrop.app.core.ReceivedFile
import com.landrop.app.core.ThemeMode
import com.landrop.app.core.TransferState
import com.landrop.app.ui.theme.LanDropTheme
import com.landrop.app.ui.theme.lanDropBackground
import com.landrop.app.util.FileOpener
import kotlinx.coroutines.delay
import java.io.File

/**
 * Same as [ActivityResultContracts.OpenMultipleDocuments], but pins the initial
 * location to the picker's "Recent" view. DocumentsUI otherwise reopens at
 * whatever directory was visited last, which for a fresh install is the storage
 * root and makes the jump look like it landed in the wrong place.
 *
 * DocumentsUI exposes "Recent" as a root of its own provider: authority
 * `com.android.documentsui`, root id `recent`.
 */
private class OpenDocumentsAtRecent :
    ActivityResultContract<Array<String>, List<Uri>>() {

    override fun createIntent(context: Context, input: Array<String>): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            putExtra(Intent.EXTRA_MIME_TYPES, input)
            type = if (input.size == 1) input[0] else "*/*"
            putExtra(
                DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildRootUri("com.android.documentsui", "recent")
            )
        }

    override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> {
        if (resultCode != Activity.RESULT_OK || intent == null) return emptyList()
        val clip = intent.clipData
        if (clip != null) {
            return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
        }
        return listOfNotNull(intent.data)
    }
}

@Composable
fun LanDropApp() {
    val status by LanDropCore.status.collectAsStateWithLifecycle()
    LanDropTheme(themeMode = status.themeMode) {
        LanDropContent(status)
    }
}

@Composable
private fun LanDropContent(status: CoreStatus) {
    val peers by LanDropCore.peers.collectAsStateWithLifecycle()
    val transfers by LanDropCore.transfers.collectAsStateWithLifecycle()
    val history by LanDropCore.history.collectAsStateWithLifecycle()
    val pendingFiles by LanDropCore.pendingFiles.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val view = LocalView.current
    var toast by remember { mutableStateOf<ToastMessage?>(null) }
    val showToast: (String) -> Unit = { message ->
        toast = ToastMessage(System.nanoTime(), message)
    }

    var showHistory by rememberSaveable { mutableStateOf(false) }
    var showReceivedFiles by rememberSaveable { mutableStateOf(false) }
    // Read only inside SettingsHost so toggling it never recomposes the home screen.
    val settingsVisible = rememberSaveable { mutableStateOf(false) }
    var selectedPeerId by rememberSaveable { mutableStateOf<String?>(null) }

    val activeTransfers = transfers.filter { it.state == TransferState.ACTIVE }
    val selectedPeer = peers.firstOrNull { it.id == selectedPeerId }
    val isLight = status.themeMode == ThemeMode.LIGHT

    BackHandler(enabled = showHistory || showReceivedFiles) {
        if (showHistory) showHistory = false else showReceivedFiles = false
    }

    LaunchedEffect(isLight) {
        val window = context.findActivity()?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = isLight
            isAppearanceLightNavigationBars = isLight
        }
    }

    LaunchedEffect(Unit) {
        LanDropCore.events.collect { message -> showToast(message) }
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(1600)
            toast = null
        }
    }

    // Pick a device only when nothing is selected. A selected device that briefly
// disappears (lost beacon, rename, screen-off) keeps its id, so it is selected
// again when it returns instead of silently jumping to another device.
    LaunchedEffect(peers) {
        if (selectedPeerId == null) {
            selectedPeerId = peers.firstOrNull()?.id
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* The service keeps running even if notifications are hidden. */ }

    // System document picker; the OS grants read access only to chosen files.
    val picker = rememberLauncherForActivityResult(
        OpenDocumentsAtRecent()
    ) { uris ->
        if (uris.isNotEmpty()) {
            LanDropCore.addPendingFiles(uris)
        }
    }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val openHistoryFile: (HistoryEntry) -> Unit = { entry ->
        val file = entry.path?.let(::File)
        if (file == null || !file.exists()) {
            showToast("文件已被删除")
        } else {
            val error = FileOpener.open(context, file)
            if (error != null) {
                showToast(error)
            }
        }
    }

    val openReceivedFile: (ReceivedFile) -> Unit = { file ->
        val error = FileOpener.open(context, File(file.path))
        if (error != null) {
            showToast(error)
        }
    }

    // Resolve once at startup: opening the sheet must not touch the filesystem.
    val receivedDir = remember { LanDropCore.receiveDir().absolutePath }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .lanDropBackground()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .clipToBounds()
        ) {
            HomeScreen(
                peers = peers,
                status = status,
                pendingFiles = pendingFiles,
                selectedPeerId = selectedPeerId,
                activeTransfers = activeTransfers,
                onSelectPeer = { selectedPeerId = it.id },
                onOpenHistory = { showHistory = true },
                onOpenSettings = { settingsVisible.value = true },
                onOpenReceivedFiles = { showReceivedFiles = true },
                onPickFiles = { picker.launch(arrayOf("*/*")) },
                onClearPending = LanDropCore::clearPendingFiles,
                onRemovePending = LanDropCore::removePendingFile,
                onSend = { selectedPeer?.let(LanDropCore::sendPending) },
                onCancelTransfer = LanDropCore::cancelTransfer,
                modifier = Modifier.fillMaxSize()
            )

            // Keeps taps on empty page space from reaching the home while a
            // page is open or sliding in.
            if (showHistory || showReceivedFiles) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) { detectTapGestures { } }
                )
            }

            AnimatedVisibility(
                visible = showHistory,
                enter = slideInHorizontally(
                    animationSpec = tween(320, easing = FastOutSlowInEasing),
                    initialOffsetX = { it }
                ),
                exit = slideOutHorizontally(
                    animationSpec = tween(280, easing = FastOutSlowInEasing),
                    targetOffsetX = { it }
                )
            ) {
                PageSurface {
                    HistoryScreen(
                        entries = history,
                        activeTransfers = activeTransfers,
                        onBack = { showHistory = false },
                        onOpen = openHistoryFile,
                        onClearHistory = LanDropCore::clearHistory,
                        onCancelTransfer = LanDropCore::cancelTransfer,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            AnimatedVisibility(
                visible = showReceivedFiles,
                enter = slideInHorizontally(
                    animationSpec = tween(320, easing = FastOutSlowInEasing),
                    initialOffsetX = { it }
                ),
                exit = slideOutHorizontally(
                    animationSpec = tween(280, easing = FastOutSlowInEasing),
                    targetOffsetX = { it }
                )
            ) {
                PageSurface {
                    ReceivedFilesScreen(
                        receivedDir = receivedDir,
                        onBack = { showReceivedFiles = false },
                        onOpenFile = openReceivedFile,
                        onMessage = showToast,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            FastToastHost(
                message = toast?.message,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 104.dp)
            )
        }

        SettingsHost(
            visibleState = settingsVisible,
            status = status,
            receivedDir = receivedDir,
            onRename = LanDropCore::setDeviceName,
            onToggleReceiving = LanDropCore::setReceivingEnabled,
            onThemeChange = LanDropCore::setThemeMode,
            modifier = Modifier.fillMaxSize()
        )
    }
}

private data class ToastMessage(val id: Long, val message: String)

/** A deliberately quick bottom toast: 110 ms in, 1.6 s visible, 90 ms out. */
@Composable
private fun FastToastHost(message: String?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    var lastMessage by remember { mutableStateOf("") }
    LaunchedEffect(message) {
        if (message != null) lastMessage = message
    }
    val displayMessage = message ?: lastMessage
    AnimatedVisibility(
        visible = message != null,
        modifier = modifier,
        enter = fadeIn(tween(110)) + slideInVertically(tween(110)) { it / 3 },
        exit = fadeOut(tween(90)) + slideOutVertically(tween(90)) { it / 3 }
    ) {
        Surface(
            modifier = Modifier.pointerInput(Unit) { detectTapGestures { } },
            shape = RoundedCornerShape(12.dp),
            color = colors.surface,
            contentColor = colors.onSurface,
            border = BorderStroke(1.dp, colors.outline.copy(alpha = 0.7f)),
            shadowElevation = 6.dp
        ) {
            Text(
                text = displayMessage,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Opaque page layer so a sliding sub-page fully covers the home behind it. */
@Composable
private fun PageSurface(content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .lanDropBackground()
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        content()
    }
}

@Composable
private fun SettingsHost(
    visibleState: MutableState<Boolean>,
    status: CoreStatus,
    receivedDir: String,
    onRename: (String) -> Unit,
    onToggleReceiving: (Boolean) -> Unit,
    onThemeChange: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsSheet(
        visible = visibleState.value,
        status = status,
        receivedDir = receivedDir,
        onDismiss = { visibleState.value = false },
        onRename = onRename,
        onToggleReceiving = onToggleReceiving,
        onThemeChange = onThemeChange,
        modifier = modifier
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}