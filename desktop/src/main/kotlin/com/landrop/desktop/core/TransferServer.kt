package com.landrop.desktop.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Accepts one file per TCP connection. Data is written to a hidden partial file
 * and only renamed when the advertised byte count has arrived — identical to
 * the Android receiver, so either side can be on either end.
 */
class TransferServer(
    private val receiveDir: () -> File,
    private val accepting: () -> Boolean,
    private val onHello: (Peer) -> Unit,
    private val listener: (TransferEvent) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sockets = ConcurrentHashMap<String, Socket>()
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    @Volatile
    private var running = false

    @Synchronized
    fun start(): Boolean {
        if (running) return true
        return try {
            serverSocket = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(Protocol.TRANSFER_PORT))
            }
            running = true
            acceptJob = scope.launch { acceptLoop() }
            true
        } catch (_: Exception) {
            runCatching { serverSocket?.close() }
            serverSocket = null
            running = false
            false
        }
    }

    @Synchronized
    fun stop() {
        if (!running) return
        running = false
        acceptJob?.cancel()
        acceptJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        sockets.values.forEach { runCatching { it.close() } }
        sockets.clear()
    }

    fun cancel(id: String) {
        val socket = sockets.remove(id)
        runCatching { socket?.close() }
    }

    private suspend fun acceptLoop() {
        val server = serverSocket ?: return
        while (running) {
            val socket = try {
                server.accept()
            } catch (_: Exception) {
                break
            }
            scope.launch { handle(socket) }
        }
    }

    private fun handle(socket: Socket) {
        var temp: File? = null
        var target: File? = null
        var transferId: String? = null
        var completed = false

        try {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.soTimeout = 20_000
            val input = BufferedInputStream(socket.getInputStream(), 64 * 1024)
            val output = BufferedOutputStream(socket.getOutputStream())

            val header = Protocol.readLine(input) ?: return
            val json = runCatching { JSONObject(header) }.getOrNull() ?: return
            when (json.optString("type")) {
                "hello" -> {
                    registerHello(socket, json)
                    runCatching {
                        output.write(Protocol.helloAckMessage().toByteArray(Charsets.UTF_8))
                        output.flush()
                    }
                    return
                }

                "offer" -> Unit
                else -> return
            }

            val name = Files.safeFileName(json.optString("name", "file"))
            val size = json.optLong("size", -1L)
            val from = json.optString("from").ifBlank {
                socket.inetAddress?.hostAddress ?: "未知设备"
            }

            if (size <= 0L) {
                reject(output, "文件大小无效")
                return
            }
            if (!accepting()) {
                reject(output, "对方已关闭接收")
                return
            }
            val targetDir = receiveDir()
            targetDir.mkdirs()
            if (!targetDir.isDirectory) {
                reject(output, "接收目录不可用")
                return
            }

            val id = UUID.randomUUID().toString()
            transferId = id
            val destination = Files.uniqueFile(targetDir, name)
            target = destination
            val partial = File(targetDir, ".$id.part")
            temp = partial

            sockets[id] = socket
            listener(
                TransferEvent.Started(
                    TransferItem(
                        id = id,
                        direction = Direction.INCOMING,
                        fileName = name,
                        peerName = from,
                        totalBytes = size,
                        bytes = 0,
                        speedBps = 0
                    )
                )
            )

            output.write(Protocol.acceptMessage().toByteArray(Charsets.UTF_8))
            output.flush()
            socket.soTimeout = 0

            var received = 0L
            var lastTick = 0L
            FileOutputStream(partial).use { fileOut ->
                val buffer = ByteArray(64 * 1024)
                while (received < size) {
                    val want = minOf(buffer.size.toLong(), size - received).toInt()
                    val read = input.read(buffer, 0, want)
                    if (read < 0) throw IOException("连接中断")
                    fileOut.write(buffer, 0, read)
                    received += read
                    val now = System.currentTimeMillis()
                    if (now - lastTick >= 150) {
                        listener(TransferEvent.Progress(id, received))
                        lastTick = now
                    }
                }
                fileOut.fd.sync()
            }

            if (!partial.renameTo(destination)) {
                partial.copyTo(destination, overwrite = true)
                if (!partial.delete()) partial.deleteOnExit()
            }
            temp = null
            completed = true
            output.write(Protocol.doneMessage().toByteArray(Charsets.UTF_8))
            output.flush()

            listener(TransferEvent.Progress(id, size))
            listener(TransferEvent.Finished(id, destination))
        } catch (e: Exception) {
            if (!completed) {
                temp?.delete()
                target?.delete()
            }
            transferId?.let { id ->
                listener(
                    TransferEvent.Failed(
                        id,
                        if (e is IOException) e.message ?: "接收失败" else "接收失败"
                    )
                )
            }
        } finally {
            transferId?.let { sockets.remove(it) }
            runCatching { socket.close() }
        }
    }

    private fun registerHello(socket: Socket, json: JSONObject) {
        val id = json.optString("id")
        if (id.isBlank()) return
        val host = socket.inetAddress?.hostAddress ?: return
        if (host.contains(':')) return
        val port = json.optInt("port", Protocol.TRANSFER_PORT)
            .takeIf { it in 1..65535 } ?: Protocol.TRANSFER_PORT
        onHello(
            Peer(
                id = id,
                name = json.optString("name").ifBlank { "LAN Drop 设备" },
                model = json.optString("model"),
                host = host,
                port = port,
                lastSeen = System.currentTimeMillis()
            )
        )
    }

    private fun reject(output: BufferedOutputStream, reason: String) {
        runCatching {
            output.write(Protocol.rejectMessage(reason).toByteArray(Charsets.UTF_8))
            output.flush()
        }
    }
}