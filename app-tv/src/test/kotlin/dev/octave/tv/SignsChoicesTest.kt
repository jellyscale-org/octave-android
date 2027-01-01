package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.hasText
import dev.octave.player.SubtitleChoice
import dev.octave.tv.QuietCoastSubtitles.ENGLISH
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_DEAF
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_FORCED
import dev.octave.tv.QuietCoastSubtitles.FRENCH_SOUND
import dev.octave.tv.QuietCoastSubtitles.UNAVAILABLE
import dev.octave.tv.QuietCoastSubtitles.inFile
import dev.octave.tv.QuietCoastSubtitles.notYet
import dev.octave.tv.QuietCoastSubtitles.refusal
import dev.octave.tv.SignsFilm.ENGLISH_SIGNS
import dev.octave.tv.SignsFilm.FRENCH_FORCED
import dev.octave.tv.SignsFilm.FRENCH_SIGNS
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// What the viewer chooses, and the sound they change to, against the signs that show by themselves.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SignsChoicesTest : SignsViewing() {
    private fun chooseOff() {
        repeat(8) { if (compose.focusedName() != "Off") compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // What follows is queued behind this on the thread a viewing's calls are made on, as behind a slow call.
    private fun holdTheReportingThread(): CountDownLatch {
        val release = CountDownLatch(1)
        ServerPlaying.reports.execute { release.await(TIMEOUT, TimeUnit.MILLISECONDS) }
        return release
    }

    // The sound changes in the file and the viewer chooses `row` before the new signs have been said.
    private fun chooseAsTheSoundChanges(row: () -> Unit) {
        playAFile()
        viewer.playTheFilm()
        waitForFileTrack("s2")
        viewer.openSubtitles()
        val release = holdTheReportingThread()
        viewer.chooseFrenchSound()
        compose.press(KEYCODE_DPAD_LEFT)
        row()
        release.countDown()
        viewer.sent()
        compose.waitForIdle()
    }

    // The new sound's signs are refused, and the viewer makes a `choice` before the answer is in.
    private fun chooseAsTheSignsAreRefused(choice: () -> Unit) {
        jellyscale.namesSubtitles = { asked ->
            when {
                !asked.showSigns -> null
                asked.audioTrackId == FRENCH_SOUND -> null
                else -> ENGLISH_FORCED
            }
        }
        jellyscale.subtitleWishes = { asked ->
            when {
                asked.subtitleTrackId != null -> null
                asked.audioTrackId == FRENCH_SOUND -> """{"signs":"not-delivered","signsTrackId":"$FRENCH_FORCED"}"""
                else -> """{"signs":"shown"}"""
            }
        }
        jellyscale.play = {
            refusal(422, "track-unavailable", "choose-another").takeIf { _ -> it.subtitleTrackId == FRENCH_FORCED }
        }
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()
        val answer = CountDownLatch(1)
        jellyscale.playWaitsFor = answer
        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        compose.press(KEYCODE_DPAD_LEFT)
        choice()
        answer.countDown()
        compose.waitUntil(TIMEOUT) { players.size >= 2 && player.media != null }
        compose.waitForIdle()
        viewer.sent()
        compose.waitForIdle()
    }

    private fun assertSaysNothingOfTheSigns() {
        assertEquals(false, saysItCouldNotLoad())
        compose.onNode(hasText(UNAVAILABLE)).assertDoesNotExist()
    }

    @Test
    fun signsRefusedAfterTheViewerChoseOffAreNotSpokenOf() {
        chooseAsTheSignsAreRefused(::chooseOff)

        assertSaysNothingOfTheSigns()
    }

    @Test
    fun signsRefusedWhileTheViewersTrackIsOnItsWayAreNotSpokenOf() {
        chooseAsTheSignsAreRefused { viewer.chooseRow(1) }

        assertSaysNothingOfTheSigns()
    }

    // The pick still waits for its playback as the new sound's signs are said: what shows stays until it comes.
    @Test
    fun aTrackOnItsWayAsTheSoundChangesKeepsWhatShows() {
        playAFile()
        // One track the file doesn't hold, so picking it takes a new playback.
        jellyscale.subtitles = { _, _ ->
            SignsFilm.IN_THE_FILE.replace(inFile(ENGLISH_DEAF, 1), notYet(ENGLISH_DEAF))
        }
        viewer.playTheFilm()
        waitForFileTrack("s2")
        viewer.openSubtitles()
        val release = holdTheReportingThread()
        viewer.chooseFrenchSound()
        compose.press(KEYCODE_DPAD_LEFT)
        val answer = CountDownLatch(1)
        jellyscale.playWaitsFor = answer
        viewer.chooseRow(2)

        release.countDown()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        compose.waitForIdle()

        assertEquals("s2", player.state.subtitleTracks.singleOrNull { it.selected }?.id)
        answer.countDown()
        viewer.sent()
    }

    @Test
    fun offHidesSignsForTheRestOfThePlay() {
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()

        chooseOff()
        viewer.sent()
        assertEquals(SubtitleChoice.Off, player.subtitleChoices.last())
        endThePlayback()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        viewer.sent()

        assertNull(jellyscale.plays.last().subtitleTrackId)
        assertEquals(2, jellyscale.plays.size)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertEquals(listOf("Off"), viewer.checked())
    }

    @Test
    fun offStaysOffAfterAndroidRebuildsTheApp() {
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()
        chooseOff()
        viewer.sent()
        val asked = jellyscale.plays.size

        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        viewer.sent()

        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertEquals(asked + 1, jellyscale.plays.size)
        assertNull(jellyscale.plays.last().subtitleTrackId)
        assertTrue(jellyscale.plays.last().json.getBoolean("subtitlesOff"))
    }

    @Test
    fun theViewersSubtitlesStayWhenTheSoundChanges() {
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        compose.waitForIdle()

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.showsText }
        compose.waitForIdle()

        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertEquals(listOf("English"), viewer.checked())
    }

    @Test
    fun offChosenWhileAnotherSoundIsOnItsWayKeepsItsSignsHidden() {
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()
        val answer = CountDownLatch(1)
        jellyscale.playWaitsFor = answer
        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        compose.press(KEYCODE_DPAD_LEFT)
        chooseOff()

        answer.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        viewer.sent()

        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertEquals(listOf("Off"), viewer.checked())
    }

    @Test
    fun offChosenJustAsAnotherSoundBringsItsSignsKeepsThemHidden() {
        chooseAsTheSoundChanges(::chooseOff)

        assertNull(player.state.subtitleTracks.singleOrNull { it.selected })
        assertEquals(listOf("Off"), viewer.checked())
    }

    @Test
    fun aTrackChosenJustAsAnotherSoundBringsItsSignsStays() {
        chooseAsTheSoundChanges { viewer.chooseRow(1) }

        assertEquals("s0", player.state.subtitleTracks.singleOrNull { it.selected }?.id)
        assertEquals(listOf("English"), viewer.checked())
    }

    @Test
    fun anotherSoundBringsItsOwnSigns() {
        oneStreamAtATime()
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        compose.waitForIdle()

        assertNull(jellyscale.plays.last().subtitleTrackId)
        assertEquals(true, jellyscale.plays.last().showSigns)
        assertEquals(listOf(FRENCH_SIGNS), viewer.checked())
        assertEquals(false, saysItCouldNotLoad())
    }

    @Test
    fun anotherSoundInTheFileBringsItsOwnSigns() {
        playAFile()
        viewer.playTheFilm()
        waitForFileTrack("s2")
        viewer.openSubtitles()

        viewer.chooseFrenchSound()
        waitForFileTrack("s4")
        compose.waitForIdle()

        assertEquals(listOf(FRENCH_SIGNS), viewer.checked())
        assertEquals(1, jellyscale.plays.size)
    }

    // The TV can't switch to French inside the file, so it is asked as a stream naming its signs, which the file lacks.
    @Test
    fun aRefusedStreamForASoundInTheFileLeavesTheFilmPlayingThoughItNamedSigns() {
        playAFile()
        jellyscale.subtitles = { _, _ ->
            SignsFilm.IN_THE_FILE.replace(inFile(FRENCH_FORCED, 4), notYet(FRENCH_FORCED))
        }
        val (english, french) = SignsFilm.FILE_AUDIO
        Players.make = { _, _ ->
            val audio = listOf(english, french.copy(supported = false))
            FakePlayer(audio = audio, subtitles = fileSubtitles).also { players += it }
        }
        jellyscale.play = {
            refusal(422, "device-cannot-play", "choose-another").takeIf { _ -> it.audioTrackId == FRENCH_SOUND }
        }
        viewer.playTheFilm()
        waitForFileTrack("s2")
        viewer.openSubtitles()

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        compose.waitForIdle()
        viewer.sent()

        assertEquals(listOf(null, null), jellyscale.plays.map { it.subtitleTrackId })
        assertEquals(listOf(true, true), jellyscale.plays.map { it.showSigns })
        val row = compose.focusedName()
        assertTrue(row, row.startsWith("French") && row.endsWith(UNAVAILABLE))
        assertEquals(emptyList<String>(), jellyscale.ends)
        assertEquals(1, players.size)
        assertFalse(player.released)
        waitForFileTrack("s2")
    }

    @Test
    fun aRefusedSoundKeepsTheSignsOfTheOnePlaying() {
        jellyscale.play = {
            refusal(422, "track-unavailable", "choose-another").takeIf { _ -> it.audioTrackId == FRENCH_SOUND }
        }
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size >= 2 }
        compose.waitForIdle()
        viewer.sent()
        compose.waitForIdle()

        assertEquals(1, players.size)
        assertEquals(true, player.showsText)
        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
    }

    @Test
    fun pictureSignsThatFailAfterTheViewerPickedAnotherTrackLeaveThePick() {
        pictureSignsOnTheStream()
        val failure = CountDownLatch(1)
        jellyscale.bitmaps.list = { asked ->
            jellyscale.bitmaps.refused(500, "failed", "retry")
                .takeIf { ENGLISH_FORCED in asked.path && failure.await(10, TimeUnit.SECONDS) }
        }
        viewer.playTheFilm()
        viewer.openSubtitles()
        repeat(8) { if (!compose.focusedName().startsWith("Japanese")) compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { player.subtitlePictures?.cues?.isNotEmpty() == true }

        failure.countDown()
        viewer.letPass(2_000)

        assertEquals(listOf("Japanese ${QuietCoastSubtitles.AS_PICTURES}"), viewer.checked())
        assertEquals(true, player.subtitlePictures?.cues?.isNotEmpty())
        assertEquals(false, saysItCouldNotLoad())
    }
}
