package dev.octave.tv

import dev.octave.contract.Action
import dev.octave.tv.library.ListFilters
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.TitleList
import dev.octave.tv.sample.SampleTitle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val comedy = ListFilters(genre = "Comedy")
private val drama = ListFilters(genre = "Drama")

// Films or Shows as filters change and the server answers, in whatever order it does.
@OptIn(ExperimentalCoroutinesApi::class)
class TitleListTest {
    private var titles: (ListFilters) -> Loaded<List<SampleTitle>> = { Loaded.Ready(listOf(film(it.genre ?: "Any"))) }
    private var genres: () -> List<String> = { emptyList() }

    @Test
    fun aLateAnswerToAnEarlierChoiceIsDropped() = runTest {
        val server = AnswersInTurn()
        val list = list(server)
        list.filter(comedy)
        list.filter(drama)
        runCurrent()

        // Each choice asks for its titles and for the genres, which aren't known yet.
        server.answerLast()
        runCurrent()
        server.answerLast()
        runCurrent()
        assertEquals(listOf("Drama"), list.names())
        server.answerTheRest()
        runCurrent()

        assertEquals(listOf("Drama"), list.names())
    }

    @Test
    fun genresThatCouldNotBeLoadedAreAskedForAgainWithTheNextList() = runTest {
        val list = list()
        list.ensure()
        runCurrent()
        assertEquals(listOf("Any"), list.names())
        assertEquals(emptyList<String>(), list.genres)

        genres = { listOf("Comedy", "Drama") }
        list.filter(ListFilters(notWatched = true))
        runCurrent()

        assertEquals(listOf("Comedy", "Drama"), list.genres)
    }

    @Test
    fun filtersThatLeaveNothingDoNotMakeTheLibraryEmpty() = runTest {
        val list = list()
        list.ensure()
        runCurrent()

        titles = { Loaded.Ready(emptyList()) }
        list.filter(comedy)
        runCurrent()
        assertTrue(list.hasTitles)
        assertEquals(0, list.count)

        list.filter(ListFilters())
        runCurrent()
        assertFalse(list.hasTitles)
    }

    @Test
    fun theCountWaitsForTheAnswerAndARefusalKeepsIt() = runTest {
        val list = list()
        list.ensure()
        runCurrent()

        titles = { Loaded.Problem("unavailable", Action.RETRY) }
        list.filter(comedy)
        assertEquals(1, list.count)
        runCurrent()

        assertEquals(1, list.count)
        assertTrue(list.hasTitles)
    }

    private fun TestScope.list(io: CoroutineDispatcher = StandardTestDispatcher(testScheduler)) =
        TitleList(this, io, atHand = false, askTitles = { titles(it) }, askGenres = { genres() })

    private fun TitleList.names() = (titles as Loaded.Ready).value.map { it.title }

    private fun film(name: String) = SampleTitle.Film(name, 2024, 90)
}

// A server whose answers the test lets go one at a time.
private class AnswersInTurn : CoroutineDispatcher() {
    private val waiting = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        waiting.addLast(block)
    }

    fun answerLast() = waiting.removeLast().run()

    fun answerTheRest() {
        while (waiting.isNotEmpty()) waiting.removeFirst().run()
    }
}
