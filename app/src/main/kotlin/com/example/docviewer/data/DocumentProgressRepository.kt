package com.example.docviewer.data

import android.content.Context
import com.example.docviewer.model.DocumentBookmark
import com.example.docviewer.model.SavedPosition
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists per-document last reading positions and in-document bookmarks
 * in SharedPreferences so users can resume where they left off or jump
 * back to bookmarked pages, slides, sections, or spreadsheet rows.
 */
class DocumentProgressRepository(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getLastPosition(uriString: String): SavedPosition? {
        val root = loadObject(KEY_POSITIONS)
        val obj = root.optJSONObject(uriString) ?: return null
        return SavedPosition(
            primaryIndex = obj.optInt("p", 0),
            secondaryIndex = obj.optInt("s", 0),
            label = obj.optString("label", ""),
            updatedAtMillis = obj.optLong("ts", 0L),
        )
    }

    fun saveLastPosition(uriString: String, position: SavedPosition) {
        val root = loadObject(KEY_POSITIONS)
        root.put(
            uriString,
            JSONObject().apply {
                put("p", position.primaryIndex)
                put("s", position.secondaryIndex)
                put("label", position.label)
                put("ts", System.currentTimeMillis())
            },
        )
        // Trim oldest entries if map grows very large
        if (root.length() > MAX_TRACKED_DOCS) {
            val keys = root.keys().asSequence().toList()
            val sorted = keys.sortedBy { root.optJSONObject(it)?.optLong("ts", 0L) ?: 0L }
            sorted.take(root.length() - MAX_TRACKED_DOCS).forEach { root.remove(it) }
        }
        prefs.edit().putString(KEY_POSITIONS, root.toString()).apply()
    }

    fun getBookmarks(uriString: String): List<DocumentBookmark> {
        val root = loadObject(KEY_BOOKMARKS)
        val arr = root.optJSONArray(uriString) ?: return emptyList()
        val list = ArrayList<DocumentBookmark>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            list.add(
                DocumentBookmark(
                    id = obj.optString("id", "$i"),
                    primaryIndex = obj.optInt("p", 0),
                    secondaryIndex = obj.optInt("s", 0),
                    label = obj.optString("label", ""),
                    createdAtMillis = obj.optLong("ts", 0L),
                )
            )
        }
        return list.sortedWith(compareBy<DocumentBookmark> { it.secondaryIndex }.thenBy { it.primaryIndex })
    }

    fun toggleBookmark(
        uriString: String,
        primaryIndex: Int,
        secondaryIndex: Int,
        label: String,
    ): List<DocumentBookmark> {
        val current = getBookmarks(uriString).toMutableList()
        val existing = current.indexOfFirst {
            it.primaryIndex == primaryIndex && it.secondaryIndex == secondaryIndex
        }
        if (existing >= 0) {
            current.removeAt(existing)
        } else {
            current.add(
                DocumentBookmark(
                    id = "${secondaryIndex}_${primaryIndex}_${System.currentTimeMillis()}",
                    primaryIndex = primaryIndex,
                    secondaryIndex = secondaryIndex,
                    label = label,
                    createdAtMillis = System.currentTimeMillis(),
                )
            )
        }
        saveBookmarks(uriString, current)
        return current.sortedWith(compareBy<DocumentBookmark> { it.secondaryIndex }.thenBy { it.primaryIndex })
    }

    fun removeBookmark(uriString: String, bookmarkId: String): List<DocumentBookmark> {
        val updated = getBookmarks(uriString).filterNot { it.id == bookmarkId }
        saveBookmarks(uriString, updated)
        return updated
    }

    private fun saveBookmarks(uriString: String, bookmarks: List<DocumentBookmark>) {
        val root = loadObject(KEY_BOOKMARKS)
        if (bookmarks.isEmpty()) {
            root.remove(uriString)
        } else {
            val arr = JSONArray()
            for (b in bookmarks) {
                arr.put(
                    JSONObject().apply {
                        put("id", b.id)
                        put("p", b.primaryIndex)
                        put("s", b.secondaryIndex)
                        put("label", b.label)
                        put("ts", b.createdAtMillis)
                    }
                )
            }
            root.put(uriString, arr)
        }
        prefs.edit().putString(KEY_BOOKMARKS, root.toString()).apply()
    }

    private fun loadObject(key: String): JSONObject {
        val raw = prefs.getString(key, null) ?: return JSONObject()
        return runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    }

    companion object {
        private const val PREFS_NAME = "doc_viewer_progress_v1"
        private const val KEY_POSITIONS = "last_positions"
        private const val KEY_BOOKMARKS = "doc_bookmarks"
        private const val MAX_TRACKED_DOCS = 60
    }
}
