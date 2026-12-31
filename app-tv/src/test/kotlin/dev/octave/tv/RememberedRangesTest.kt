package dev.octave.tv

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.octave.tv.home.leadPlayAsk
import dev.octave.tv.player.RememberedRanges
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class RememberedRangesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val serverA = "https://server-a.example".toHttpUrl()
    private val serverB = "https://server-b.example".toHttpUrl()

    private fun storeIn(scope: CoroutineScope, name: String = "ranges.preferences_pb"): RememberedRanges {
        val file = temp.root.resolve(name)
        val dataStore = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        return RememberedRanges(dataStore, scope)
    }

    @Test
    fun unknownTitleIsNeverGuessedAsSdr() = runTest(StandardTestDispatcher()) {
        val ranges = storeIn(backgroundScope)
        ranges.load()

        assertFalse(ranges.isSdr(serverA, "film-1"))
    }

    @Test
    fun remembersPersistsAndUpdatesRangeWithoutWritingAddressesOrIds() = runTest(StandardTestDispatcher()) {
        val dispatcher = coroutineContext[kotlin.coroutines.ContinuationInterceptor]!!
        val firstJob = SupervisorJob()
        val firstScope = CoroutineScope(dispatcher + firstJob)
        val ranges = storeIn(firstScope)
        ranges.load()

        ranges.remember(serverA, "secret-film-id", inSdr = true)
        advanceUntilIdle()
        assertTrue(ranges.isSdr(serverA, "secret-film-id"))
        assertFalse(ranges.isSdr(serverB, "secret-film-id"))
        firstJob.cancelAndJoin()
        advanceUntilIdle()

        val reloaded = storeIn(backgroundScope)
        reloaded.load()
        assertTrue(reloaded.isSdr(serverA, "secret-film-id"))

        val raw = temp.root.resolve("ranges.preferences_pb").readText(Charsets.ISO_8859_1)
        assertFalse(raw.contains("server-a.example"))
        assertFalse(raw.contains("secret-film-id"))

        reloaded.remember(serverA, "secret-film-id", inSdr = false)
        advanceUntilIdle()
        assertFalse(reloaded.isSdr(serverA, "secret-film-id"))
    }

    @Test
    fun leadPlayAskKeepsKnownSdrWhenResuming() {
        val sdrLead = SampleCard(
            title = "Quiet Film",
            kind = SampleKind.Film(year = 2021, minutes = 95, inSdr = true),
            note = null,
            progress = SampleProgress(watched = 0.4f, minutesLeft = 57),
            id = "film-1",
        )
        val unknownLead = sdrLead.copy(kind = SampleKind.Film(year = 2021, minutes = 95, inSdr = false))

        assertTrue(leadPlayAsk(sdrLead)!!.listedSdr)
        assertFalse(leadPlayAsk(unknownLead)!!.listedSdr)
    }
}
