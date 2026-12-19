package dev.octave.tv

import dev.octave.contract.CannotPlay
import dev.octave.contract.DeviceStatement
import dev.octave.contract.VideoCapability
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

    // The statement lists several pictures a device takes: a failure is kept while that list is the same, and forgotten
    // when an entry is added or changed, as the path may play now.
    @Test
    fun aFailureIsForgottenWhenAnyEntryOfTheVideoListChanges() {
        val small = VideoCapability("hevc", emptyList(), false, 60.0, 2160, 153, 3840, listOf("main"), listOf("sdr"))
        val large = small.copy(maxFrameRate = 15.0, maxHeight = 4320, maxWidth = 7680)
        val stated = statement.copy(video = listOf(small, large))
        val paths = FailedPaths()
        paths.failed(ONE_SERVER, FILM, stated)

        val same = stated.copy(video = listOf(small, large.copy()))
        val faster = stated.copy(video = listOf(small, large.copy(maxFrameRate = 24.0)))
        val wider = stated.copy(video = listOf(small, large, small.copy(profiles = listOf("main-10"))))

        assertEquals(listOf(FILM), paths.stated(ONE_SERVER, same).cannotPlay)
        assertNull(paths.stated(ONE_SERVER, faster).cannotPlay)
        paths.failed(ONE_SERVER, FILM, stated)
        assertNull(paths.stated(ONE_SERVER, wider).cannotPlay)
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
