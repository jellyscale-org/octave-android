package dev.octave.tv.accounts

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.octave.tv.shownPlainly
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

// One profile remembered for Who's watching? only: its id and name as last answered by the server.
internal data class RememberedProfile(val id: String, val name: String)

// One account's remembered profiles (in order) and account label name.
internal data class RememberedAccount(
    val accountName: String?,
    val profiles: List<RememberedProfile>,
)

// Keeps each account's profiles by account fingerprint on this TV only (never in a backup), forgotten at sign-out.
internal interface RememberedProfilesStore {
    suspend fun readAll(): Map<String, RememberedAccount>

    suspend fun save(fingerprint: String, account: RememberedAccount)

    suspend fun forget(fingerprint: String)

    suspend fun keepOnly(fingerprints: Set<String>)
}

private const val FILE_NAME = "remembered_profiles.preferences_pb"
private const val FIELD_NAME = "name"
private const val FIELD_PROFILES = "profiles"
private const val FIELD_ID = "id"
private val FINGERPRINT = Regex("^[0-9a-f]{64}$")

// Stored in noBackupFilesDir (in addition to the app's global backup exclusions) so names never leave the TV.
internal class RememberedProfiles(private val store: DataStore<Preferences>) : RememberedProfilesStore {
    override suspend fun readAll(): Map<String, RememberedAccount> {
        val stored = try {
            store.data.first()
        } catch (_: IOException) {
            return emptyMap()
        }
        return stored.asMap().entries.mapNotNull { (key, value) ->
            val fingerprint = key.name.takeIf { FINGERPRINT.matches(it) } ?: return@mapNotNull null
            val json = value as? String ?: return@mapNotNull null
            val account = decodeRememberedAccount(json) ?: return@mapNotNull null
            fingerprint to account
        }.toMap()
    }

    override suspend fun save(fingerprint: String, account: RememberedAccount) {
        if (!FINGERPRINT.matches(fingerprint) || account.profiles.isEmpty()) return
        edit { prefs ->
            prefs[stringPreferencesKey(fingerprint)] = encodeRememberedAccount(account)
        }
    }

    override suspend fun forget(fingerprint: String) {
        if (!FINGERPRINT.matches(fingerprint)) return
        edit { prefs -> prefs.remove(stringPreferencesKey(fingerprint)) }
    }

    override suspend fun keepOnly(fingerprints: Set<String>) {
        edit { prefs ->
            val stale = prefs.asMap().keys.filter { it.name !in fingerprints }
            stale.forEach { prefs.remove(it) }
        }
    }

    // DataStore makes each change on its caller's thread: one from the main thread would hold up every later one.
    private suspend fun edit(change: (MutablePreferences) -> Unit) {
        try {
            withContext(Dispatchers.IO) { store.edit(change) }
        } catch (_: IOException) {
            // Best-effort cache: Who's watching? still refreshes from the server.
        }
    }

    companion object {
        private val stores = mutableMapOf<String, RememberedProfiles>()

        fun of(context: Context): RememberedProfiles = synchronized(stores) {
            val file = File(context.applicationContext.noBackupFilesDir, FILE_NAME)
            stores.getOrPut(file.absolutePath) {
                val corrupt = ReplaceFileCorruptionHandler { emptyPreferences() }
                val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
                RememberedProfiles(PreferenceDataStoreFactory.create(corrupt, scope = scope, produceFile = { file }))
            }
        }
    }
}

private fun encodeRememberedAccount(account: RememberedAccount): String {
    val profiles = JSONArray()
    account.profiles.forEach { profile ->
        profiles.put(
            JSONObject()
                .put(FIELD_ID, profile.id)
                .put(FIELD_NAME, shownPlainly(profile.name)),
        )
    }
    return JSONObject()
        .put(FIELD_NAME, account.accountName?.let(::shownPlainly))
        .put(FIELD_PROFILES, profiles)
        .toString()
}

private fun decodeRememberedAccount(raw: String): RememberedAccount? = runCatching {
    val obj = JSONObject(raw)
    val array = obj.optJSONArray(FIELD_PROFILES) ?: return null
    val seen = mutableSetOf<String>()
    val profiles = buildList {
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val id = item.optString(FIELD_ID).takeIf { it.isNotEmpty() } ?: continue
            if (!seen.add(id)) continue
            add(RememberedProfile(id, shownPlainly(item.optString(FIELD_NAME))))
        }
    }
    if (profiles.isEmpty()) return null
    val accountName = obj.optString(FIELD_NAME).takeUnless { obj.isNull(FIELD_NAME) }
        ?.let(::shownPlainly)
        ?.takeIf { it.isNotEmpty() }
    RememberedAccount(accountName, profiles)
}.getOrNull()
