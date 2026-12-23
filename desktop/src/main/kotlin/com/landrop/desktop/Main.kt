package com.landrop.desktop

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.landrop.desktop.core.DesktopCore
import com.landrop.desktop.core.FirewallSetup
import java.awt.Dimension
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Window
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.JOptionPane

private var instanceLock: FileLock? = null
private var instanceLockFile: RandomAccessFile? = null

fun main() {
    if (!acquireInstanceLock()) {
        JOptionPane.showMessageDialog(
            null,
            "LAN Drop 已经在运行。\n请在任务栏切换到已打开的窗口。",
            "LAN Drop",
            JOptionPane.INFORMATION_MESSAGE
        )
        return
    }

    FirewallSetup.ensureAllowed()

    application {
        val windowState = rememberWindowState(
            width = 1120.dp,
            height = 760.dp,
            position = WindowPosition(Alignment.Center)
        )

        Window(
            onCloseRequest = {
                DesktopCore.stop()
                exitApplication()
            },
            state = windowState,
            title = "LAN Drop"
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = Dimension(860, 600)
                loadIcon(window)
            }

            App(
                onPickFiles = {
                    val files = pickFiles(window)
                    if (files.isNotEmpty()) DesktopCore.addFiles(files)
                },
                onChooseFolder = { chooseReceiveFolder(window) }
            )
        }
    }
}

/**
 * Two instances would fight over UDP 45888 / TCP 45889 and the user would only
 * see "port busy" errors, so the second launch is stopped here instead.
 */
private fun acquireInstanceLock(): Boolean = runCatching {
    DesktopCore.dataDir.mkdirs()
    val file = RandomAccessFile(File(DesktopCore.dataDir, ".instance.lock"), "rw")
    val lock = file.channel.tryLock()
    if (lock == null) {
        file.close()
        false
    } else {
        instanceLockFile = file
        instanceLock = lock
        true
    }
}.getOrDefault(true)

private fun loadIcon(window: Window) {
    runCatching {
        val stream = object {}.javaClass.getResourceAsStream("/icons/landrop.png") ?: return@runCatching
        stream.use { window.setIconImage(ImageIO.read(it)) }
    }
}

private fun chooseReceiveFolder(window: Window) {
    val chooser = JFileChooser(DesktopCore.receiveDir).apply {
        dialogTitle = "选择接收文件保存位置"
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        isAcceptAllFileFilterUsed = false
    }
    if (chooser.showOpenDialog(window) == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFile?.let(DesktopCore::changeReceiveDir)
    }
}

private fun pickFiles(window: Window): List<File> {
    val owner = window as? Frame
    val dialog = FileDialog(owner, "选择要发送的文件", FileDialog.LOAD)
    dialog.isMultipleMode = true
    dialog.isVisible = true
    return dialog.files?.toList().orEmpty()
}