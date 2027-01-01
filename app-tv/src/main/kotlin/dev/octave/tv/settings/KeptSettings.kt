package dev.octave.tv.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.octave.playback.PictureLimit
import dev.octave.player.DECODED_UNLESS_CHOSEN
import dev.octave.player.SoundFormat
import dev.octave.tv.grid.Collection
import dev.octave.tv.grid.Sort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import java.io.IOException
import kotlin.coroutines.CoroutineContext

// The skip steps a viewer can choose, in seconds; 10 until changed.
internal val SKIP_STEPS = listOf(5, 10, 30)
private const val DEFAULT_SKIP_STEP = 10
private const val DEFAULT_MATCH_FRAME_RATE = true

// What this TV keeps of the viewer's choices: the playback settings, each grid's order, the sign-in and the profile
// Octave opens straight to, and the profile used last, each by its fingerprint only. `matchFrameRate` lets the TV
// change its display mode for a film; on until turned off. `soundChosen`: the viewer chooses which sound formats go to
// the sound system as they are, rather than the TV's own settings deciding; `soundOff` holds the formats they turned
// off, which stay kept while the TV decides. `pictureLimit`: the largest picture Play asks for, for a slow connection;
// none until chosen.
internal data class KeptChoices(
    val skipStep: Int = DEFAULT_SKIP_STEP,
    val matchFrameRate: Boolean = DEFAULT_MATCH_FRAME_RATE,
    val filmsSort: Sort = Sort.TitleAscending,
    val showsSort: Sort = Sort.TitleAscending,
    val straightTo: String? = null,
    val straightToProfile: String? = null,
    val lastProfile: String? = null,
    val soundChosen: Boolean = false,
    val soundOff: Set<SoundFormat> = emptySet(),
    val pictureLimit: PictureLimit? = null,
) {
    val skipMs: Long get() = skipStep * 1000L

    // The formats the player decodes instead of sending them as they are.
    val soundNotSent: Set<SoundFormat> get() = if (soundChosen) soundOff else DECODED_UNLESS_CHOSEN

    fun sortOf(collection: Collection): Sort = when (collection) {
        Collection.Films -> filmsSort
        Collection.Shows -> showsSort
    }
}

private val SKIP_STEP = intPreferencesKey("skipStep")
private val MATCH_FRAME_RATE = booleanPreferencesKey("matchFrameRate")
private val FILMS_SORT = stringPreferencesKey("filmsSort")
private val SHOWS_SORT = stringPreferencesKey("showsSort")
private val STRAIGHT_TO = stringPreferencesKey("straightTo")
private val STRAIGHT_TO_PROFILE = stringPreferencesKey("straightToProfile")
private val LAST_PROFILE = stringPreferencesKey("lastProfile")
private val SOUND_CHOSEN = booleanPreferencesKey("soundChosen")
private val SOUND_OFF = stringSetPreferencesKey("soundOff")
private val PICTURE_LIMIT = stringPreferencesKey("pictureLimit")

// A fingerprint is a SHA-256 in hexadecimal; anything else stored there opens nothing.
private val FINGERPRINT = Regex("^[0-9a-f]{64}$")

private fun sortKey(collection: Collection) = when (collection) {
    Collection.Films -> FILMS_SORT
    Collection.Shows -> SHOWS_SORT
}

// Reads and writes the kept choices. Only the fixed keys and values are ever read or stored. The file keeps its first
// name, "playback", so a TV updated from an older Octave keeps its skip step.
internal class KeptSettings(private val store: DataStore<Preferences>) {
    // A stored value outside the fixed set, or a file that can't be read, reads as the default.
    val choices: Flow<KeptChoices> = store.data
        .map { stored ->
            KeptChoices(
                skipStep = stored[SKIP_STEP]?.takeIf { it in SKIP_STEPS } ?: DEFAULT_SKIP_STEP,
                matchFrameRate = stored[MATCH_FRAME_RATE] ?: DEFAULT_MATCH_FRAME_RATE,
                filmsSort = sortOr(stored[FILMS_SORT]),
                showsSort = sortOr(stored[SHOWS_SORT]),
                straightTo = stored[STRAIGHT_TO]?.takeIf { FINGERPRINT.matches(it) },
                straightToProfile = stored[STRAIGHT_TO_PROFILE]?.takeIf { FINGERPRINT.matches(it) },
                lastProfile = stored[LAST_PROFILE]?.takeIf { FINGERPRINT.matches(it) },
                soundChosen = stored[SOUND_CHOSEN] ?: false,
                soundOff = soundOffOf(stored[SOUND_OFF]),
                pictureLimit = PictureLimit.entries.firstOrNull { it.name == stored[PICTURE_LIMIT] },
            )
        }
        .catch { problem ->
            if (problem !is IOException) throw problem
            emit(KeptChoices())
        }

    // Each answers whether the choice was kept; one that wasn't leaves the old value showing.
    suspend fun toggleMatchFrameRate(): Boolean = save { it[MATCH_FRAME_RATE] = !(it[MATCH_FRAME_RATE] ?: DEFAULT_MATCH_FRAME_RATE) }

    suspend fun chooseSkipStep(seconds: Int): Boolean {
        if (seconds !in SKIP_STEPS) return false
        return save { it[SKIP_STEP] = seconds }
    }

    suspend fun chooseSound(chosen: Boolean): Boolean = save { it[SOUND_CHOSEN] = chosen }

    // A format is on until turned off; turning it off or on again keeps the rest as they are.
    suspend fun toggleSoundFormat(format: SoundFormat): Boolean = save { kept ->
        val off = soundOffOf(kept[SOUND_OFF])
        val next = if (format in off) off - format else off + format
        kept[SOUND_OFF] = next.mapTo(mutableSetOf()) { it.name }
    }

    suspend fun choosePictureLimit(limit: PictureLimit?): Boolean = save { kept ->
        if (limit == null) kept.remove(PICTURE_LIMIT) else kept[PICTURE_LIMIT] = limit.name
    }

    // For the reporting thread, which asks as each Play is sent; never for the main thread.
    fun pictureLimitNow(): PictureLimit? = runBlocking { choices.first().pictureLimit }

    suspend fun keepSort(collection: Collection, sort: Sort): Boolean = save { it[sortKey(collection)] = sort.name }

    // Octave opens straight to the profile with this fingerprint, of the sign-in with its own.
    suspend fun openStraightTo(signIn: String, profile: String): Boolean = save { kept ->
        kept[STRAIGHT_TO] = signIn
        kept[STRAIGHT_TO_PROFILE] = profile
    }

    // Octave asks who's watching each time it opens.
    suspend fun askWhosWatching(): Boolean = save { kept ->
        kept.remove(STRAIGHT_TO)
        kept.remove(STRAIGHT_TO_PROFILE)
    }

    // Who's watching? focuses this profile the next time it opens.
    suspend fun rememberLastProfile(fingerprint: String): Boolean = save { it[LAST_PROFILE] = fingerprint }

    private suspend fun save(change: (MutablePreferences) -> Unit): Boolean =
        try {
            store.edit(change)
            true
        } catch (_: IOException) {
            false
        }

    companion object {
        // One store per file: DataStore refuses two open on the same file. Keyed by the file, so each test's own
        // folder gets its own.
        private val stores = mutableMapOf<String, KeptSettings>()

        // Where the settings are read and written: off the main thread. Tests keep them in step with the screen.
        internal var storeContext: CoroutineContext = Dispatchers.IO

        fun of(context: Context): KeptSettings = synchronized(stores) {
            val file = context.applicationContext.preferencesDataStoreFile("playback")
            stores.getOrPut(file.absolutePath) {
                // A file that can't be read as settings is replaced by the defaults, rather than failing every read.
                val corrupt = ReplaceFileCorruptionHandler { emptyPreferences() }
                val scope = CoroutineScope(storeContext + SupervisorJob())
                KeptSettings(PreferenceDataStoreFactory.create(corrupt, scope = scope, produceFile = { file }))
            }
        }
    }
}

// Only the formats the design lists count; any other name stored is ignored.
private fun soundOffOf(names: Set<String>?): Set<SoundFormat> = SoundFormat.entries.filterTo(mutableSetOf()) { it.name in names.orEmpty() }

private fun sortOr(name: String?): Sort = Sort.entries.firstOrNull { it.name == name } ?: Sort.TitleAscending
