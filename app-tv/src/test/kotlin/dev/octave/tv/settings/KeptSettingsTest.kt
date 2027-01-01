package dev.octave.tv.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.octave.playback.PictureLimit
import dev.octave.player.DECODED_UNLESS_CHOSEN
import dev.octave.player.SoundFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// The sign-in and the profile Octave opens straight to are kept as fingerprints; anything else kept there opens
// nothing, so Octave asks who's watching.
class KeptSettingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val store by lazy {
        PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("playback.preferences_pb") }
    }
    private val kept by lazy { KeptSettings(store) }

    @After
    fun stop() = scope.cancel()

    @Test
    fun onlyFingerprintsOpenStraightToAProfile() = runBlocking {
        val fingerprint = "0123456789abcdef".repeat(4)
        val profile = fingerprint.reversed()
        kept.openStraightTo(fingerprint, profile)
        assertEquals(fingerprint, kept.choices.first().straightTo)
        assertEquals(profile, kept.choices.first().straightToProfile)

        listOf("not a fingerprint", fingerprint.uppercase(), fingerprint.dropLast(1)).forEach { garbled ->
            kept.openStraightTo(garbled, garbled)
            assertNull(garbled, kept.choices.first().straightTo)
            assertNull(garbled, kept.choices.first().straightToProfile)
        }

        kept.openStraightTo(fingerprint, profile)
        kept.askWhosWatching()
        assertNull(kept.choices.first().straightTo)
        assertNull(kept.choices.first().straightToProfile)
    }

    @Test
    fun matchFrameRateIsOnUntilTurnedOffAndASavedOffStaysOff() = runBlocking {
        assertTrue(kept.choices.first().matchFrameRate)

        store.edit { it[booleanPreferencesKey("matchFrameRate")] = false }
        assertFalse(kept.choices.first().matchFrameRate)
    }

    @Test
    fun thePictureLimitIsKeptUntilChangedAndAValueNotKnownIsNoLimit() = runBlocking {
        assertNull(kept.choices.first().pictureLimit)

        kept.choosePictureLimit(PictureLimit.UpTo720)
        assertEquals(PictureLimit.UpTo720, kept.choices.first().pictureLimit)

        kept.choosePictureLimit(null)
        assertNull(kept.choices.first().pictureLimit)

        store.edit { it[stringPreferencesKey("pictureLimit")] = "UpTo480" }
        assertNull(kept.choices.first().pictureLimit)
    }

    // The TV's own settings decide until the viewer chooses; the formats they turned off are kept while it does, and
    // apply again when they choose again.
    @Test
    fun turnedOffSoundFormatsAreKeptWhileTheTvDecidesAndApplyWhenChosenAgain() = runBlocking {
        assertEquals(DECODED_UNLESS_CHOSEN, kept.choices.first().soundNotSent)

        kept.toggleSoundFormat(SoundFormat.DOLBY_TRUEHD)
        kept.chooseSound(true)
        assertEquals(setOf(SoundFormat.DOLBY_TRUEHD), kept.choices.first().soundNotSent)

        kept.chooseSound(false)
        assertEquals(DECODED_UNLESS_CHOSEN, kept.choices.first().soundNotSent)
        kept.chooseSound(true)
        assertEquals(setOf(SoundFormat.DOLBY_TRUEHD), kept.choices.first().soundNotSent)

        kept.toggleSoundFormat(SoundFormat.DOLBY_TRUEHD)
        assertEquals(emptySet<SoundFormat>(), kept.choices.first().soundNotSent)
    }
}
