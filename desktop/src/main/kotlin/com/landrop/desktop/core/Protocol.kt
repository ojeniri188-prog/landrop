package com.landrop.desktop.core

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * LAN Drop wire protocol, identical to the Android build.
 *
 * Discovery: UDP broadcast to port 45888, one JSON object per datagram.
 * Transfer:  TCP on port 45889, one file per connection.
 *
 * Sender -> Receiver: a single UTF-8 JSON line (terminated by '\n'), then exactly
 * `size` raw bytes. Receiver -> Sender: a single JSON line ("accept" or "reject"),
 * and a final "done" line after the bytes are committed to disk.
 */
object Protocol {
    const val DISCOVERY_PORT = 45888
    const val TRANSFER_PORT = 45889

    const val DISCOVERY_INTERVAL_MS = 2000L
    const val PEER_TIMEOUT_MS = 15000L

    private const val APP_TAG = "landrop"
    private const val PROTOCOL_VERSION = 1

    fun discoveryPacket(
        id: String,
        name: String,
        model: String,
        port: Int,
        reply: Boolean = false
    ): ByteArray =
        JSONObject().apply {
            put("app", APP_TAG)
            put("v", PROTOCOL_VERSION)
            put("id", id)
            put("name", name)
            put("model", model)
            put("port", port)
            if (reply) put("reply", true)
        }.toString().toByteArray(Charsets.UTF_8)

    fun helloMessage(id: String, name: String, model: String, port: Int): String =
        JSONObject().apply {
            put("type", "hello")
            put("id", id)
            put("name", name)
            put("model", model)
            put("port", port)
        }.toString() + "\n"

    fun helloAckMessage(): String =
        JSONObject().put("type", "hello_ack").toString() + "\n"

    fun parseDiscovery(text: String): JSONObject? = try {
        JSONObject(text).takeIf {
            it.optString("app") == APP_TAG && it.optInt("v", 0) >= 1
        }
    } catch (_: Exception) {
        null
    }

    fun offerHeader(from: String, name: String, size: Long, mime: String?): String =
        JSONObject().apply {
            put("type", "offer")
            put("from", from)
            put("name", name)
            put("size", size)
            put("mime", mime ?: "application/octet-stream")
        }.toString() + "\n"

    fun acceptMessage(): String = JSONObject().put("type", "accept").toString() + "\n"

    fun doneMessage(): String = JSONObject().put("type", "done").toString() + "\n"

    fun rejectMessage(reason: String): String =
        JSONObject().put("type", "reject").put("reason", reason).toString() + "\n"

    /**
     * Reads one newline-terminated line without buffering past the newline.
     * A BufferedReader cannot be used here: it would swallow the first file bytes.
     */
    fun readLine(input: InputStream, limit: Int = 8 * 1024): String? {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (out.size() == 0) null else out.toString("UTF-8")
            if (b == '\n'.code) return out.toString("UTF-8").trimEnd('\r')
            if (out.size() > limit) return null
            out.write(b)
        }
    }
}