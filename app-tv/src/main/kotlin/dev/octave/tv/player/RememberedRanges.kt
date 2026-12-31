package dev.octave.tv.player

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import java.io.File
import java.io.IOException
import java.security.MessageDigest

private const val FILE_NAME = "remembered_ranges.preferences_pb"
private const val MAX_ENTRIES = 200

// Remembers whether a title on a server last showed or played in SDR, so resuming it from Home can show the O at once
// on an HDR TV instead of waiting on black for Play to answer. Stored in noBackupFilesDir under a SHA-256 hash of the
// server origin and title id (no server address or title name on disk). Unknown titles are never assumed to be SDR.
internal class RememberedRanges(
    private val store: DataStore<Preferences>,
    private val scope: CoroutineScope,
) {
    @Volatile
    private var known: Map<String, Boolean> = emptyMap()

    @Volatile
    private var loaded = false

    fun loadAsync() {
        if (loaded) return
        scope.launch { load() }
    }

    suspend fun load() {
        val stored = try {
            store.data.first()
        } catch (_: IOException) {
            return
        }
        val entries = linkedMapOf<String, Boolean>()
        stored.asMap().forEach { (key, value) ->
            if (value is Boolean) entries[key.name] = value
        }
        // Keep values learned in memory before the disk read finished.
        synchronized(this) {
            known.forEach { (key, value) -> entries[key] = value }
            known = trim(entries)
            loaded = true
        }
    }

    // True only when this title is remembered as SDR; false when unknown or remembered as HDR.
    fun isSdr(serverUrl: HttpUrl?, titleId: String?): Boolean {
        if (serverUrl == null || titleId.isNullOrEmpty()) return false
        return known[rangeKey(serverUrl, titleId)] == true
    }

    fun remember(serverUrl: HttpUrl?, titleId: String?, inSdr: Boolean) {
        if (serverUrl == null || titleId.isNullOrEmpty()) return
        val key = rangeKey(serverUrl, titleId)
        val updated = synchronized(this) {
            if (known[key] == inSdr) return
            val next = LinkedHashMap(known)
            next.remove(key)
            next[key] = inSdr
            trim(next).also { known = it }
        }
        scope.launch { persist(updated) }
    }

    fun clear() {
        synchronized(this) {
            known = emptyMap()
            loaded = true
        }
        scope.launch {
            try {
                store.edit { it.clear() }
            } catch (_: IOException) {
                // Best-effort cache.
            }
        }
    }

    private suspend fun persist(snapshot: Map<String, Boolean>) {
        try {
            store.edit { prefs ->
                prefs.clear()
                snapshot.forEach { (key, value) -> prefs[booleanPreferencesKey(key)] = value }
            }
        } catch (_: IOException) {
            // Best-effort cache: Play still answers with the real range.
        }
    }

    private fun trim(entries: LinkedHashMap<String, Boolean>): Map<String, Boolean> {
        while (entries.size > MAX_ENTRIES) {
            val oldest = entries.keys.first()
            entries.remove(oldest)
        }
        return entries.toMap()
    }

    companion object {
        private val stores = mutableMapOf<String, RememberedRanges>()

        fun of(context: Context): RememberedRanges = synchronized(stores) {
            val file = File(context.applicationContext.noBackupFilesDir, FILE_NAME)
            stores.getOrPut(file.absolutePath) {
                val corrupt = ReplaceFileCorruptionHandler { emptyPreferences() }
                val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
                RememberedRanges(PreferenceDataStoreFactory.create(corrupt, scope = scope, produceFile = { file }), scope)
                    .also { it.loadAsync() }
            }
        }
    }
}

private fun rangeKey(serverUrl: HttpUrl, titleId: String): String {
    val origin = "${serverUrl.scheme}://${serverUrl.host}:${serverUrl.port}"
    val digest = MessageDigest.getInstance("SHA-256").digest("$origin\n$titleId".toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}
