package com.example.docviewer.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.example.docviewer.model.DocumentItem
import com.example.docviewer.model.DocumentType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class RecentFilesRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _recentFiles = MutableStateFlow(loadFromPrefs())
    val recentFiles: StateFlow<List<DocumentItem>> = _recentFiles.asStateFlow()

    fun resolveDocumentItem(uri: Uri, takePersistablePermission: Boolean = true): DocumentItem {
        if (takePersistablePermission && uri.scheme == "content") {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            } catch (_: SecurityException) {
                // Provider does not grant persistable permissions; still readable for this session
            }
        }

        var displayName: String? = null
        var sizeBytes = -1L

        if (uri.scheme == "content") {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) displayName = cursor.getString(nameIdx)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            } catch (_: Exception) {
                // Fallback below
            }
        } else if (uri.scheme == "file") {
            val file = uri.path?.let { File(it) }
            if (file != null && file.exists()) {
                displayName = file.name
                sizeBytes = file.length()
            }
        }

        val resolvedName = displayName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "Untitled Document"

        val mimeType = try {
            context.contentResolver.getType(uri)
        } catch (_: Exception) {
            null
        }
        val type = DocumentType.detect(resolvedName, mimeType)

        val existing = _recentFiles.value.firstOrNull { it.uriString == uri.toString() }

        return DocumentItem(
            uriString = uri.toString(),
            displayName = resolvedName,
            type = type,
            sizeBytes = sizeBytes,
            lastOpenedMillis = System.currentTimeMillis(),
            isStarred = existing?.isStarred ?: false,
            tag = existing?.tag.orEmpty(),
        )
    }

    fun recordOpened(item: DocumentItem) {
        val current = _recentFiles.value.toMutableList()
        val existing = current.firstOrNull { it.uriString == item.uriString }
        val existingStarred = existing?.isStarred ?: item.isStarred
        val existingTag = existing?.tag?.ifBlank { item.tag } ?: item.tag
        current.removeAll { it.uriString == item.uriString }
        current.add(
            0,
            item.copy(
                lastOpenedMillis = System.currentTimeMillis(),
                isStarred = existingStarred,
                tag = existingTag,
            ),
        )
        // Always keep all starred documents, plus up to MAX_RECENTS non-starred recent files
        val starred = current.filter { it.isStarred }
        val nonStarred = current.filterNot { it.isStarred }.take(MAX_RECENTS)
        val merged = (starred + nonStarred).sortedByDescending { it.lastOpenedMillis }
        _recentFiles.value = merged
        saveToPrefs(merged)
    }

    fun toggleStar(uriString: String): Boolean {
        var newStarredState = false
        val updated = _recentFiles.value.map { item ->
            if (item.uriString == uriString) {
                newStarredState = !item.isStarred
                item.copy(isStarred = newStarredState)
            } else {
                item
            }
        }
        _recentFiles.value = updated
        saveToPrefs(updated)
        return newStarredState
    }

    fun isStarred(uriString: String): Boolean =
        _recentFiles.value.firstOrNull { it.uriString == uriString }?.isStarred == true

    fun setTag(uriString: String, tag: String) {
        val clean = tag.trim()
        val updated = _recentFiles.value.map { item ->
            if (item.uriString == uriString) item.copy(tag = clean) else item
        }
        _recentFiles.value = updated
        saveToPrefs(updated)
    }

    fun removeRecent(uriString: String) {
        val updated = _recentFiles.value.filterNot { it.uriString == uriString }
        _recentFiles.value = updated
        saveToPrefs(updated)
    }

    fun clearUnstarred() {
        val kept = _recentFiles.value.filter { it.isStarred }
        _recentFiles.value = kept
        saveToPrefs(kept)
    }

    private fun loadFromPrefs(): List<DocumentItem> {
        val raw = prefs.getString(KEY_RECENTS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = ArrayList<DocumentItem>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val typeName = obj.optString("type", DocumentType.UNKNOWN.name)
                val type = runCatching { DocumentType.valueOf(typeName) }.getOrDefault(DocumentType.UNKNOWN)
                list.add(
                    DocumentItem(
                        uriString = obj.getString("uri"),
                        displayName = obj.getString("name"),
                        type = type,
                        sizeBytes = obj.optLong("size", -1L),
                        lastOpenedMillis = obj.optLong("lastOpened", 0L),
                        isStarred = obj.optBoolean("starred", false),
                        tag = obj.optString("tag", ""),
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveToPrefs(items: List<DocumentItem>) {
        val arr = JSONArray()
        for (item in items) {
            arr.put(
                JSONObject().apply {
                    put("uri", item.uriString)
                    put("name", item.displayName)
                    put("type", item.type.name)
                    put("size", item.sizeBytes)
                    put("lastOpened", item.lastOpenedMillis)
                    put("starred", item.isStarred)
                    put("tag", item.tag)
                }
            )
        }
        prefs.edit().putString(KEY_RECENTS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "doc_viewer_recents"
        private const val KEY_RECENTS = "recent_items_v1"
        private const val MAX_RECENTS = 20
    }
}
