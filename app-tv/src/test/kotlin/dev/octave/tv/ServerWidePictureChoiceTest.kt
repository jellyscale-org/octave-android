package dev.octave.tv

import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.TitleData
import dev.octave.tv.sample.SampleArt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// The server's wide pictures reach a title's art where the TV can show them, and its poster stays where it can't.
private const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
private const val SHOW_ID = "0d8c3a52-7b1e-4a4c-9c2f-6f1b2a9d4e11"
private const val WIDE = "/api/stream/v1/pictures/$FILM_ID/wide/M1No5Kj2Gh0fWu6Ey9Rs3AcZp7Tn1kL4xJm2d0bVb8q"
private const val WIDE_SHOW = "/api/stream/v1/pictures/$SHOW_ID/wide/E0Nk8Oi3Zu1Ge5Ay6Rt9Lw2Jm4Hb0Fc7Dx1Qs8pK3nV"
private const val NOT_FOUND = """{"action":"reload","reason":"title-not-found","service":"jellyscale"}"""

private fun widePicture(link: String, lettering: Boolean = false, width: Int = 3840, height: Int = 2160) =
    """{"link":"$link","width":$width,"height":$height,"lettering":$lettering}"""

private fun film(wide: String?) =
    """{"id":"$FILM_ID","label":null,"name":"The Quiet Coast","poster":null,"widePicture":$wide,"year":1961}"""

private fun show(wide: String?) =
    """{"id":"$SHOW_ID","name":"The Harbour","poster":null,"widePicture":$wide,"year":2012}"""

private fun filmDetails(wide: String?) =
    """{"id":"$FILM_ID","kind":"film","label":null,"name":"The Quiet Coast","poster":null,"widePicture":$wide,""" +
        """"ready":true,"versions":[],"year":1961}"""

private fun showDetails(wide: String?) =
    """{"id":"$SHOW_ID","kind":"show","name":"The Harbour","poster":null,"widePicture":$wide,"seasons":[],"year":2012}"""

private fun library(filmWide: String?, showWide: String?) = CatalogLibrary(Catalog { path, _ ->
    when (path) {
        "/api/v1/films" -> ServerAnswer.Answer(200, """{"films":[${film(filmWide)}],"next":null}""")
        "/api/v1/shows" -> ServerAnswer.Answer(200, """{"next":null,"shows":[${show(showWide)}]}""")
        "/api/v1/titles/$FILM_ID" -> ServerAnswer.Answer(200, filmDetails(filmWide))
        "/api/v1/titles/$SHOW_ID" -> ServerAnswer.Answer(200, showDetails(showWide))
        else -> ServerAnswer.Answer(404, NOT_FOUND)
    }
})

private fun <T> Loaded<T>.ready(): T = (this as? Loaded.Ready<T>)?.value ?: error("not ready: $this")

class ServerWidePictureChoiceTest {
    @Test
    fun aWidePictureTheServerOffersIsUsedByTheListsAndThePages() {
        val library = library(widePicture(WIDE), widePicture(WIDE_SHOW))

        assertEquals(WIDE, library.films().ready().single().wide)
        assertEquals(WIDE_SHOW, library.shows().ready().single().wide)
        assertEquals(SampleArt(wide = WIDE), (library.title(FILM_ID).ready() as TitleData.Film).page.art)
        assertEquals(SampleArt(wide = WIDE_SHOW), (library.title(SHOW_ID).ready() as TitleData.Show).page.art)
    }

    @Test
    fun aPictureThatCarriesTheTitlesLetteringIsUsedAndItsPageKnows() {
        val library = library(widePicture(WIDE, lettering = true), widePicture(WIDE_SHOW, lettering = true))

        assertEquals(WIDE, library.films().ready().single().wide)
        assertEquals(SampleArt(wide = WIDE, lettered = true), (library.title(FILM_ID).ready() as TitleData.Film).page.art)
        assertEquals(SampleArt(wide = WIDE_SHOW, lettered = true), (library.title(SHOW_ID).ready() as TitleData.Show).page.art)
    }

    @Test
    fun aPictureTooLargeToHoldLeavesThePoster() {
        val library = library(widePicture(WIDE, lettering = true, width = 100_000, height = 100_000), null)

        assertNull(library.films().ready().single().wide)
        assertEquals(SampleArt(), (library.title(FILM_ID).ready() as TitleData.Film).page.art)
    }
}
