package com.landrop.desktop.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import java.awt.datatransfer.DataFlavor
import java.io.File

/**
 * Accepts files and folders dragged in from Explorer.
 *
 * Compose Desktop installs its own AWT [java.awt.dnd.DropTarget] on the window
 * content, so a DropTarget assigned to the window itself never receives drops.
 * Attaching this modifier instead keeps the drop inside Compose's dispatch and
 * lets every area that uses it react to the drag independently.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun Modifier.fileDropTarget(
    onFiles: (List<File>) -> Unit,
    onHoverChanged: (Boolean) -> Unit = {}
): Modifier {
    val latestOnFiles by rememberUpdatedState(onFiles)
    val latestOnHover by rememberUpdatedState(onHoverChanged)

    val target = remember {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean {
                val files = event.fileList()
                latestOnHover(false)
                if (files.isEmpty()) return false
                latestOnFiles(files)
                return true
            }

            override fun onEntered(event: DragAndDropEvent) = latestOnHover(true)

            override fun onExited(event: DragAndDropEvent) = latestOnHover(false)

            override fun onEnded(event: DragAndDropEvent) = latestOnHover(false)
        }
    }

    return dragAndDropTarget(
        shouldStartDragAndDrop = { event -> event.hasFileList() },
        target = target
    )
}

@OptIn(ExperimentalComposeUiApi::class)
private fun DragAndDropEvent.hasFileList(): Boolean = runCatching {
    awtTransferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
}.getOrDefault(false)

@OptIn(ExperimentalComposeUiApi::class)
private fun DragAndDropEvent.fileList(): List<File> = runCatching {
    (awtTransferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>)
        ?.filterIsInstance<File>()
        .orEmpty()
}.getOrDefault(emptyList())