package dev.octave.tv

import android.content.res.AssetManager
import dev.octave.catalog.PictureMark
import dev.octave.contract.DeviceStatement
import dev.octave.playback.PictureLimit
import dev.octave.tv.library.Library
import dev.octave.tv.library.ListFilters
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.PictureContext
import dev.octave.tv.library.PictureMarks
import dev.octave.tv.library.Plays
import dev.octave.tv.library.SearchPage
import dev.octave.tv.library.TitleData
import dev.octave.tv.library.nextFilmMarkBatch
import dev.octave.tv.library.pictureMarkIdOf
import dev.octave.tv.pictures.NoPictures
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.sample.SampleTitle
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureMarksStoreTest {
    private class FakeLibrary(
        var context: PictureContext? = PictureContext(DeviceStatement(delivery = listOf("file")), "eng", null),
        var responder: (List<String>, PictureContext) -> Map<String, PictureMark?>? = { ids, _ ->
            ids.associateWith { PictureMark.FourKHdr }
        },
    ) : Library {
        val calls = mutableListOf<List<String>>()
        override val atHand = true
        override val plays = Plays.Nothing
        override fun home(): Loaded<List<SampleRow>> = Loaded.Ready(emptyList())
        override fun films(filters: ListFilters): Loaded<List<SampleTitle>> = Loaded.Ready(emptyList())
        override fun shows(filters: ListFilters): Loaded<List<SampleTitle>> = Loaded.Ready(emptyList())
        override fun title(id: String): Loaded<TitleData> = throw UnsupportedOperationException()
        override fun search(query: String, from: String?): Loaded<SearchPage> = Loaded.Ready(SearchPage(emptyList(), null))
        override fun pictures(assets: AssetManager): PictureSource = NoPictures
        override suspend fun pictureContext(): PictureContext? = context
        override fun unconvertedPictures(titleIds: List<String>, context: PictureContext): Map<String, PictureMark?>? {
            calls.add(titleIds)
            return responder(titleIds, context)
        }
    }

    @Test
    fun cachesAnsweredAndEmptyTitlesAndRetriesOmittedOrFailedOnNextVisit() = runBlocking {
        var shouldFail = false
        val library = FakeLibrary { ids, _ ->
            if (shouldFail) return@FakeLibrary null
            buildMap {
                if ("film-1" in ids) put("film-1", PictureMark.FourK)
                if ("film-2" in ids) put("film-2", null)
                // film-3 intentionally omitted
            }
        }
        val marks = PictureMarks(library, { null }, Dispatchers.Unconfined)
        val firstVisit = mutableSetOf<String>()

        marks.request(listOf("film-1", "film-2", "film-3"), firstVisit)
        assertEquals(PictureMark.FourK, marks.markOf("film-1"))
        assertNull(marks.markOf("film-2"))
        assertNull(marks.markOf("film-3"))
        assertEquals(1, library.calls.size)

        // Same visit does not ask again for answered, empty, or omitted titles.
        marks.request(listOf("film-1", "film-2", "film-3"), firstVisit)
        assertEquals(1, library.calls.size)

        // New visit retries omitted film-3 only.
        shouldFail = true
        val secondVisit = mutableSetOf<String>()
        marks.request(listOf("film-1", "film-2", "film-3"), secondVisit)
        assertEquals(listOf("film-3"), library.calls[1])
        assertNull(marks.markOf("film-3"))
        assertTrue("film-3" in secondVisit)

        // Next visit after failure succeeds.
        shouldFail = false
        val thirdVisit = mutableSetOf<String>()
        library.responder = { ids, _ -> ids.associateWith { PictureMark.DolbyVision } }
        marks.request(listOf("film-1", "film-2", "film-3"), thirdVisit)
        assertEquals(listOf("film-3"), library.calls[2])
        assertEquals(PictureMark.DolbyVision, marks.markOf("film-3"))
    }

    @Test
    fun chunksRequestsToAtMost50Titles() = runBlocking {
        val library = FakeLibrary()
        val marks = PictureMarks(library, { null }, Dispatchers.Unconfined)
        val ids = (1..120).map { "film-$it" }
        marks.request(ids, mutableSetOf())
        assertEquals(listOf(50, 50, 20), library.calls.map { it.size })
        assertEquals(PictureMark.FourKHdr, marks.markOf("film-1"))
        assertEquals(PictureMark.FourKHdr, marks.markOf("film-120"))
    }

    @Test
    fun pictureLimitStopsRequestsAndHidesCachedMarksImmediately() = runBlocking {
        var limit: PictureLimit? = null
        val library = FakeLibrary()
        val marks = PictureMarks(library, { limit }, Dispatchers.Unconfined)

        marks.request(listOf("film-1"), mutableSetOf())
        assertEquals(PictureMark.FourKHdr, marks.markOf("film-1"))

        limit = PictureLimit.UpTo1080
        assertNull(marks.markOf("film-1"))
        marks.request(listOf("film-2"), mutableSetOf())
        assertEquals(1, library.calls.size)
    }

    @Test
    fun missingContextSendsNoRequests() = runBlocking {
        val library = FakeLibrary(context = null)
        val marks = PictureMarks(library, { null }, Dispatchers.Unconfined)
        marks.request(listOf("film-1"), mutableSetOf())
        assertTrue(library.calls.isEmpty())
        assertNull(marks.markOf("film-1"))
    }

    @Test
    fun changingDeviceOrLanguageContextInvalidatesCacheAndReasks() = runBlocking {
        val library = FakeLibrary(
            context = PictureContext(DeviceStatement(delivery = listOf("file")), "eng", null),
        )
        val marks = PictureMarks(library, { null }, Dispatchers.Unconfined)
        marks.request(listOf("film-1"), mutableSetOf())
        assertEquals(0, marks.contextVersion)
        assertEquals(PictureMark.FourKHdr, marks.markOf("film-1"))

        library.context = PictureContext(DeviceStatement(delivery = listOf("file")), "fra", null)
        marks.refreshContext()
        assertEquals(1, marks.contextVersion)
        assertNull(marks.markOf("film-1"))

        library.responder = { ids, _ -> ids.associateWith { PictureMark.FourK } }
        marks.request(listOf("film-1"), mutableSetOf())
        assertEquals(PictureMark.FourK, marks.markOf("film-1"))
    }

    @Test
    fun markIdUsesFilmIdOrEpisodeIdAndNeverWholeShowId() {
        val film = SampleCard("Film", SampleKind.Film(2023), note = null, id = "film-1")
        val show = SampleCard("Show", SampleKind.Show(seasons = 2, year = 2022), note = null, id = "show-1")
        val continueShow = SampleCard(
            "Show",
            SampleKind.Show(seasons = 2, year = 2022),
            note = null,
            id = "show-1",
            firstEpisode = SampleFirstEpisode(1, 2, minutes = 45, id = "ep-2"),
        )
        assertEquals("film-1", pictureMarkIdOf(film))
        assertNull(pictureMarkIdOf(show))
        assertEquals("ep-2", pictureMarkIdOf(continueShow))
    }

    @Test
    fun nextFilmMarkBatchWindowsAroundFocusAndSkipsShowsAndAskedIds() {
        val titles = (0 until 120).map { index ->
            if (index % 10 == 0) {
                SampleTitle.Show("Show $index", seasons = 1, episodeMinutes = null, id = "show-$index", year = 2020)
            } else {
                SampleTitle.Film("Film $index", year = 2020, minutes = 90, id = "film-$index")
            }
        }
        val asked = mutableSetOf("film-1", "film-2")
        val first = nextFilmMarkBatch(titles, place = 0) { it in asked }
        assertTrue(first.size <= 50)
        assertFalse(first.any { it.startsWith("show-") })
        assertFalse("film-1" in first)
        assertFalse("film-2" in first)
        assertTrue("film-3" in first)

        val jumped = nextFilmMarkBatch(titles, place = 80) { it in asked }
        assertTrue("film-75" in jumped)
        assertTrue("film-99" in jumped)
        assertFalse("film-3" in jumped)
    }

    @Test
    fun restartingCallerWhileRequestIsOutStillKeepsFirstAnswerWithOneRequestEach() = runBlocking {
        val firstStarted = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val calls = Collections.synchronizedList(mutableListOf<List<String>>())
        val library = FakeLibrary { ids, _ ->
            calls.add(ids)
            if ("cw-1" in ids) {
                firstStarted.countDown()
                releaseFirst.await(5, TimeUnit.SECONDS)
                mapOf("cw-1" to PictureMark.FourKDolbyVision)
            } else {
                ids.associateWith { PictureMark.FourKHdr }
            }
        }
        val ownerScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val marks = PictureMarks(library, { null }, Dispatchers.IO, scope = ownerScope)
            val visit = mutableSetOf<String>()

            // First effect starts asking for cw-1.
            val firstEffect = launch(Dispatchers.Unconfined) {
                marks.request(listOf("cw-1"), visit)
            }
            assertTrue(firstStarted.await(5, TimeUnit.SECONDS))

            // Next list arrives: cancels the first effect and starts a new one covering both cw-1 and recent-1.
            firstEffect.cancel()
            val secondEffect = launch(Dispatchers.Unconfined) {
                marks.request(listOf("cw-1", "recent-1"), visit)
            }
            releaseFirst.countDown()
            secondEffect.join()

            // Wait briefly for ownerScope's in-flight cw-1 writeback.
            val deadline = System.currentTimeMillis() + 5_000
            while (marks.markOf("cw-1") == null && System.currentTimeMillis() < deadline) {
                Thread.yield()
            }

            assertEquals(PictureMark.FourKDolbyVision, marks.markOf("cw-1"))
            assertEquals(PictureMark.FourKHdr, marks.markOf("recent-1"))
            assertEquals(listOf(listOf("cw-1"), listOf("recent-1")), calls)
        } finally {
            ownerScope.cancel()
        }
    }
}
