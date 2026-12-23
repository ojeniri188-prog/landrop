package com.landrop.desktop.core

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
    private val selfName: () -> String,
    private val listener: (TransferEvent) -> Unit
) {
    data class OutgoingFile(
        val path: String,
        val name: String,
        val size: Long,
        val mime: String?
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<String, Job>()
    private val sockets = ConcurrentHashMap<String, Socket>()

    /** Three parallel connections are plenty for a LAN and keep progress readable. */
    private val gate = Semaphore(3)

    fun send(peer: Peer, file: OutgoingFile) {
        val id = UUID.randomUUID().toString()
        val item = TransferItem(
            id = id,
            direction = Direction.OUTGOING,
            fileName = file.name,
            peerName = peer.name,
            totalBytes = file.size,
            bytes = 0,
            speedBps = 0
        )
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
        val socket = Socket()
        sockets[id] = socket
        socket.use {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.connect(InetSocketAddress(peer.host, peer.port), 10_000)
            socket.soTimeout = 20_000

            val output = BufferedOutputStream(socket.getOutputStream(), 64 * 1024)
            val input = BufferedInputStream(socket.getInputStream())

            output.write(
                Protocol.offerHeader(selfName(), file.name, file.size, file.mime)
                    .toByteArray(Charsets.UTF_8)
            )
            output.flush()

            val reply = Protocol.readLine(input) ?: throw IOException("对方没有响应")
            val json = runCatching { JSONObject(reply) }.getOrNull()
                ?: throw IOException("对方返回了无效响应")
            if (json.optString("type") != "accept") {
                throw IOException(json.optString("reason").ifBlank { "对方拒绝接收" })
            }

            socket.soTimeout = 0
            val source = File(file.path)
            if (!source.isFile) throw IOException("文件已被移动或删除")

            var sent = 0L
            var lastTick = 0L
            FileInputStream(source).use { stream ->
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

            if (sent != file.size) throw IOException("文件读取不完整")

            // Wait for the receiver's commit acknowledgement before reporting success.
            socket.soTimeout = 10_000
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
            listener(TransferEvent.Finished(id, null))
        }
    }
}