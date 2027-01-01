package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.test.hasText
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_FORCED
import dev.octave.tv.QuietCoastSubtitles.NOT_LOADED
import dev.octave.tv.QuietCoastSubtitles.UNAVAILABLE
import dev.octave.tv.QuietCoastSubtitles.refusal
import dev.octave.tv.SignsFilm.FRENCH_SIGNS
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Signs never stop or hold up the film: refused, unreadable or slow, it plays without them.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SignsFailuresTest : SignsViewing() {
    private fun assertPlaysWithNoWordOfSlowSubtitles() {
        assertEquals(true, player.state.playWhenReady)
        compose.onNode(hasText("still loading", substring = true)).assertDoesNotExist()
    }

    private fun englishSignsNotYet() {
        jellyscale.namesSubtitles = null
        jellyscale.subtitleWishes = { asked ->
            if (asked.subtitleTrackId == null) """{"signs":"not-delivered","signsTrackId":"$ENGLISH_FORCED"}""" else null
        }
    }

    @Test
    fun aRefusedSignsTrackLeavesTheFilmPlaying() {
        englishSignsNotYet()
        jellyscale.play = {
            refusal(422, "track-unavailable", "choose-another").takeIf { _ -> it.subtitleTrackId == ENGLISH_FORCED }
        }

        viewer.playTheFilm()
        compose.waitUntil(TIMEOUT) { saysItCouldNotLoad() }

        assertEquals(listOf(null, ENGLISH_FORCED, null), jellyscale.plays.map { it.subtitleTrackId })
        assertEquals(1, players.size)
        viewer.openSubtitles()
        assertEquals(listOf("Off"), viewer.checked())
        compose.onNode(hasText(UNAVAILABLE)).assertExists()
    }

    @Test
    fun refusedSignsAreNotTriedOrSpokenOfAgainInTheSameVisit() {
        englishSignsNotYet()
        jellyscale.play = {
            refusal(422, "track-unavailable", "choose-another").takeIf { _ -> it.subtitleTrackId == ENGLISH_FORCED }
        }
        viewer.playTheFilm()
        compose.waitUntil(TIMEOUT) { saysItCouldNotLoad() }
        viewer.letPass(7_000)

        endThePlayback()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        viewer.sent()
        compose.waitForIdle()

        assertEquals(listOf(null, ENGLISH_FORCED, null, null), jellyscale.plays.map { it.subtitleTrackId })
        assertEquals(false, saysItCouldNotLoad())
    }

    @Test
    fun signsThatCannotBeReadAreNotTakenForTheViewersOff() {
        jellyscale.subtitleText = { answer(500, "{}") }
        viewer.playTheFilm()
        viewer.letPass(12_000)
        compose.waitUntil(TIMEOUT) { saysItCouldNotLoad() }
        viewer.openSubtitles()
        assertEquals(listOf("Off"), viewer.checked())
        compose.onNode(hasText(NOT_LOADED)).assertExists()

        jellyscale.subtitleText = null
        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        compose.waitForIdle()

        assertEquals(listOf(FRENCH_SIGNS), viewer.checked())
    }

    @Test
    fun signsAreGivenUpRatherThanTheFilmWhereTheFirstPlaybackWontEnd() {
        englishSignsNotYet()
        jellyscale.endAnswer = { answer(500, "{}") }
        jellyscale.play = { _ -> refusal(409, "account-stream-limit").takeIf { jellyscale.plays.size > 1 } }

        viewer.playTheFilm()
        compose.waitUntil(TIMEOUT) { saysItCouldNotLoad() }

        assertEquals(1, jellyscale.plays.size)
        viewer.openSubtitles()
        assertEquals(listOf("Off"), viewer.checked())
    }

    private fun titleAsks() =
        jellyscale.requests.count { it.method == "GET" && it.path.startsWith("/api/v1/titles/") }

    // Try again pressed twice: the first of the two, failing late, leaves the answer to the second in place.
    @Test
    fun anEarlierTitleThatFailsLateLeavesTheNewerAnswer() {
        // Each playback is another version, so each asks the title for its tracks.
        jellyscale.versionOf = { "version-$it" }
        compose.openTheLead()
        compose.waitForPagePlay()
        jellyscale.titleAnswer = { answer(500, "{}") }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        viewer.sent()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Try again: load subtitles and audio" }

        val late = CountDownLatch(1)
        jellyscale.titleAnswer = { late.await(10, TimeUnit.SECONDS).let { answer(500, "{}") } }
        val before = titleAsks()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { titleAsks() > before }
        jellyscale.titleAnswer = null
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() != "Try again: load subtitles and audio" }
        late.countDown()
        viewer.letPass(2_000)
        val asked = titleAsks()
        endThePlayback()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        viewer.sent()

        assertEquals(asked, titleAsks())
    }

    @Test
    fun theFilmNeverWaitsForSignsNorSaysTheyAreSlow() {
        jellyscale.subtitleText = { jellyscale.bitmaps.reading() }
        viewer.playTheFilm()
        viewer.letPass(12_000)
        assertPlaysWithNoWordOfSlowSubtitles()

        viewer.openSubtitles()
        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.press(KEYCODE_BACK)
        viewer.letPass(12_000)
        assertPlaysWithNoWordOfSlowSubtitles()

        jellyscale.subtitleText = null
        compose.waitUntil(TIMEOUT) { viewer.letPass(500).let { player.showsText } }
    }

    @Test
    fun theFilmNeverWaitsForPictureSignsNorSaysTheyAreSlow() {
        pictureSignsOnTheStream()
        jellyscale.bitmaps.list = { jellyscale.bitmaps.reading() }

        viewer.playTheFilm()
        viewer.letPass(12_000)

        assertPlaysWithNoWordOfSlowSubtitles()
        jellyscale.bitmaps.list = null
        compose.waitUntil(TIMEOUT) { viewer.letPass(500).let { player.subtitlePictures?.cues?.isNotEmpty() == true } }
    }
}
