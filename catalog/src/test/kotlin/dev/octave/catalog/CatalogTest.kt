package dev.octave.catalog

import dev.octave.contract.Action
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

private const val titlesContractPath = "/api/{version}/titles/{titleId}"

class CatalogTest {
    private val server = FakeServer()
    private val catalog = Catalog(server)
    private val published = Json.parseToJsonElement(File("../spec/contract/contract.json").readText()).jsonObject

    // The answer the server publishes for one path and status.
    private fun publishedAnswer(path: String, status: String): String {
        val operation = published.getValue("paths").jsonObject.getValue(path).jsonObject.getValue("get").jsonObject
        val response = operation.getValue("responses").jsonObject.getValue(status).jsonObject
        val answer = response.getValue("content").jsonObject.getValue("application/json").jsonObject
        // A status with more than one reason publishes its examples by reason.
        val example = answer["example"] ?: answer.getValue("examples").jsonObject.values.first().jsonObject.getValue("value")
        return example.toString()
    }

    // The answer the server publishes for one path and status, named as the contract names it.
    private fun publishedExample(path: String, status: String, name: String): String {
        val operation = published.getValue("paths").jsonObject.getValue(path).jsonObject.getValue("get").jsonObject
        val response = operation.getValue("responses").jsonObject.getValue(status).jsonObject
        val examples = response.getValue("content").jsonObject.getValue("application/json").jsonObject.getValue("examples").jsonObject
        return examples.getValue(name).jsonObject.getValue("value").toString()
    }

    @Test
    fun aListRequestAsksForItsSortOrderCursorAndLimit() {
        server.answer(200, publishedAnswer("/api/{version}/films", "200"))
        val page = catalog.filmPage(CatalogRequest(CatalogSort.YEAR, CatalogOrder.DESC, "cursor-1", 25))
        assertTrue(page is CatalogResult.Ok)
        val (path, query) = server.asked[0]
        assertEquals("/api/v1/films", path)
        assertEquals("year", query["sort"])
        assertEquals("desc", query["order"])
        assertEquals("cursor-1", query["from"])
        assertEquals("25", query["limit"])
    }

    @Test
    fun aSearchAsksForItsQueryCursorAndLimitAndKeepsTheServersOrder() {
        server.answer(200, publishedAnswer("/api/{version}/search", "200"))
        val page = catalog.searchPage("quiet co", from = "cursor-1", limit = 60)
        val (path, query) = server.asked[0]
        assertEquals("/api/v1/search", path)
        assertEquals(mapOf("q" to "quiet co", "from" to "cursor-1", "limit" to "60"), query)
        val entries = (page as CatalogResult.Ok).value.entries
        assertEquals(listOf("The Quiet Coast", null), entries.map { it.film?.name })
        assertEquals(listOf(null, "The Harbour"), entries.map { it.show?.name })
    }

    @Test
    fun aSearchWhoseListChangedIsRefusedWithReload() {
        server.answer(400, publishedExample("/api/{version}/search", "400", "list-changed"))
        val page = catalog.searchPage("quiet", from = "cursor-1")
        assertEquals(CatalogResult.Refused("list-changed", Action.RELOAD), page)
    }

    @Test
    fun thePagesFollowTheServersCursorUntilTheListEnds() {
        server.answer(200, """{"films":[{"id":"one","name":"A Film","label":null,"year":1961,"poster":null,"widePicture":null}],"next":"cursor-2"}""")
        server.answer(200, """{"films":[{"id":"two","name":"Another Film","label":"Part 2","year":null,"poster":null,"widePicture":null}],"next":null}""")
        val films = catalog.allFilms(CatalogRequest(sort = CatalogSort.NAME))
        assertTrue(films is CatalogResult.Ok)
        val entries = (films as CatalogResult.Ok).value
        assertEquals(listOf("one", "two"), entries.map { it.id })
        assertNull(entries[1].year)
        assertEquals(2, server.asked.size)
        assertEquals("cursor-2", server.asked[1].second["from"])
    }

    @Test
    fun aCursorTheServerGivesAgainStopsThePages() {
        server.answer(200, """{"films":[{"id":"one","name":"A Film","label":null,"year":1961,"poster":null,"widePicture":null}],"next":"cursor-1"}""")
        val films = catalog.allFilms(CatalogRequest(from = "cursor-1"))
        assertTrue(films is CatalogResult.Ok)
        assertEquals(1, (films as CatalogResult.Ok).value.size)
        assertEquals(1, server.asked.size)
    }

    @Test
    fun cursorsThatGoRoundInACircleStopThePages() {
        listOf("cursor-a", "cursor-b", "cursor-a").forEach { next ->
            server.answer(200, """{"films":[],"next":"$next"}""")
        }
        val films = catalog.allFilms()
        assertTrue(films is CatalogResult.Ok)
        assertEquals(3, server.asked.size)
    }

    @Test
    fun aPageSizeTheContractDoesNotAllowIsLeftOut() {
        server.answer(200, publishedAnswer("/api/{version}/films", "200"))
        catalog.filmPage(CatalogRequest(limit = 500))
        assertNull(server.asked[0].second["limit"])

        server.answer(200, publishedAnswer("/api/{version}/films", "200"))
        catalog.filmPage(CatalogRequest(limit = 0))
        assertNull(server.asked[1].second["limit"])

        server.answer(200, publishedAnswer("/api/{version}/films", "200"))
        catalog.filmPage(CatalogRequest(limit = 200))
        assertEquals("200", server.asked[2].second["limit"])
    }

    @Test
    fun theShowsListFollowsItsOwnCursorUntilTheListEnds() {
        server.answer(200, """{"shows":[{"id":"one","name":"A Show","year":2012,"poster":null,"widePicture":null}],"next":"cursor-2"}""")
        server.answer(200, """{"shows":[],"next":null}""")
        val shows = catalog.allShows()
        assertTrue(shows is CatalogResult.Ok)
        assertEquals(listOf("one"), (shows as CatalogResult.Ok).value.map { it.id })
        assertEquals(2, server.asked.size)
        assertEquals("/api/v1/shows", server.asked[0].first)
        assertEquals("cursor-2", server.asked[1].second["from"])
    }

    @Test
    fun thePublishedFilmAndShowAnswersReadAsTheServerWroteThem() {
        server.answer(200, publishedAnswer("/api/{version}/films", "200"))
        val films = catalog.allFilms()
        assertTrue(films is CatalogResult.Ok)
        val film = (films as CatalogResult.Ok).value[0]
        assertEquals("The Quiet Coast", film.name)
        assertEquals(1961, film.year)
        assertNull(film.label)

        server.answer(200, publishedAnswer("/api/{version}/shows", "200"))
        val shows = catalog.allShows()
        assertTrue(shows is CatalogResult.Ok)
        val show = (shows as CatalogResult.Ok).value[0]
        assertEquals("The Harbour", show.name)
        assertEquals(2012, show.year)
    }

    @Test
    fun aRefusalKeepsItsReasonAndTheActionThisAppCanFollow() {
        for (status in listOf("400", "401", "403", "404", "500", "503")) {
            val example = publishedAnswer("/api/{version}/films", status)
            server.answer(status.toInt(), example)
            val page = catalog.filmPage()
            assertTrue(page is CatalogResult.Refused)
            val refusal = page as CatalogResult.Refused
            val expected = Json.parseToJsonElement(example).jsonObject
            assertEquals(expected.getValue("reason").jsonPrimitive.content, refusal.reason)
            assertEquals(expected.getValue("action").jsonPrimitive.content, refusal.action.wire)
        }
    }

    @Test
    fun aNonErrorStatusWithARefusalBodyIsAFailureNotARefusal() {
        val body = """{"service":"jellyscale","reason":"not-signed-in","action":"sign-in"}"""
        for (status in listOf(0, 201, 204, 301, 302, 307)) {
            server.answer(status, body)
            assertEquals("status $status", CatalogResult.Failed, catalog.filmPage())
        }
    }

    @Test
    fun aReasonOrActionThisReleaseHasNeverSeenStillGivesAnActionToFollow() {
        server.answer(400, """{"service":"jellyscale","reason":"new-reason","action":"new-action"}""")
        val page = catalog.filmPage()
        assertTrue(page is CatalogResult.Refused)
        val refusal = page as CatalogResult.Refused
        assertEquals("new-reason", refusal.reason)
        assertEquals(Action.RETRY, refusal.action)
    }

    @Test
    fun anUnknownFieldInAnAnswerIsIgnored() {
        val published = publishedAnswer("/api/{version}/films", "200")
        val answer = JsonObject(
            Json.parseToJsonElement(published).jsonObject +
                ("somethingNew" to JsonObject(mapOf("and" to JsonPrimitive("unexpected")))),
        )
        server.answer(200, answer.toString())
        val page = catalog.filmPage()
        assertTrue(page is CatalogResult.Ok)
        assertEquals("The Quiet Coast", (page as CatalogResult.Ok).value.films[0].name)
    }

    @Test
    fun anAnswerTheContractDoesNotDescribeFailsWithoutBreaking() {
        server.answer(200, """{"films":"not a list"}""")
        assertTrue(catalog.filmPage() is CatalogResult.Failed)

        server.answer(500, """{"error":"not jellyscale"}""")
        assertTrue(catalog.filmPage() is CatalogResult.Failed)

        server.replies.add(ServerAnswer.NoAnswer)
        assertTrue(catalog.filmPage() is CatalogResult.Failed)
    }

    @Test
    fun theLettersGiveWhereEachGroupBeginsAndAJumpAsksFromThere() {
        server.answer(200, publishedAnswer("/api/{version}/films/letters", "200"))
        val letters = catalog.filmLetters(CatalogOrder.DESC)
        assertTrue(letters is CatalogResult.Ok)
        val letter = (letters as CatalogResult.Ok).value[0]
        assertEquals("Q", letter.letter)
        assertEquals("/api/v1/films/letters", server.asked[0].first)
        assertEquals("desc", server.asked[0].second["order"])

        server.answer(200, publishedAnswer("/api/{version}/films", "200"))
        catalog.filmPage(CatalogRequest(CatalogSort.NAME, CatalogOrder.DESC, letter.from))
        val jump = server.asked[1].second
        assertEquals("name", jump["sort"])
        assertEquals("desc", jump["order"])
        assertEquals(letter.from, jump["from"])
    }

    @Test
    fun theShowLettersAreAskedOfTheServersOwnPath() {
        server.answer(200, publishedAnswer("/api/{version}/shows/letters", "200"))
        val letters = catalog.showLetters()
        assertTrue(letters is CatalogResult.Ok)
        assertEquals("Q", (letters as CatalogResult.Ok).value[0].letter)
        assertEquals("/api/v1/shows/letters", server.asked[0].first)
        assertEquals("asc", server.asked[0].second["order"])
    }

    @Test
    fun aTitleIsAskedOfTheServersOwnPathByItsId() {
        server.answer(200, publishedExample(titlesContractPath, "200", "film"))
        val title = catalog.getTitle("5eb97db7-0e14-4f7e-a883-38f7173f875f")
        assertTrue(title is CatalogResult.Ok)
        assertEquals("/api/v1/titles/5eb97db7-0e14-4f7e-a883-38f7173f875f", server.asked[0].first)
        assertEquals("5eb97db7-0e14-4f7e-a883-38f7173f875f", (title as CatalogResult.Ok).value.id)
    }

    @Test
    fun eachKindOfTitleReadsAsItsOwnShape() {
        val film = title(publishedExample(titlesContractPath, "200", "film"))
        assertTrue(film is TitleDetails.Film)
        val filmDetails = (film as TitleDetails.Film).details
        assertEquals("The Quiet Coast", filmDetails.name)
        assertEquals(1961, filmDetails.year)

        val show = title(publishedExample(titlesContractPath, "200", "show"))
        assertTrue(show is TitleDetails.Show)
        val showDetails = (show as TitleDetails.Show).details
        assertEquals("The Harbour", showDetails.name)
        assertEquals(1, showDetails.seasons.size)

        val season = title(publishedExample(titlesContractPath, "200", "season"))
        assertTrue(season is TitleDetails.Season)
        val seasonDetails = (season as TitleDetails.Season).details
        assertEquals("The Harbour", seasonDetails.showName)
        assertEquals(1, seasonDetails.episodes.size)

        val episode = title(publishedExample(titlesContractPath, "200", "episode"))
        assertTrue(episode is TitleDetails.Episode)
        val episodeDetails = (episode as TitleDetails.Episode).details
        assertEquals("The Harbour", episodeDetails.showName)
        assertEquals(1, episodeDetails.number)
    }

    @Test
    fun aTitleTheServerDoesNotHaveIsRefusedWithTheActionToFollow() {
        server.answer(404, publishedExample(titlesContractPath, "404", "title-not-found"))
        val title = catalog.getTitle("a-title-that-is-not-there")
        assertTrue(title is CatalogResult.Refused)
        val refusal = title as CatalogResult.Refused
        assertEquals("title-not-found", refusal.reason)
        assertEquals(Action.RELOAD, refusal.action)
    }

    @Test
    fun aReasonThisReleaseHasNeverSeenIsHandledByTheKnownActionItCarries() {
        server.answer(404, """{"service":"jellyscale","reason":"later-reason","action":"choose-another"}""")
        val title = catalog.getTitle("one")
        assertTrue(title is CatalogResult.Refused)
        val refusal = title as CatalogResult.Refused
        assertEquals("later-reason", refusal.reason)
        assertEquals(Action.CHOOSE_ANOTHER, refusal.action)
    }

    @Test
    fun aKnownReasonWithAnActionThisReleaseHasNeverSeenMeansRetry() {
        server.answer(404, """{"service":"jellyscale","reason":"title-not-found","action":"later-action"}""")
        val title = catalog.getTitle("one")
        assertTrue(title is CatalogResult.Refused)
        val refusal = title as CatalogResult.Refused
        assertEquals("title-not-found", refusal.reason)
        assertEquals(Action.RETRY, refusal.action)
    }

    @Test
    fun aReasonAndAnActionThisReleaseHasNeverSeenMeanRetry() {
        server.answer(404, """{"service":"jellyscale","reason":"later-reason","action":"later-action"}""")
        val title = catalog.getTitle("one")
        assertTrue(title is CatalogResult.Refused)
        val refusal = title as CatalogResult.Refused
        assertEquals("later-reason", refusal.reason)
        assertEquals(Action.RETRY, refusal.action)
    }

    @Test
    fun anAnswerThatNamesNoKindOfTitleFailsWithoutBreaking() {
        server.answer(200, """{"id":"one","name":"A Film"}""")
        assertTrue(catalog.getTitle("one") is CatalogResult.Failed)

        server.answer(200, """{"id":"one","kind":"collection","name":"A Film"}""")
        assertTrue(catalog.getTitle("one") is CatalogResult.Failed)

        server.answer(200, """not an answer at all""")
        assertTrue(catalog.getTitle("one") is CatalogResult.Failed)
    }

    @Test
    fun anUnknownFieldInATitleAnswerIsIgnored() {
        val published = publishedExample(titlesContractPath, "200", "film")
        val answer = JsonObject(
            Json.parseToJsonElement(published).jsonObject + ("somethingNew" to JsonPrimitive("unexpected")),
        )
        server.answer(200, answer.toString())
        val title = catalog.getTitle("one")
        assertTrue(title is CatalogResult.Ok)
        assertEquals("The Quiet Coast", ((title as CatalogResult.Ok).value as TitleDetails.Film).details.name)
    }

    @Test
    fun aTitleIdCannotChangeThePathItIsAskedIn() {
        server.answer(404, publishedExample(titlesContractPath, "404", "title-not-found"))
        catalog.getTitle("../../films?limit=1")
        assertEquals("/api/v1/titles/%2E%2E%2F%2E%2E%2Ffilms%3Flimit%3D1", server.asked[0].first)
    }

    @Test
    fun anIdThatNamesAnotherFolderIsNeverAsked() {
        for (titleId in listOf("", ".", "..")) {
            assertTrue(catalog.getTitle(titleId) is CatalogResult.Failed)
        }
        assertTrue(server.asked.isEmpty())
    }

    @Test
    fun slashesEscapesAndOtherScriptsStayOneSegment() {
        val expected = mapOf("a/b" to "a%2Fb", "%2f" to "%252f", "é" to "%C3%A9")
        for ((titleId, segment) in expected) {
            server.answer(404, publishedExample(titlesContractPath, "404", "title-not-found"))
            catalog.getTitle(titleId)
            assertEquals("/api/v1/titles/$segment", server.asked.last().first)
        }
    }

    // One title's details, read from an answer the test gives.
    private fun title(body: String): TitleDetails {
        server.answer(200, body)
        val answer = catalog.getTitle("one")
        assertTrue(answer is CatalogResult.Ok)
        return (answer as CatalogResult.Ok).value
    }

    // The one client asks the network for its answers; here the answers are the ones a test needs.
    private class FakeServer : ServerCall {
        val asked = mutableListOf<Pair<String, Map<String, String>>>()
        val replies = mutableListOf<ServerAnswer>()

        fun answer(status: Int, body: String) {
            replies.add(ServerAnswer.Answer(status, body))
        }

        override fun get(path: String, query: Map<String, String>): ServerAnswer {
            asked.add(path to query)
            return replies.removeFirstOrNull() ?: ServerAnswer.Answer(500, "{}")
        }
    }
}
