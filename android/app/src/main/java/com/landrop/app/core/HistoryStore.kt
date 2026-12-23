package com.landrop.app.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Tiny JSON-on-SharedPreferences store; the history is small and non-critical. */
object HistoryStore {

    private const val PREFS = "landrop_history"
    private const val KEY = "entries"
    private const val LIMIT = 500

    fun load(context: Context): List<HistoryEntry> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val name = obj.optString("fileName")
                    if (name.isBlank()) continue
                    add(
                        HistoryEntry(
                            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
                            fileName = name,
                            sizeBytes = obj.optLong("size"),
                            direction = runCatching {
                                Direction.valueOf(obj.optString("direction"))
                            }.getOrDefault(Direction.INCOMING),
                            peerName = obj.optString("peerName"),
                            timestamp = obj.optLong("timestamp"),
                            path = obj.optString("path").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(context: Context, entries: List<HistoryEntry>) {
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
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, array.toString())
            .apply()
    }
}