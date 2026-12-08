package com.genivibe.apps.sandguard.data

import android.content.Context
import android.net.Uri
import com.genivibe.apps.sandguard.core.WgProfileFacts
import com.genivibe.apps.sandguard.core.WgProfileInspector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** A stored WireGuard profile, without its key material. */
data class StoredProfile(
    val id: String,
    val name: String,
    val summary: String,
    val addedAt: Long,
)

/**
 * Keeps imported profiles in app-private storage.
 *
 * Key material never leaves this directory: the UI works with [StoredProfile],
 * and only [configOf] hands the raw text to the tunnel.
 */
class ProfileRepository(private val context: Context) {

    private val directory = File(context.filesDir, "profiles").apply { mkdirs() }
    private val index = File(directory, "index.json")
    private val lock = Any()

    private val _profiles = MutableStateFlow(readIndex())
    val profiles: StateFlow<List<StoredProfile>> = _profiles.asStateFlow()

    fun list(): List<StoredProfile> = _profiles.value

    /**
     * Resolves the profile a session should use: an explicit id or name from the
     * link, otherwise [defaultId], otherwise the only profile there is.
     */
    fun resolve(reference: String?, defaultId: String?): StoredProfile? {
        val all = list()
        if (!reference.isNullOrBlank()) {
            return all.firstOrNull { it.id == reference }
                ?: all.firstOrNull { it.name.equals(reference, ignoreCase = true) }
        }
        return all.firstOrNull { it.id == defaultId } ?: all.singleOrNull() ?: all.firstOrNull()
    }

    fun configOf(profile: StoredProfile): String = configFile(profile.id).readText()

    fun factsOf(profile: StoredProfile): WgProfileFacts? =
        runCatching { WgProfileInspector.inspect(configOf(profile)) }.getOrNull()

    /**
     * Validates and stores a profile. Throws
     * [com.genivibe.apps.sandguard.core.ProfileException] when the text is not a
     * usable wg-quick file, so a bad import fails before it is written.
     */
    fun import(configText: String, suggestedName: String?): StoredProfile = synchronized(lock) {
        val facts = WgProfileInspector.inspect(configText)
        val name = WgProfileInspector.suggestName(
            fileName = suggestedName,
            configText = configText,
            taken = list().map(StoredProfile::name).toSet(),
        )
        val profile = StoredProfile(
            id = UUID.randomUUID().toString(),
            name = name,
            summary = facts.summary(),
            addedAt = System.currentTimeMillis(),
        )
        configFile(profile.id).writeText(configText)
        writeIndex(list() + profile)
        profile
    }

    fun rename(profile: StoredProfile, name: String): Unit = synchronized(lock) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        writeIndex(list().map { if (it.id == profile.id) it.copy(name = trimmed) else it })
    }

    fun delete(profile: StoredProfile): Unit = synchronized(lock) {
        configFile(profile.id).delete()
        writeIndex(list().filterNot { it.id == profile.id })
    }

    /** Reads a `.conf` the user picked from storage, mail, or a share sheet. */
    fun readTextFrom(uri: Uri): String =
        context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            ?: error("cannot read $uri")

    fun displayNameOf(uri: Uri): String? =
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val column = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && cursor.moveToFirst()) cursor.getString(column) else null
        } ?: uri.lastPathSegment

    private fun configFile(id: String) = File(directory, "$id.conf")

    private fun readIndex(): List<StoredProfile> {
        if (!index.exists()) return emptyList()
        return runCatching {
            val array = JSONArray(index.readText())
            (0 until array.length()).map { position ->
                val entry = array.getJSONObject(position)
                StoredProfile(
                    id = entry.getString("id"),
                    name = entry.getString("name"),
                    summary = entry.optString("summary"),
                    addedAt = entry.optLong("addedAt"),
                )
            }.filter { configFile(it.id).exists() }
        }.getOrDefault(emptyList())
    }

    private fun writeIndex(profiles: List<StoredProfile>) {
        val array = JSONArray()
        for (profile in profiles) {
            array.put(
                JSONObject()
                    .put("id", profile.id)
                    .put("name", profile.name)
                    .put("summary", profile.summary)
                    .put("addedAt", profile.addedAt),
            )
        }
        index.writeText(array.toString())
        _profiles.value = profiles
    }
}
