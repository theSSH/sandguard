package com.genivibe.apps.sandguard.data

import android.content.Context
import com.genivibe.apps.sandguard.core.Bookmark
import com.genivibe.apps.sandguard.core.Bookmarks
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Saved pages. Plain app-private storage: a bookmark is not a secret. */
class BookmarkStore(context: Context) {

    private val file = File(context.filesDir, "bookmarks.json")
    private val lock = Any()

    private val _bookmarks = MutableStateFlow(read())
    val bookmarks: StateFlow<List<Bookmark>> = _bookmarks.asStateFlow()

    fun all(): List<Bookmark> = _bookmarks.value

    fun upsert(bookmark: Bookmark): Bookmark = synchronized(lock) {
        val stored = bookmark.copy(
            id = bookmark.id.ifBlank { UUID.randomUUID().toString() },
            url = Bookmarks.normaliseUrl(bookmark.url),
            addedAt = if (bookmark.addedAt > 0) bookmark.addedAt else System.currentTimeMillis(),
        )
        val existing = all().indexOfFirst { it.id == stored.id }
        write(
            if (existing >= 0) {
                all().toMutableList().also { it[existing] = stored }
            } else {
                all() + stored
            },
        )
        stored
    }

    /**
     * Notes that a session opened this page, so the home screen can offer the
     * two most recent. A page that was never bookmarked is not added here: the
     * list is of saved pages, not of history.
     */
    fun markUsed(url: String, now: Long = System.currentTimeMillis()): Unit = synchronized(lock) {
        val normalised = Bookmarks.normaliseUrl(url)
        val existing = all().indexOfFirst { it.url == normalised }
        if (existing < 0) return
        write(all().toMutableList().also { it[existing] = it[existing].copy(lastUsedAt = now) })
    }

    /** The saved page an address belongs to - see [Bookmarks.matching]. */
    fun forUrl(url: String): Bookmark? = Bookmarks.matching(url, all())

    /** The saved pages a session opened most recently, newest first. */
    fun recent(count: Int): List<Bookmark> =
        all().filter { it.lastUsedAt > 0 }.sortedByDescending { it.lastUsedAt }.take(count)

    fun delete(id: String): Unit = synchronized(lock) {
        write(all().filterNot { it.id == id })
    }

    private fun read(): List<Bookmark> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText())
            (0 until array.length()).map { position ->
                val entry = array.getJSONObject(position)
                Bookmark(
                    id = entry.getString("id"),
                    title = entry.optString("title"),
                    url = entry.getString("url"),
                    addedAt = entry.optLong("addedAt"),
                    lastUsedAt = entry.optLong("lastUsedAt"),
                    profileId = entry.optString("profileId").ifBlank { null },
                    clearOnExit = if (entry.has("clearOnExit")) entry.getBoolean("clearOnExit") else null,
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun write(bookmarks: List<Bookmark>) {
        val array = JSONArray()
        for (bookmark in bookmarks) {
            array.put(
                JSONObject()
                    .put("id", bookmark.id)
                    .put("title", bookmark.title)
                    .put("url", bookmark.url)
                    .put("addedAt", bookmark.addedAt)
                    .put("lastUsedAt", bookmark.lastUsedAt)
                    .put("profileId", bookmark.profileId)
                    .put("clearOnExit", bookmark.clearOnExit),
            )
        }
        file.writeText(array.toString())
        _bookmarks.value = bookmarks
    }
}
