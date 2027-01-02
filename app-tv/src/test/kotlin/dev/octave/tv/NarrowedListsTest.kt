package dev.octave.tv

import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.ListFilters
import org.junit.Assert.assertEquals
import org.junit.Test

// What Films and Shows ask the server for: it does the narrowing, and lists the genres there are.
class NarrowedListsTest {
    private val asked = mutableListOf<List<String?>>()

    @Test
    fun theServerIsAskedForTheChosenGenreAndForWhatIsNotWatched() {
        val library = library("""{"films":[],"shows":[],"next":null}""")

        library.films()
        library.films(ListFilters(notWatched = true))
        library.shows(ListFilters(notWatched = true, genre = "Comedy"))

        val expected = listOf(
            listOf("/api/v1/films", null, null),
            listOf("/api/v1/films", null, "false"),
            listOf("/api/v1/shows", "Comedy", "false"),
        )
        assertEquals(expected, asked)
    }

    @Test
    fun filmsAndShowsHaveTheirOwnGenres() {
        val library = library("""{"genres":["Comedy"],"audioLanguages":[],"subtitleLanguages":[]}""")

        assertEquals(listOf("Comedy"), library.filmGenres())
        assertEquals(listOf("Comedy"), library.showGenres())

        assertEquals(listOf("/api/v1/films/filters", "/api/v1/shows/filters"), asked.map { it.first() })
    }

    private fun library(answer: String) = CatalogLibrary(
        Catalog { path, query ->
            asked.add(listOf(path, query["genre"], query["watched"]))
            ServerAnswer.Answer(200, answer)
        },
    )
}
