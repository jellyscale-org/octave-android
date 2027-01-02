package dev.octave.tv

import android.content.res.AssetManager
import dev.octave.tv.library.Library
import dev.octave.tv.library.LibraryLists
import dev.octave.tv.library.ListFilters
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.Plays
import dev.octave.tv.library.SearchPage
import dev.octave.tv.library.TitleData
import dev.octave.tv.library.buildGenreRow
import dev.octave.tv.library.homeRows
import dev.octave.tv.library.mergeAndShuffleGenres
import dev.octave.tv.pictures.NoPictures
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.sample.SampleTitle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import dev.octave.design.R as SharedR

@OptIn(ExperimentalCoroutinesApi::class)
class HomeGenreRowsTest {
    private fun card(id: String): SampleCard = SampleCard(id, SampleKind.Film(2023), note = null, id = id)

    @Test
    fun mergeAndShuffleGenresDeduplicatesCaseInsensitivelyAndIsDeterministicPerDayAndProfile() {
        val films = listOf("Drama", "Comedy", "  ", "Mystery", "Action", "Thriller", "Sci-Fi", "Horror", "Romance")
        val shows = listOf("drama", "Documentary", "COMEDY", "Animation")

        val dayOneA = mergeAndShuffleGenres(films, shows, profileKey = "profile-a", dayKey = 2026365L)
        val dayOneAAgain = mergeAndShuffleGenres(films, shows, profileKey = "profile-a", dayKey = 2026365L)
        val dayTwoA = mergeAndShuffleGenres(films, shows, profileKey = "profile-a", dayKey = 2027001L)
        val dayOneB = mergeAndShuffleGenres(films, shows, profileKey = "profile-b", dayKey = 2026365L)

        assertEquals(dayOneA, dayOneAAgain)
        assertEquals(10, dayOneA.size)
        assertTrue("Drama" in dayOneA && "drama" !in dayOneA)
        assertTrue("Comedy" in dayOneA && "COMEDY" !in dayOneA)
        assertNotEquals(dayOneA, dayTwoA)
        assertNotEquals(dayOneA, dayOneB)
    }

    @Test
    fun buildGenreRowExcludesIdsSkipsUnderSixAndCapsAtTwenty() {
        val cards = (1..25).map { card("t$it") }
        val tooFew = buildGenreRow("Noir", cards.take(7), excludedIds = setOf("t1", "t2"), profileKey = "p1", dayKey = 1L)
        assertNull(tooFew)

        val row = buildGenreRow("Drama", cards, excludedIds = setOf("t1", "t2"), profileKey = "p1", dayKey = 1L)!!
        assertEquals("Drama", row.genre)
        assertEquals(20, row.cards.size)
        assertTrue(row.cards.none { it.id == "t1" || it.id == "t2" })
        assertEquals("genre:Drama", row.key)

        // Watching a title removes it from the server response later the same day: the remaining 19 titles keep
        // their exact order, and only one new title fills the gap at the end.
        val watchedId = row.cards[5].id
        val withoutWatched = cards.filter { it.id != watchedId }
        val reloaded = buildGenreRow("Drama", withoutWatched, excludedIds = setOf("t1", "t2"), profileKey = "p1", dayKey = 1L)!!
        assertEquals(20, reloaded.cards.size)
        assertEquals(row.cards.filter { it.id != watchedId }, reloaded.cards.take(19))
        assertTrue(reloaded.cards.last().id !in row.cards.map { it.id })
    }

    @Test
    fun libraryListsLoadsAtMostFourGenreRowsWithinEightTriesAndLeavesThemUnchangedOnRefresh() = runTest {
        val tried = mutableListOf<String>()
        val cwCard = card("cw-1")
        val recentRow = SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(card("recent-1")))
        val library = object : Library {
            override val atHand = false
            override val plays = Plays.Nothing
            override fun home() = Loaded.Ready(listOf(recentRow))
            override fun continueWatching() = Loaded.Ready(listOf(cwCard))
            override fun genreCandidates(profileKey: String) = listOf("G1", "G2", "G3", "G4", "G5", "G6", "G7", "G8", "G9")
            override fun genreRow(genre: String, excludedIds: Set<String>, profileKey: String): SampleRow? {
                tried.add(genre)
                // G1 fails/empty, G2 has overlap with CW, G3 shares a title with G2 (must be excluded),
                // G4..G5 succeed (4 rows total), G6..G9 must not be requested.
                if (genre == "G1") return null
                val ids = when (genre) {
                    "G2" -> listOf("cw-1", "shared-1") + (1..5).map { "G2-$it" }
                    "G3" -> listOf("shared-1") + (1..6).map { "G3-$it" }
                    else -> (1..6).map { "$genre-$it" }
                }
                return buildGenreRow(genre, ids.map(::card), excludedIds, profileKey, dayKey = 1L)
            }
            override fun films(filters: ListFilters) = Loaded.Ready(emptyList<SampleTitle>())
            override fun shows(filters: ListFilters) = Loaded.Ready(emptyList<SampleTitle>())
            override fun title(id: String) = Loaded.Problem("none", dev.octave.contract.Action.RETRY)
            override fun search(query: String, from: String?) = Loaded.Ready(SearchPage(emptyList(), null))
            override fun pictures(assets: AssetManager): PictureSource = NoPictures
        }

        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        try {
            val lists = LibraryLists(library, scope, profileKey = "p1", io = dispatcher)
            lists.releaseBackground()

            assertEquals(listOf("G1", "G2", "G3", "G4", "G5"), tried)
            assertEquals(listOf("G2", "G3", "G4", "G5"), lists.genreRows.map { it.genre })
            assertTrue(lists.genreRows.all { row -> row.cards.none { it.id == "cw-1" } })
            assertTrue(lists.genreRows.first { it.genre == "G2" }.cards.any { it.id == "shared-1" })
            assertTrue(lists.genreRows.first { it.genre == "G3" }.cards.none { it.id == "shared-1" })
            val allHome = lists.homeRows()!!
            assertEquals(6, allHome.size) // CW + Recently added + 4 genre rows

            // Refreshing Continue watching after playback must not reload or mutate genre rows.
            val before = lists.genreRows
            lists.refreshContinuing(dispatcher)
            assertEquals(listOf("G1", "G2", "G3", "G4", "G5"), tried)
            assertEquals(before, lists.genreRows)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun libraryListsStopsAfterEightGenresTriedEvenWhenFewerThanFourSucceed() = runTest {
        val tried = mutableListOf<String>()
        val recentRow = SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(card("r1")))
        val library = object : Library {
            override val atHand = false
            override val plays = Plays.Nothing
            override fun home() = Loaded.Ready(listOf(recentRow))
            override fun continueWatching() = Loaded.Ready(emptyList<SampleCard>())
            override fun genreCandidates(profileKey: String) = (1..12).map { "G$it" }
            override fun genreRow(genre: String, excludedIds: Set<String>, profileKey: String): SampleRow? {
                tried.add(genre)
                return if (genre == "G3" || genre == "G8") {
                    buildGenreRow(genre, (1..6).map { card("$genre-$it") }, excludedIds, profileKey, dayKey = 1L)
                } else {
                    null
                }
            }
            override fun films(filters: ListFilters) = Loaded.Ready(emptyList<SampleTitle>())
            override fun shows(filters: ListFilters) = Loaded.Ready(emptyList<SampleTitle>())
            override fun title(id: String) = Loaded.Problem("none", dev.octave.contract.Action.RETRY)
            override fun search(query: String, from: String?) = Loaded.Ready(SearchPage(emptyList(), null))
            override fun pictures(assets: AssetManager): PictureSource = NoPictures
        }

        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val scope = CoroutineScope(dispatcher + SupervisorJob())
        try {
            LibraryLists(library, scope, profileKey = "p1", io = dispatcher).also { lists ->
                lists.releaseBackground()
                assertEquals((1..8).map { "G$it" }, tried)
                assertEquals(listOf("G3", "G8"), lists.genreRows.map { it.genre })
            }
        } finally {
            scope.cancel()
        }
    }
}
