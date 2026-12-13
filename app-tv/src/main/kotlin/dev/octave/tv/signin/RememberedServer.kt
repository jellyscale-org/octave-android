package dev.octave.tv.signin

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import dev.octave.session.ServerAddress
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

private val ADDRESS = stringPreferencesKey("address")

// The address of the server this TV last signed in to, kept on this device. It is not a secret; the sign-in is never
// kept here.
internal class RememberedServer(private val store: DataStore<Preferences>) {
    // Null when none is kept, or the file can't be read.
    suspend fun read(): String? = try {
        store.data.first()[ADDRESS]
    } catch (_: IOException) {
        null
    }

    // A sign-in that can't keep its address still signed in, whatever the store throws; only the next start forgets
    // the server.
    suspend fun keep(address: ServerAddress) {
        try {
            store.edit { it[ADDRESS] = address.url.toString() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return
        }
    }

    companion object {
        // One store per file: DataStore refuses two open on the same file.
        private val stores = mutableMapOf<String, RememberedServer>()

        // How the store is opened; the tests may open one of their own.
        @Volatile
        var opening: (Context) -> RememberedServer = ::fromFile

        fun of(context: Context): RememberedServer = opening(context)

        private fun fromFile(context: Context): RememberedServer = synchronized(stores) {
            val file = context.applicationContext.preferencesDataStoreFile("sign-in")
            stores.getOrPut(file.absolutePath) {
                val corrupt = ReplaceFileCorruptionHandler { emptyPreferences() }
                RememberedServer(PreferenceDataStoreFactory.create(corruptionHandler = corrupt, produceFile = { file }))
            }
        }
    }
}
