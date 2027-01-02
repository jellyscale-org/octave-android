package dev.octave.tv

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.octave.player.SoundFormat
import dev.octave.tv.settings.KeptChoices
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.SettingsReads
import dev.octave.tv.settings.SettingsState
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private val BEFORE = setOf(SoundFormat.DOLBY_DIGITAL)
private val AFTER = setOf(SoundFormat.DOLBY_DIGITAL, SoundFormat.DTS)

// Settings keeps what the TV's sound output takes. Two reads at once, as Octave comes back to the front while the sound
// output changes, must leave what the later one saw.
class SoundReportTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun theLaterReadIsTheOneKeptEvenWhenTheEarlierOneEndsLast() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = KeptSettings(PreferenceDataStoreFactory.create(scope = scope) { folder.newFile("kept.preferences_pb") })
        val firstMayEnd = CountDownLatch(1)
        val reads = mutableListOf<Set<SoundFormat>>(BEFORE, AFTER)
        val state = SettingsState(
            store,
            scope,
            choices = { KeptChoices() },
            account = null,
            reads = SettingsReads(scope),
            viewer = Locale.US,
            readReported = {
                val saw = synchronized(reads) { reads.removeFirst() }
                if (saw == BEFORE) firstMayEnd.await(5, TimeUnit.SECONDS)
                saw
            },
            soundOutputChanges = emptyFlow(),
            openTvSoundSettings = {},
            holdPresses = {},
            onLeft = {},
        )

        val both = listOf(async { state.readReport() }, async { state.readReport() })
        delay(300)
        firstMayEnd.countDown()
        both.awaitAll()

        assertEquals(AFTER, state.reported)
    }
}
