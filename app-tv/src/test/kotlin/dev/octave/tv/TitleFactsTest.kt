package dev.octave.tv

import dev.octave.contract.FilmDetails
import dev.octave.tv.library.filmFacts
import dev.octave.tv.title.hasDetails
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class TitleFactsTest {
    @Test
    fun ratingAloneGivesNoFacts() {
        val details = filmWith(rating = 7.8)

        assertNull(filmFacts(details, FACTS_ADDRESS))
    }

    @Test
    fun ratingWithGenresKeepsGenresWithoutDetailsStrip() {
        val details = filmWith(genres = listOf("Drama"), rating = 7.8)

        val facts = filmFacts(details, FACTS_ADDRESS)!!
        assertEquals(listOf("Drama"), facts.genres)
        assertFalse(hasDetails(facts))
    }

    private fun filmWith(genres: List<String>? = null, rating: Double? = null) = FilmDetails(
        genres = genres,
        rating = rating,
        id = "film-1",
        kind = "film",
        label = null,
        name = "The Quiet Coast",
        poster = null,
        ready = true,
        versions = emptyList(),
        widePicture = null,
        year = 1961,
    )
}
