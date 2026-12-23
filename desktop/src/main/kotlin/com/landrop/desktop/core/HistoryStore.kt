package com.landrop.desktop.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** JSON-on-disk history; the file is small and non-critical. */
object HistoryStore {

    private const val LIMIT = 500
    private const val RETAIN_MS = 7L * 24 * 60 * 60 * 1000

    fun load(file: File): List<HistoryEntry> {
        if (!file.isFile) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText(Charsets.UTF_8))
            val cutoff = System.currentTimeMillis() - RETAIN_MS
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val name = obj.optString("fileName")
                    if (name.isBlank()) continue
                    val timestamp = obj.optLong("timestamp")
                    if (timestamp < cutoff) continue
                    add(
                        HistoryEntry(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            fileName = name,
                            sizeBytes = obj.optLong("size"),
                            direction = runCatching {
                                Direction.valueOf(obj.optString("direction"))
                            }.getOrDefault(Direction.INCOMING),
                            peerName = obj.optString("peerName"),
                            timestamp = timestamp,
                            path = obj.optString("path").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(file: File, entries: List<HistoryEntry>) {
        val array = JSONArray()
        entries.take(LIMIT).forEach { entry ->
            array.put(JSONObject().apply {
                put("id", entry.id)
                put("fileName", entry.fileName)
                put("size", entry.sizeBytes)
                put("direction", entry.direction.name)
                put("peerName", entry.peerName)
                put("timestamp", entry.timestamp)
                entry.path?.let { put("path", it) }
            })
        }
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, file.name + ".tmp")
            temp.writeText(array.toString(), Charsets.UTF_8)
            try {
                java.nio.file.Files.move(
                    temp.toPath(),
                    file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: Exception) {
                java.nio.file.Files.move(
                    temp.toPath(),
                    file.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING
                )
            }
        }
    }
}