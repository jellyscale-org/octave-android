package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.player.SubtitleChoice
import dev.octave.tv.QuietCoastSubtitles.ENGLISH
import dev.octave.tv.QuietCoastSubtitles.FRENCH_SOUND
import dev.octave.tv.QuietCoastSubtitles.NOT_LOADED
import dev.octave.tv.QuietCoastSubtitles.TITLE
import dev.octave.tv.QuietCoastSubtitles.refusal
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// What shows while a new playback's subtitle loads, from a file beside the stream: the film plays on in the player
// before it, whatever brought the new playback (a subtitle pick, an audio pick or the server ending the one before),
// and the new one takes over where the film has reached, with what the viewer chose meanwhile.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SubtitleHoldsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val now = AtomicLong(1_000_000)
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device
    private val subtitleWaitBefore = ServerPlaying.subtitleWaitMs
    private val viewer = SubtitleViewer(compose, players, now)

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = emptyList(), subtitles = emptyList()).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        jellyscale.takesSubtitlePick = true
        jellyscale.title = TITLE
        jellyscale.delivery = "hls"
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        ServerPlaying.subtitleWaitMs = subtitleWaitBefore
        app.server.close()
    }

    // While the new playback's text loads, the film plays on in the playback before it, its subtitle still showing,
    // and that playback keeps reporting. The new one takes over at the place the film has reached.
    @Test
    fun theSubtitleShowingStaysUntilTheNewTextIsReady() {
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held

        viewer.chooseRow(4)
        compose.waitUntil(TIMEOUT) { jellyscale.subtitleTexts.size == 2 }
        viewer.moveOn(10_000)
        assertEquals(2, players.size)
        assertFalse(player.released)
        assertEquals(listOf("English"), viewer.checked())
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(2)}/reports", jellyscale.reports.last().path)
        assertEquals(1, jellyscale.ends.size)

        held.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 3 }
        compose.waitForIdle()
        assertEquals(SERVER_PLACE_MS + 10_000, player.media?.startPositionMs)
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(2)}", jellyscale.ends.last().path)
        assertEquals(listOf("French"), viewer.checked())
    }

    // A sound picked while a subtitle from beside the stream shows: the new Play asks for both, and the new player
    // starts with the subtitle's text, still checked.
    @Test
    fun aSoundPickKeepsTheSubtitleShowing() {
        jellyscale.takesAudioPick = true
        jellyscale.sound = QuietCoastSubtitles::streamWithSound
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()

        val pick = jellyscale.plays.last()
        assertEquals(FRENCH_SOUND, pick.audioTrackId)
        assertEquals(ENGLISH, pick.subtitleTrackId)
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
        assertEquals(ONE_CUE, player.media?.subtitleText?.text)
        assertEquals(listOf("English"), viewer.checked())
    }

    // The same, with the new playback's text not loading: the film plays on in French with subtitles off, the row
    // says so, and nothing says the film couldn't play.
    @Test
    fun aSoundPickWhoseSubtitleDoesntLoadPlaysWithSubtitlesOff() {
        jellyscale.takesAudioPick = true
        jellyscale.sound = QuietCoastSubtitles::streamWithSound
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        jellyscale.subtitleText = { refusal(500, "failed") }
        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()

        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertNull(player.media?.subtitleText)
        assertEquals(listOf("Off"), viewer.checked())
        compose.onNode(hasContentDescription("English $NOT_LOADED")).assertExists()
        assertFalse(compose.hasWords("This device couldn’t play this film"))
    }

    // An audio pick while a subtitle from beside the stream shows: the new playback waits for its subtitle while the
    // film plays on in the one before, which keeps reporting; a pause meanwhile holds. The new one then starts where
    // the film has reached, paused, with the subtitle.
    @Test
    fun anAudioPickWaitsForItsSubtitleWhileTheFilmPlaysOn() {
        jellyscale.takesAudioPick = true
        jellyscale.sound = QuietCoastSubtitles::streamWithSound
        pickEnglish()
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { jellyscale.subtitleTexts.size == 2 }
        viewer.moveOn(10_000)
        compose.press(KEYCODE_MEDIA_PLAY_PAUSE)
        viewer.sent()
        assertEquals(2, players.size)
        assertFalse(player.released)
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(2)}/reports", jellyscale.reports.last().path)
        assertEquals(1, jellyscale.ends.size)

        held.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertEquals(SERVER_PLACE_MS + 10_000, player.media?.startPositionMs)
        assertFalse(player.state.playWhenReady)
        assertEquals(ONE_CUE, player.media?.subtitleText?.text)
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(2)}", jellyscale.ends.last().path)
        assertEquals(listOf("English"), viewer.checked())
    }

    // Off while an audio pick's subtitle loads: the new sound still plays, from where the film is, with subtitles off
    // and no note.
    @Test
    fun offWhileAnAudioPicksSubtitleLoadsPlaysTheSoundWithSubtitlesOff() {
        jellyscale.takesAudioPick = true
        jellyscale.sound = QuietCoastSubtitles::streamWithSound
        pickEnglish()
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { jellyscale.subtitleTexts.size == 2 }
        compose.press(KEYCODE_DPAD_LEFT)
        viewer.chooseRow(0)
        viewer.sent()
        assertEquals(SubtitleChoice.Off, player.subtitleChoices.last())

        held.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertNull(player.media?.subtitleText)
        assertEquals(listOf("Off"), viewer.checked())
        compose.onNode(hasContentDescription(NOT_LOADED, substring = true)).assertDoesNotExist()
    }

    // The server ends the playback while its subtitle shows: the Play that replaces it waits for its subtitle while the
    // player goes on, then starts where the film has reached since, not where that Play answered.
    @Test
    fun aRestartWaitsForItsSubtitleThenStartsWhereTheFilmIs() {
        pickEnglish()
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held
        val ended = jellyscale.playbackId(2)
        jellyscale.report = { sent -> if (ended in sent.path) answer(410, PLAYBACK_ENDED) else empty(204) }

        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 && jellyscale.subtitleTexts.size == 2 }
        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        viewer.moveOn(5_000)
        assertEquals(2, players.size)
        assertFalse(player.released)
        val reached = player.position

        held.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        assertEquals(reached, player.media?.startPositionMs)
        assertEquals(ONE_CUE, player.media?.subtitleText?.text)
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
    }

    // The first Play of a viewing that carries a pick has no player yet while its text loads. The server ends that
    // playback meanwhile: no player is made on the ended link, and the Play that replaces it starts once its own text
    // is in.
    @Test
    fun aFirstPlayEndedWhileItsSubtitleLoadsNeverReachesThePlayer() {
        pickEnglish()
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held
        val ended = jellyscale.playbackId(3)
        jellyscale.report = { sent -> if (ended in sent.path) answer(410, PLAYBACK_ENDED) else empty(204) }

        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 && jellyscale.subtitleTexts.size == 2 }
        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 4 }
        // The replacement is heard while the first load is still out.
        compose.waitUntil(TIMEOUT) { jellyscale.subtitleTexts.size == 3 }
        assertEquals(2, players.size)

        held.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        assertEquals(3, players.size)
        assertTrue(player.media?.link.orEmpty().contains(jellyscale.folderPath(4)))
        // Where the film was is kept: the replacement is asked for it and starts there.
        assertEquals(SERVER_PLACE_MS, jellyscale.plays.last().json.getLong("startMs"))
        assertEquals(SERVER_PLACE_MS, player.media?.startPositionMs)
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
    }

    // The first Play's text is still loading when the film's own wait for a first picture would have run out: the film
    // is not given up on while only the subtitle is awaited, so its playback is not ended and no message stops it. It
    // starts on that same playback when the text is in.
    @Test
    fun aFirstPlayIsNotGivenUpOnWhileOnlyItsSubtitleIsAwaited() {
        pickEnglish()
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held
        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 && jellyscale.subtitleTexts.size == 2 }
        val endedBefore = jellyscale.ends.size

        compose.mainClock.advanceTimeBy(20_000)
        compose.waitForIdle()
        viewer.sent()
        assertEquals(endedBefore, jellyscale.ends.size)
        assertEquals(2, players.size)

        held.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        assertTrue(player.media?.link.orEmpty().contains(jellyscale.folderPath(3)))
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
        assertEquals(endedBefore, jellyscale.ends.size)
    }

    // The first Play's text doesn't load: the film plays with subtitles off, and the row says so.
    @Test
    fun aFirstPlayWhoseSubtitleFailsPlaysWithSubtitlesOff() {
        pickEnglish()
        jellyscale.subtitleText = { refusal(500, "failed") }

        rebuildAndOpenSubtitles()
        assertOffWithTheNote()
    }

    // The first Play's text takes longer than the wait allows: the same.
    @Test
    fun aFirstPlayWhoseSubtitleTimesOutPlaysWithSubtitlesOff() {
        pickEnglish()
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held
        ServerPlaying.subtitleWaitMs = 500

        rebuildAndOpenSubtitles()
        assertOffWithTheNote()
        held.countDown()
    }

    // The wait for a subtitle doesn't push back the new playback's reports: the first is due as often as Play asked,
    // counted from Play's answer.
    @Test
    fun theFirstReportIsDueFromPlaysAnswerNotFromTheSubtitleLoading() {
        viewer.playTheFilm()
        viewer.openSubtitles()
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { jellyscale.subtitleTexts.size == 1 }

        // The subtitle takes six seconds; the server asks for a report every ten.
        viewer.moveOn(6_000)
        held.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        val newReports = "$PLAYBACKS/${jellyscale.playbackId(2)}/reports"
        val opened = jellyscale.reports.count { it.path == newReports }

        viewer.moveOn(3_000)
        assertEquals(opened, jellyscale.reports.count { it.path == newReports })
        viewer.moveOn(1_000)
        assertEquals(opened + 1, jellyscale.reports.count { it.path == newReports })
    }

    // English from beside the stream plays, in a second playback, with the panel open on it.
    private fun pickEnglish() {
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
    }

    // Android rebuilds the app, so the pick is asked again as the first Play, and Subtitles and audio opens from the
    // band it waits on.
    private fun rebuildAndOpenSubtitles() {
        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        viewer.waitForTracks()
    }

    private fun assertOffWithTheNote() {
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertNull(player.media?.subtitleText)
        assertEquals(listOf("Off"), viewer.checked())
        compose.onNode(hasContentDescription("English $NOT_LOADED")).assertExists()
        assertFalse(compose.hasWords("This device couldn’t play this film"))
    }
}
