package com.landrop.desktop.core

import java.io.File

/** A device discovered on the same LAN. */
data class Peer(
    val id: String,
    val name: String,
    val model: String,
    val host: String,
    val port: Int,
    val lastSeen: Long
)

enum class Direction { INCOMING, OUTGOING }

enum class TransferState { ACTIVE, DONE, FAILED }

enum class ThemeMode { DARK, LIGHT }

/** A local file staged for sending. */
data class PendingFile(
    val id: String,
    val path: String,
    val name: String,
    val size: Long,
    val mime: String?
)

/** A file that already exists in the receive directory. */
data class ReceivedFile(
    val path: String,
    val name: String,
    val size: Long,
    val modifiedAt: Long
)

data class TransferItem(
    val id: String,
    val direction: Direction,
    val fileName: String,
    val peerName: String,
    val totalBytes: Long,
    val bytes: Long,
    val speedBps: Long,
    val state: TransferState = TransferState.ACTIVE,
    val startedAt: Long = System.currentTimeMillis(),
    val error: String? = null
) {
    val progress: Float
        get() = if (totalBytes <= 0L) 0f else (bytes.toFloat() / totalBytes).coerceIn(0f, 1f)
}

data class HistoryEntry(
    val id: String,
    val fileName: String,
    val sizeBytes: Long,
    val direction: Direction,
    val peerName: String,
    val timestamp: Long,
    val path: String? = null
)

data class CoreStatus(
    val deviceName: String = "",
    val localIp: String? = null,
    val onLan: Boolean = false,
    val serverRunning: Boolean = false,
    val receivingEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val receiveDir: String = "",
    val error: String? = null
)

/** Events emitted from the networking layer into the core state holder. */
sealed interface TransferEvent {
    data class Started(val item: TransferItem) : TransferEvent
    data class Progress(val id: String, val bytes: Long) : TransferEvent
    data class Finished(val id: String, val file: File?) : TransferEvent
    data class Failed(val id: String, val error: String) : TransferEvent
}