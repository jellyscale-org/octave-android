package dev.octave.tv.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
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
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

// The sign-in Octave opens straight to is kept as a fingerprint; anything else kept there opens nothing, so Octave asks
// which account.
class KeptSettingsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val kept by lazy {
        KeptSettings(PreferenceDataStoreFactory.create(scope = scope) { folder.root.resolve("playback.preferences_pb") })
    }

    @After
    fun stop() = scope.cancel()

    @Test
    fun onlyAFingerprintOpensStraightToASignIn() = runBlocking {
        val fingerprint = "0123456789abcdef".repeat(4)
        kept.openStraightTo(fingerprint)
        assertEquals(fingerprint, kept.choices.first().straightTo)

        listOf("not a fingerprint", fingerprint.uppercase(), fingerprint.dropLast(1)).forEach { garbled ->
            kept.openStraightTo(garbled)
            assertNull(garbled, kept.choices.first().straightTo)
        }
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
