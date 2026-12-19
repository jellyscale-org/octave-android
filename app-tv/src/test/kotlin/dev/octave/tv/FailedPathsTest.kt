package dev.octave.tv

import dev.octave.contract.CannotPlay
import dev.octave.contract.DeviceStatement
import dev.octave.tv.player.FailedPaths
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private val ONE_SERVER = "https://one.example/".toHttpUrl()
private val OTHER_SERVER = "https://other.example/".toHttpUrl()
private val FILM = CannotPlay(trackId = null, versionId = "film")

// What failed on one server is not held against another, and a converted picture's entry is not cleared by the film's
// own picture playing.
class FailedPathsTest {
    private val statement = DeviceStatement(delivery = listOf("file"))

    @Test
    fun anEntryIsStatedOnlyToTheServerItFailedOn() {
        val paths = FailedPaths()
        paths.failed(ONE_SERVER, FILM, statement)

        assertEquals(listOf(FILM), paths.stated(ONE_SERVER, statement).cannotPlay)
        assertNull(paths.stated(OTHER_SERVER, statement).cannotPlay)
    }

    @Test
    fun theFilmsOwnPictureCoveringPlayDoesNotClearAConvertedPicturesEntry() {
        val paths = FailedPaths()
        val converted = FILM.copy(picture = "re-encoded")
        paths.failed(ONE_SERVER, converted, statement)

        paths.played(ONE_SERVER, "film", "as-it-is")

        assertEquals(listOf(converted), paths.stated(ONE_SERVER, statement).cannotPlay)
    }
}
