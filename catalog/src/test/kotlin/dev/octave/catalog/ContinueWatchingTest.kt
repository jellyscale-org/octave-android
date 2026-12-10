package dev.octave.catalog

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class ContinueWatchingTest {
    private val published = Json.parseToJsonElement(File("../spec/contract/contract.json").readText())
        .jsonObject.getValue("paths").jsonObject.getValue("/api/{version}/continue-watching")
        .jsonObject.getValue("get").jsonObject.getValue("responses").jsonObject.getValue("200")
        .jsonObject.getValue("content").jsonObject.getValue("application/json")
        .jsonObject.getValue("example").toString()

    @Test
    fun thePublishedAnswerGivesEachEntryItsPlaceAndLength() {
        val asked = mutableListOf<Pair<String, Map<String, String>>>()
        val catalog = Catalog { path, query ->
            asked.add(path to query)
            ServerAnswer.Answer(200, published)
        }
        val page = page(catalog.continueWatchingPage(from = "cursor-1", limit = 20))
        assertEquals("/api/v1/continue-watching" to mapOf("from" to "cursor-1", "limit" to "20"), asked.single())
        assertNull(page.next)

        val film = page.entries[0] as ContinueEntry.OfFilm
        assertEquals("The Quiet Coast", film.film.name)
        assertEquals(3_120_000, film.positionMs)
        assertEquals(6_840_000, film.lengthMs)

        val episode = page.entries[1] as ContinueEntry.OfEpisode
        assertEquals("The Harbour", episode.show.name)
        assertEquals(4, episode.episode.number)
        assertEquals(0, episode.positionMs)
        assertNull(episode.lengthMs)
    }

    @Test
    fun anEntryWithNothingToPlayIsLeftOutAndTheRestStay() {
        val body = """{"entries":[
            {"positionMs":1,"lengthMs":null},
            {"show":{"id":"s","name":"A Show","year":null,"poster":null,"widePicture":null},"positionMs":1,"lengthMs":null},
            {"film":{"id":"f","name":"A Film","label":null,"year":null,"poster":null,"widePicture":null},"positionMs":5,"lengthMs":0}
        ],"next":"cursor-2"}"""
        val page = page(Catalog { _, _ -> ServerAnswer.Answer(200, body) }.continueWatchingPage())
        val film = page.entries.single() as ContinueEntry.OfFilm
        assertEquals("f", film.film.id)
        assertNull(film.lengthMs)
        assertEquals("cursor-2", page.next)
    }

    private fun page(result: CatalogResult<ContinuePage>) = (result as CatalogResult.Ok).value
}
