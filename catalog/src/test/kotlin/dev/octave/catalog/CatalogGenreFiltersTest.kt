package dev.octave.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogGenreFiltersTest {
    @Test
    fun filtersEndpointsDecodeGenres() {
        val paths = mutableListOf<String>()
        val catalog = Catalog { path, _ ->
            paths.add(path)
            ServerAnswer.Answer(
                200,
                """{"genres":["Drama","Science Fiction"],"audioLanguages":["eng"],"subtitleLanguages":["spa"]}""",
            )
        }

        val films = catalog.filmFilters()
        val shows = catalog.showFilters()
        assertEquals(listOf("/api/v1/films/filters", "/api/v1/shows/filters"), paths)
        assertEquals(listOf("Drama", "Science Fiction"), (films as CatalogResult.Ok).value.genres)
        assertEquals(listOf("Drama", "Science Fiction"), (shows as CatalogResult.Ok).value.genres)
    }

    @Test
    fun genreAndWatchedFiltersPassExactQueryParameters() {
        val queries = mutableListOf<Pair<String, Map<String, String>>>()
        val catalog = Catalog { path, query ->
            queries.add(path to query)
            ServerAnswer.Answer(200, """{"films":[],"shows":[],"next":null}""")
        }

        val request = CatalogRequest(
            sort = CatalogSort.ADDED,
            order = CatalogOrder.DESC,
            limit = 200,
            genre = "Science Fiction",
            watched = false,
        )
        assertTrue(catalog.filmPage(request) is CatalogResult.Ok)
        assertTrue(catalog.showPage(request) is CatalogResult.Ok)

        val expected = mapOf(
            "sort" to "added",
            "order" to "desc",
            "limit" to "200",
            "genre" to "Science Fiction",
            "watched" to "false",
        )
        assertEquals(
            listOf("/api/v1/films" to expected, "/api/v1/shows" to expected),
            queries,
        )
    }
}
