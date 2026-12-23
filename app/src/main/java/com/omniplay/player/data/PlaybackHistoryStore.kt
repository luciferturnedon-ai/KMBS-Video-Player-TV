package com.omniplay.player.data

import android.content.Context
import com.omniplay.player.model.HistoryEntry
import com.omniplay.player.model.MediaItem
import com.omniplay.player.model.MediaKind
import org.json.JSONArray
import org.json.JSONObject

class PlaybackHistoryStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadHistory(): List<HistoryEntry> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        HistoryEntry(
                            uriString = obj.getString("uri"),
                            title = obj.optString("title", "Media"),
                            kind = runCatching {
                                MediaKind.valueOf(obj.optString("kind", "VIDEO"))
                            }.getOrDefault(MediaKind.VIDEO),
                            positionMs = obj.optLong("pos", 0L),
                            durationMs = obj.optLong("dur", 0L),
                            lastPlayedMs = obj.optLong("ts", 0L),
                            extension = obj.optString("ext", "")
                        )
                    )
                }
            }.sortedByDescending { it.lastPlayedMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun getPosition(uriString: String): Long {
        val entry = loadHistory().firstOrNull { it.uriString == uriString } ?: return 0L
        // If within 5 seconds of the end, start from beginning on next play
        if (entry.durationMs > 15_000L && entry.positionMs >= entry.durationMs - 5_000L) {
            return 0L
        }
        return entry.positionMs.coerceAtLeast(0L)
    }

    fun saveProgress(item: MediaItem, positionMs: Long, durationMs: Long) {
        val current = loadHistory().toMutableList()
        current.removeAll { it.uriString == item.uriString }
        val entry = HistoryEntry(
            uriString = item.uriString,
            title = item.title,
            kind = item.kind,
            positionMs = positionMs.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            lastPlayedMs = System.currentTimeMillis(),
            extension = item.extension
        )
        current.add(0, entry)
        persist(current.take(MAX_ENTRIES))
    }

    fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    fun removeEntry(uriString: String) {
        val updated = loadHistory().filterNot { it.uriString == uriString }
        persist(updated)
    }

    private fun persist(entries: List<HistoryEntry>) {
        val array = JSONArray()
        for (e in entries) {
            val obj = JSONObject().apply {
                put("uri", e.uriString)
                put("title", e.title)
                put("kind", e.kind.name)
                put("pos", e.positionMs)
                put("dur", e.durationMs)
                put("ts", e.lastPlayedMs)
                put("ext", e.extension)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_HISTORY, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "omniplay_history"
        private const val KEY_HISTORY = "entries_json"
        private const val MAX_ENTRIES = 50
    }
}
