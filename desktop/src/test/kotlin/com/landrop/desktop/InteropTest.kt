package com.landrop.desktop

import com.landrop.desktop.core.Files
import com.landrop.desktop.core.Peer
import com.landrop.desktop.core.Protocol
import com.landrop.desktop.core.TransferClient
import com.landrop.desktop.core.TransferEvent
import com.landrop.desktop.core.TransferServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files as NioFiles
import java.util.Collections
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class InteropTest {

    @Test
    fun `client and server exchange a file over the Android wire protocol`() = runBlocking {
        val receiveDir = NioFiles.createTempDirectory("landrop-recv").toFile()
        val sourceDir = NioFiles.createTempDirectory("landrop-src").toFile()
        val events = Collections.synchronizedList(mutableListOf<TransferEvent>())

        val server = TransferServer(
            receiveDir = { receiveDir },
            accepting = { true },
            onHello = {},
            listener = { events += it }
        )
        assertTrue(server.start(), "server should bind 127.0.0.1:${Protocol.TRANSFER_PORT}")

        val client = TransferClient(selfName = { "测试电脑" }, listener = { events += it })
        try {
            val payload = "hello from the desktop".repeat(1000)
            val source = File(sourceDir, "报告 2026.txt").apply {
                writeText(payload, Charsets.UTF_8)
            }
            val peer = Peer(
                id = "mock-phone",
                name = "测试手机",
                model = "vivo",
                host = "127.0.0.1",
                port = Protocol.TRANSFER_PORT,
                lastSeen = System.currentTimeMillis()
            )

            client.send(
                peer,
                TransferClient.OutgoingFile(
                    path = source.absolutePath,
                    name = source.name,
                    size = source.length(),
                    mime = "text/plain"
                )
            )

            withTimeout(10_000) {
                while (events.none { it is TransferEvent.Finished }) delay(25)
            }

            val received = File(receiveDir, "报告 2026.txt")
            assertTrue(received.isFile, "receiver should create the file")
            assertEquals(payload, received.readText(Charsets.UTF_8))
        } finally {
            client.stop()
            server.stop()
        }
    }

    @Test
    fun `server follows the receive directory between transfers`() = runBlocking {
        val dir1 = NioFiles.createTempDirectory("landrop-dir1").toFile()
        val dir2 = NioFiles.createTempDirectory("landrop-dir2").toFile()
        var current = dir1
        val server = TransferServer({ current }, { true }, {}, {})
        assertTrue(server.start())
        val client = TransferClient(selfName = { "测试电脑" }, listener = {})
        try {
            val sourceDir = NioFiles.createTempDirectory("landrop-dir-src").toFile()
            val peer = Peer("p", "手机", "", "127.0.0.1", Protocol.TRANSFER_PORT, System.currentTimeMillis())

            suspend fun send(name: String, expectedDir: File) {
                val source = File(sourceDir, name).apply { writeText(name, Charsets.UTF_8) }
                client.send(
                    peer,
                    TransferClient.OutgoingFile(
                        path = source.absolutePath,
                        name = name,
                        size = source.length(),
                        mime = "text/plain"
                    )
                )
                withTimeout(5_000) {
                    while (!File(expectedDir, name).isFile) delay(25)
                }
            }

            send("first.txt", dir1)
            current = dir2
            send("second.txt", dir2)
            assertTrue(File(dir2, "second.txt").isFile)
        } finally {
            client.stop()
            server.stop()
        }
    }

    @Test
    fun `server speaks the same handshake a phone expects`() {
        val receiveDir = NioFiles.createTempDirectory("landrop-handshake").toFile()
        val events = Collections.synchronizedList(mutableListOf<TransferEvent>())
        val server = TransferServer({ receiveDir }, { true }, {}, { events += it })
        assertTrue(server.start())
        try {
            Socket("127.0.0.1", Protocol.TRANSFER_PORT).use { socket ->
                socket.soTimeout = 5000
                val output = socket.getOutputStream()
                val data = "from phone".toByteArray(Charsets.UTF_8)
                val header = JSONObject()
                    .put("type", "offer")
                    .put("from", "vivo S7")
                    .put("name", "../escape.txt")
                    .put("size", data.size)
                    .put("mime", "text/plain")
                    .toString() + "\n"
                output.write(header.toByteArray(Charsets.UTF_8))
                output.flush()

                val accept = Protocol.readLine(socket.getInputStream())
                assertEquals("accept", JSONObject(accept!!).optString("type"))

                output.write(data)
                output.flush()

                val done = Protocol.readLine(socket.getInputStream())
                assertEquals("done", JSONObject(done!!).optString("type"))
            }

            // Path traversal must be stripped, so the file lands inside receiveDir.
            val received = File(receiveDir, "escape.txt")
            assertTrue(received.isFile)
            assertEquals("from phone", received.readText(Charsets.UTF_8))
        } finally {
            server.stop()
        }
    }

    @Test
    fun `client sends the exact offer a phone's server parses`() = runBlocking {
        val sourceDir = NioFiles.createTempDirectory("landrop-client").toFile()
        val source = File(sourceDir, "photo 原图.jpg").apply {
            writeBytes(ByteArray(300_000) { (it % 251).toByte() })
        }
        val expected = source.readBytes()

        val headerDeferred = CompletableDeferred<JSONObject>()
        val payloadDeferred = CompletableDeferred<ByteArray>()
        val server = ServerSocket(Protocol.TRANSFER_PORT)

        val fakePhone = launch(Dispatchers.IO) {
            server.accept().use { socket ->
                val input = socket.getInputStream()
                val line = Protocol.readLine(input) ?: error("no header")
                val header = JSONObject(line)
                headerDeferred.complete(header)

                val size = header.optLong("size")
                val output = socket.getOutputStream()
                output.write(Protocol.acceptMessage().toByteArray(Charsets.UTF_8))
                output.flush()

                val buffer = ByteArray(size.toInt())
                var read = 0
                while (read < buffer.size) {
                    val n = input.read(buffer, read, buffer.size - read)
                    if (n < 0) error("stream ended early")
                    read += n
                }
                payloadDeferred.complete(buffer)

                output.write(Protocol.doneMessage().toByteArray(Charsets.UTF_8))
                output.flush()
            }
        }

        val events = Collections.synchronizedList(mutableListOf<TransferEvent>())
        val client = TransferClient(selfName = { "测试电脑" }, listener = { events += it })
        try {
            client.send(
                Peer(
                    id = "mock-phone",
                    name = "测试手机",
                    model = "vivo",
                    host = "127.0.0.1",
                    port = Protocol.TRANSFER_PORT,
                    lastSeen = System.currentTimeMillis()
                ),
                TransferClient.OutgoingFile(
                    path = source.absolutePath,
                    name = source.name,
                    size = source.length(),
                    mime = "image/jpeg"
                )
            )

            val header = withTimeout(5000) { headerDeferred.await() }
            assertEquals("offer", header.optString("type"))
            assertEquals("测试电脑", header.optString("from"))
            assertEquals("photo 原图.jpg", header.optString("name"))
            assertEquals(source.length(), header.optLong("size"))
            assertEquals("image/jpeg", header.optString("mime"))

            val received = withTimeout(5000) { payloadDeferred.await() }
            assertTrue(expected.contentEquals(received), "payload must arrive byte-for-byte")

            withTimeout(5000) {
                while (events.none { it is TransferEvent.Finished }) delay(20)
            }
        } finally {
            client.stop()
            server.close()
            fakePhone.cancel()
        }
    }

    @Test
    fun `file names are made safe for Windows`() {
        assertEquals("escape.txt", Files.safeFileName("../escape.txt"))
        assertEquals("a_b_c.txt", Files.safeFileName("a?b:c.txt"))
        assertEquals("_CON.txt", Files.safeFileName("CON.txt"))
        assertEquals("trailing", Files.safeFileName("trailing. "))
        assertEquals("file.txt", Files.safeFileName("file.txt"))
        assertTrue(Files.safeFileName("长".repeat(300) + ".txt").toByteArray().size <= 216)
    }

    @Test
    fun `readLine never consumes bytes after the newline`() {
        val header = "{\"type\":\"offer\"}\nBINARY"
        val input = header.toByteArray(Charsets.UTF_8).inputStream()
        assertEquals("{\"type\":\"offer\"}", Protocol.readLine(input))
        val rest = input.readBytes().toString(Charsets.UTF_8)
        assertEquals("BINARY", rest)
    }
}