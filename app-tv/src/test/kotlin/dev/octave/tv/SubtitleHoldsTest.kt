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
import dev.octave.tv.QuietCoastSubtitles.TITLE_WITHOUT_SIGNS
import dev.octave.tv.QuietCoastSubtitles.refusal
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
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

// A new playback with a subtitle from a file beside the stream takes over at once, whatever brought it (a subtitle
// pick, an audio pick or the server ending the one before), with what the viewer chose meanwhile, and its lines show
// when they come.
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
    private val viewer = SubtitleViewer(compose, players, now)

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = emptyList(), subtitles = emptyList()).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        jellyscale.title = TITLE_WITHOUT_SIGNS
        jellyscale.delivery = "hls"
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    // Another subtitle picked while one shows: the film goes on in the new playback from where it was, the old lines
    // are gone and the new ones show once they come.
    @Test
    fun anotherPickTakesOverAtOnceAndItsLinesFollow() {
        pickEnglish()
        compose.waitUntil(TIMEOUT) { player.showsText }
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held

        viewer.chooseRow(4)
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        assertFalse(player.showsText)
        assertTrue(player.state.playWhenReady)
        assertEquals(SERVER_PLACE_MS, player.media?.startPositionMs)
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(2)}", jellyscale.ends.last().path)
        assertEquals(listOf("French"), viewer.checked())

        held.countDown()
        compose.waitUntil(TIMEOUT) { player.showsText }
    }

    // A sound picked while a subtitle from beside the stream shows: the new Play asks for both, and the new player
    // shows the subtitle's text again, still checked.
    @Test
    fun aSoundPickKeepsTheSubtitleShowing() {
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
        compose.waitUntil(TIMEOUT) { player.showsText }
        assertEquals(listOf("English"), viewer.checked())
    }

    // The same, with the text still being read and the new playback's not loading: the film plays on in French with
    // subtitles off, the row says so, and nothing says the film couldn't play.
    @Test
    fun aSoundPickWhoseSubtitleDoesntLoadPlaysWithSubtitlesOff() {
        jellyscale.sound = QuietCoastSubtitles::streamWithSound
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held
        pickEnglish()
        jellyscale.subtitleText = { refusal(500, "failed") }

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        held.countDown()
        viewer.letPass(12_000)

        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertOffWithTheNote()
    }

    // An audio pick while a subtitle from beside the stream shows: the new sound plays at once, paused if the viewer
    // paused, and the subtitle follows.
    @Test
    fun anAudioPickPlaysAtOnceAndItsSubtitleFollows() {
        jellyscale.sound = QuietCoastSubtitles::streamWithSound
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held
        pickEnglish()
        compose.press(KEYCODE_MEDIA_PLAY_PAUSE)

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertFalse(player.state.playWhenReady)
        assertFalse(player.showsText)

        held.countDown()
        compose.waitUntil(TIMEOUT) { player.showsText }
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(2)}", jellyscale.ends.last().path)
        assertEquals(listOf("English"), viewer.checked())
    }

    // Off while an audio pick's subtitle loads: the new sound plays on with subtitles off and no note, and the text
    // that comes afterward never shows.
    @Test
    fun offWhileAnAudioPicksSubtitleLoadsStaysOff() {
        jellyscale.sound = QuietCoastSubtitles::streamWithSound
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held
        pickEnglish()

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 3 && jellyscale.subtitleTexts.size == 2 }
        compose.press(KEYCODE_DPAD_LEFT)
        viewer.chooseRow(0)
        viewer.sent()
        assertEquals(SubtitleChoice.Off, player.subtitleChoices.last())

        held.countDown()
        viewer.letPass(2_000)
        assertFalse(player.showsText)
        assertNull(player.subtitleText)
        assertEquals(listOf("Off"), viewer.checked())
        compose.onNode(hasContentDescription(NOT_LOADED, substring = true)).assertDoesNotExist()
    }

    // The server ends the playback while its subtitle shows: the Play that replaces it starts where the film has
    // reached, with the text already read, which isn't asked for again.
    @Test
    fun aRestartPlaysAtOnceWithTheTextAlreadyRead() {
        pickEnglish()
        compose.waitUntil(TIMEOUT) { player.showsText }
        val ended = jellyscale.playbackId(2)
        jellyscale.report = { sent -> if (ended in sent.path) answer(410, PLAYBACK_ENDED) else empty(204) }

        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        compose.waitUntil(TIMEOUT) { player.showsText }
        assertEquals(1, jellyscale.subtitleTexts.size)
    }

    // The server ends a playback whose text is still being read: the replacement reads its own, and only that shows.
    @Test
    fun textReadForAnEndedPlaybackNeverShows() {
        pickEnglish()
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held
        val ended = jellyscale.playbackId(3)
        jellyscale.report = { sent -> if (ended in sent.path) answer(410, PLAYBACK_ENDED) else empty(204) }

        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 3 && jellyscale.subtitleTexts.size == 2 }
        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { players.size == 4 && player.media != null }
        compose.waitForIdle()
        assertTrue(player.media?.link.orEmpty().contains(jellyscale.folderPath(4)))
        assertNull(player.subtitleText)

        held.countDown()
        compose.waitUntil(TIMEOUT) { player.showsText }
        assertTrue(jellyscale.subtitleTexts.last().path.startsWith(jellyscale.folderPath(4)))
    }

    // The first Play's text doesn't load: the film plays with subtitles off, and the row says so.
    @Test
    fun aFirstPlayWhoseSubtitleFailsPlaysWithSubtitlesOff() {
        pickEnglish()
        jellyscale.subtitleText = { refusal(500, "failed") }

        rebuildAndOpenSubtitles()
        viewer.letPass(12_000)
        assertOffWithTheNote()
    }

    // The first Play's text gets no answer at all: the same.
    @Test
    fun aFirstPlayWhoseSubtitleTimesOutPlaysWithSubtitlesOff() {
        pickEnglish()
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held

        rebuildAndOpenSubtitles()
        viewer.letPass(12_000)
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
    // The server moves the film to another version while a subtitle pick's Play is still out. A sound picked then gives
    // that subtitle up, as the version moved to has no such track, and the film goes on with the sound.
    @Test
    fun aSoundPickAfterTheFilmMovedUnderASubtitlePickStillPlays() {
        app.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath.endsWith("/delivery")) answer(200, movedTo(FRENCH_SOUND))
                else jellyscale.dispatch(request)
        }
        jellyscale.sound = QuietCoastSubtitles::streamWithSound
        viewer.playTheFilm()
        viewer.openSubtitles()
        jellyscale.report = { MockResponse.Builder().code(204).addHeader("Jellyscale-Delivery-Revision", "1").build() }
        val slow = CountDownLatch(1)
        jellyscale.playWaitsFor = slow
        viewer.chooseRow(1)
        // Pausing reports at once, behind that Play, and the sound is picked behind the report.
        compose.press(KEYCODE_MEDIA_PLAY_PAUSE)
        viewer.chooseFrenchSound()
        slow.countDown()

        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }

        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertNull(jellyscale.plays.last().subtitleTrackId)
    }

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
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        viewer.waitForTracks()
    }

    private fun assertOffWithTheNote() {
        assertEquals(SubtitleChoice.Off, player.subtitleChoices.lastOrNull() ?: player.media?.subtitles)
        assertFalse(player.showsText)
        assertEquals(listOf("Off"), viewer.checked())
        compose.onNode(hasContentDescription("English $NOT_LOADED")).assertExists()
        assertFalse(compose.hasWords("Octave couldn’t tell why. Try again, or choose something else."))
    }
}
