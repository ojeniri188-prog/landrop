package com.landrop.app.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class TransferClient(
    private val context: Context,
    private val selfName: () -> String,
    private val listener: (TransferEvent) -> Unit
) {
    data class OutgoingFile(
        val uri: Uri,
        val name: String,
        val size: Long,
        val mime: String?
    )

    /** Either the original content URI or a verified local copy. */
    private data class PreparedSource(
        val uri: Uri?,
        val file: File?,
        val size: Long
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val sockets = ConcurrentHashMap<String, Socket>()

    /** Three parallel connections are plenty for a LAN and keep progress readable. */
    private val gate = Semaphore(3)

    fun send(peer: Peer, file: OutgoingFile) {
        val id = UUID.randomUUID().toString()
        val item = transferItem(id, peer, file, TransferPhase.SENDING)
        listener(TransferEvent.Started(item))

        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                gate.acquire()
            } catch (_: CancellationException) {
                return@launch
            }
            try {
                runTransfer(id, peer, file)
            } catch (_: CancellationException) {
                // Cancelled locally; the core has already dropped this transfer.
            } catch (e: Exception) {
                listener(TransferEvent.Failed(id, e.message ?: "发送失败"))
            } finally {
                sockets.remove(id)
                gate.release()
            }
        }

        jobs[id] = job
        job.invokeOnCompletion {
            jobs.remove(id)
            sockets.remove(id)
        }
        job.start()
    }

    fun cancel(id: String) {
        jobs[id]?.cancel()
        runCatching { sockets[id]?.close() }
    }

    @Synchronized
    fun stop() {
        jobs.keys.toList().forEach { cancel(it) }
        sockets.values.forEach { runCatching { it.close() } }
        sockets.clear()
        jobs.clear()
    }

    private suspend fun runTransfer(id: String, peer: Peer, file: OutgoingFile) {
        var cache: File? = null
        try {
            val prepared = prepareSource(id, peer, file)
            cache = prepared.file

            if (sendOnce(id, peer, file, prepared)) {
                listener(TransferEvent.Finished(id, null))
                return
            }

            // A verified local copy that still read short is a real failure.
            if (prepared.file != null) throw IOException("文件读取不完整")

            // The direct URI read stopped early. Copy it once and retry. Picker
            // metadata is not reliable for still-plus-video files, so a copy is
            // accepted when it matches the declared size or is structurally
            // complete; the copy's real length is what gets sent.
            listener(TransferEvent.Phase(id, TransferPhase.PREPARING))
            val result = SendCache.prepareVerified(
                context, file.uri, file.name, file.mime, file.size
            )
            val copy = result.file
                ?: throw IOException(unreadableMessage(file, result.bestBytes, motion = false))
            cache = copy
            val copySize = copy.length()

            currentCoroutineContext().ensureActive()
            listener(
                TransferEvent.Started(
                    transferItem(id, peer, file, TransferPhase.RETRYING, copySize)
                )
            )

            if (!sendOnce(id, peer, file, PreparedSource(null, copy, copySize))) {
                throw IOException("文件读取不完整")
            }
            listener(TransferEvent.Finished(id, null))
        } finally {
            SendCache.release(cache)
        }
    }

    /**
     * Decides whether the original URI can be streamed directly. If the
     * provider cannot give a consistent size, stage a local copy first and send
     * the copy's real length; only bytes that do not even start like a picture
     * are treated as unreadable.
     */
    private suspend fun prepareSource(
        id: String,
        peer: Peer,
        file: OutgoingFile
    ): PreparedSource {
        // Motion photos are never streamed directly: their picker metadata
        // (still size vs. still+video size) differs between OEM providers, and
        // a wrong first attempt would leave a truncated file on the receiver.
        if (MotionPhotos.isMotionPhoto(context, file.uri, file.name, file.mime)) {
            listener(TransferEvent.Phase(id, TransferPhase.PREPARING))
            val result = SendCache.prepareVerified(
                context, file.uri, file.name, file.mime, file.size, preferMotion = true
            )
            val copy = result.file
                ?: throw IOException(unreadableMessage(file, result.bestBytes, motion = true))
            listener(
                TransferEvent.Started(
                    transferItem(id, peer, file, TransferPhase.SENDING, copy.length())
                )
            )
            return PreparedSource(null, copy, copy.length())
        }

        val statSize = runCatching {
            context.contentResolver.openFileDescriptor(file.uri, "r")?.use { it.statSize }
        }.getOrNull() ?: -1L

        if (statSize > 0L && statSize == file.size) {
            return PreparedSource(file.uri, null, file.size)
        }

        listener(TransferEvent.Phase(id, TransferPhase.PREPARING))
        val result = SendCache.prepareVerified(
            context, file.uri, file.name, file.mime, file.size
        )
        val copy = result.file
            ?: throw IOException(unreadableMessage(file, result.bestBytes, motion = false))

        currentCoroutineContext().ensureActive()
        listener(
            TransferEvent.Started(
                transferItem(id, peer, file, TransferPhase.SENDING, copy.length())
            )
        )
        return PreparedSource(null, copy, copy.length())
    }

    /** Includes the real byte count and the provider, so a screenshot is diagnosable. */
    private fun unreadableMessage(file: OutgoingFile, actual: Long, motion: Boolean): String {
        val what = if (motion) "动态照片" else "文件"
        val source = file.uri.authority?.let { "，来源 $it" }.orEmpty()
        val hint = if (motion) "请先在相册中保存到本地再发送" else "请先保存到本地再发送"
        return "$what 未能完整读取（实际 $actual / 预期 ${file.size}$source），$hint"
    }

    private suspend fun sendOnce(
        id: String,
        peer: Peer,
        file: OutgoingFile,
        prepared: PreparedSource
    ): Boolean {
        val socket = Socket()
        sockets[id] = socket
        socket.use {
            it.tcpNoDelay = true
            it.keepAlive = true
            it.connect(InetSocketAddress(peer.host, peer.port), 10_000)
            it.soTimeout = 20_000

            val output = BufferedOutputStream(it.getOutputStream(), 64 * 1024)
            val input = BufferedInputStream(it.getInputStream())

            output.write(
                Protocol.offerHeader(selfName(), file.name, prepared.size, file.mime)
                    .toByteArray(Charsets.UTF_8)
            )
            output.flush()

            val reply = Protocol.readLine(input) ?: throw IOException("对方没有响应")
            val json = runCatching { JSONObject(reply) }.getOrNull()
                ?: throw IOException("对方返回了无效响应")
            if (json.optString("type") != "accept") {
                throw IOException(json.optString("reason").ifBlank { "对方拒绝接收" })
            }

            it.soTimeout = 0
            val source = if (prepared.file != null) {
                FileInputStream(prepared.file)
            } else {
                context.contentResolver.openInputStream(prepared.uri ?: file.uri)
                    ?: throw IOException("无法读取所选文件")
            }

            var sent = 0L
            var lastTick = 0L
            source.use { stream ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = stream.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    sent += read
                    val now = System.currentTimeMillis()
                    if (now - lastTick >= 150) {
                        listener(TransferEvent.Progress(id, sent))
                        lastTick = now
                    }
                }
                output.flush()
            }

            if (sent != prepared.size) return false

            // Wait for the receiver's commit acknowledgement before reporting success.
            it.soTimeout = 10_000
            val confirmation = try {
                Protocol.readLine(input)
            } catch (_: Exception) {
                null
            }
            val ack = confirmation?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (ack?.optString("type") != "done") {
                throw IOException("对方未确认接收完成")
            }

            listener(TransferEvent.Progress(id, sent))
            return true
        }
    }

    private fun transferItem(
        id: String,
        peer: Peer,
        file: OutgoingFile,
        phase: TransferPhase,
        totalBytes: Long = file.size
    ): TransferItem = TransferItem(
        id = id,
        direction = Direction.OUTGOING,
        fileName = file.name,
        peerName = peer.name,
        totalBytes = totalBytes,
        bytes = 0,
        speedBps = 0,
        phase = phase
    )
}