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
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import kotlin.coroutines.CoroutineContext

// The skip steps a viewer can choose, in seconds; 10 until changed.
internal val SKIP_STEPS = listOf(5, 10, 30)
private const val DEFAULT_SKIP_STEP = 10

// The playback settings, kept on this device. `matchFrameRate` lets the TV change its display mode for a film.
internal data class PlaybackChoices(
    val autoplay: Boolean = true,
    val skipStep: Int = DEFAULT_SKIP_STEP,
    val matchFrameRate: Boolean = false,
) {
    val skipMs: Long get() = skipStep * 1000L
}

private val AUTOPLAY = booleanPreferencesKey("autoplay")
private val SKIP_STEP = intPreferencesKey("skipStep")
private val MATCH_FRAME_RATE = booleanPreferencesKey("matchFrameRate")

// Reads and writes the playback settings. Only the fixed keys and values are ever read or stored.
internal class PlaybackSettings(private val store: DataStore<Preferences>) {
    // A stored value outside the fixed set, or a file that can't be read, reads as the default.
    val choices: Flow<PlaybackChoices> = store.data
        .map { stored ->
            val step = stored[SKIP_STEP]?.takeIf { it in SKIP_STEPS } ?: DEFAULT_SKIP_STEP
            PlaybackChoices(autoplay = stored[AUTOPLAY] ?: true, skipStep = step, matchFrameRate = stored[MATCH_FRAME_RATE] ?: false)
        }
        .catch { problem ->
            if (problem !is IOException) throw problem
            emit(PlaybackChoices())
        }

    // Each answers whether the choice was kept; one that wasn't leaves the old value showing.
    suspend fun toggleAutoplay(): Boolean = save { it[AUTOPLAY] = !(it[AUTOPLAY] ?: true) }

    suspend fun toggleMatchFrameRate(): Boolean = save { it[MATCH_FRAME_RATE] = !(it[MATCH_FRAME_RATE] ?: false) }

    suspend fun chooseSkipStep(seconds: Int): Boolean {
        if (seconds !in SKIP_STEPS) return false
        return save { it[SKIP_STEP] = seconds }
    }

    // "Autoplay next episode" is the person's own, so signing them out returns it to the default; the skip step and
    // Match frame rate are the TV's.
    suspend fun forgetPersonChoices(): Boolean = save { it.remove(AUTOPLAY) }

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
        private val stores = mutableMapOf<String, PlaybackSettings>()

        // Where the settings are read and written: off the main thread. Tests keep them in step with the screen.
        internal var storeContext: CoroutineContext = Dispatchers.IO

        fun of(context: Context): PlaybackSettings = synchronized(stores) {
            val file = context.applicationContext.preferencesDataStoreFile("playback")
            stores.getOrPut(file.absolutePath) {
                // A file that can't be read as settings is replaced by the defaults, rather than failing every read.
                val corrupt = ReplaceFileCorruptionHandler { emptyPreferences() }
                val scope = CoroutineScope(storeContext + SupervisorJob())
                PlaybackSettings(PreferenceDataStoreFactory.create(corrupt, scope = scope, produceFile = { file }))
            }
        }
    }
}
