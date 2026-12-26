package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementSubtitles
import dev.octave.playback.Clock
import dev.octave.player.SubtitleChoice
import dev.octave.tv.QuietCoastSubtitles.AS_PICTURES
import dev.octave.tv.QuietCoastSubtitles.FRENCH
import dev.octave.tv.QuietCoastSubtitles.JAPANESE_PICTURES
import dev.octave.tv.QuietCoastSubtitles.TITLE
import dev.octave.tv.QuietCoastSubtitles.UNAVAILABLE
import dev.octave.tv.QuietCoastSubtitles.offered
import dev.octave.tv.QuietCoastSubtitles.refusal
import dev.octave.tv.QuietCoastSubtitles.track
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Play refuses a subtitle track as one it can't deliver. That turns subtitles off only while the track is still what
// the viewer wants; whatever they have chosen since goes on.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SubtitleRefusalsTest {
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

    // French is pictures here too, and only Japanese comes with the playback.
    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = emptyList(), subtitles = emptyList()).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = {
            DeviceStatement(
                delivery = listOf("file", "hls"),
                subtitles = DeviceStatementSubtitles(listOf("bitmap-cues-png"), listOf("webvtt")),
            )
        }
        jellyscale.takesSubtitlePick = true
        jellyscale.title = TITLE.replace(track(FRENCH, "fre"), track(FRENCH, "fre", "hdmv_pgs_subtitle", text = false))
        jellyscale.delivery = "hls"
        jellyscale.placeMs = 4_000
        jellyscale.subtitles = { _, folder -> "[${offered(JAPANESE_PICTURES, folder)}]" }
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

    private fun showsJapanese() {
        compose.waitUntil(TIMEOUT) { player.subtitlePictures?.cues?.isNotEmpty() == true }
        compose.waitForIdle()
        assertEquals(listOf("Japanese $AS_PICTURES"), viewer.checked())
    }

    private fun waitForRow(name: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasContentDescription(name)).fetchSemanticsNodes().isNotEmpty()
    }

    // French needs a new Play. Before its answer comes the viewer chooses Japanese, which shows at once: the refusal of
    // French leaves it showing, and marks only French.
    @Test
    fun aRefusalAfterANewerPickLeavesThatPickShowing() {
        val chosenAgain = CountDownLatch(1)
        jellyscale.play = { sent ->
            if (sent.subtitleTrackId == FRENCH) {
                chosenAgain.await(TIMEOUT, TimeUnit.MILLISECONDS)
                refusal(422, "track-unavailable", "choose-another")
            } else {
                null
            }
        }
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(FRENCH_ROW)
        viewer.chooseRow(JAPANESE_ROW)
        showsJapanese()
        chosenAgain.countDown()
        waitForRow("French $UNAVAILABLE $AS_PICTURES")

        showsJapanese()
        assertEquals(SubtitleChoice.Pictures, player.subtitleChoices.last())
        assertEquals(1, players.size)

        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size >= 3 }
        assertEquals(JAPANESE_PICTURES, jellyscale.plays[2].subtitleTrackId)
    }

    // The track that shows is refused as the film starts again, with no new pick on its way: the film goes on with
    // subtitles off, and says why.
    @Test
    fun aRefusalOfTheTrackShowingAsTheFilmStartsAgainTurnsSubtitlesOff() {
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(JAPANESE_ROW)
        showsJapanese()
        compose.press(KEYCODE_BACK)
        theNextPlayRefusesTheTrack(ended = 1)
        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { compose.hasWords("Couldn’t load Japanese subtitles.") }

        assertEquals(listOf(null, JAPANESE_PICTURES, null), jellyscale.plays.map { it.subtitleTrackId })
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertNull(player.subtitlePictures)
    }

    // The same for a text subtitle, which came in a playback of its own.
    @Test
    fun aRefusalOfTheTextShowingAsTheFilmStartsAgainTurnsSubtitlesOff() {
        jellyscale.subtitles = null
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(ENGLISH_ROW)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
        assertEquals(listOf("English"), viewer.checked())
        theNextPlayRefusesTheTrack(ended = 2)
        viewer.moveOn(10_000)
        waitForRow("English $UNAVAILABLE")

        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        assertEquals(listOf("Off"), viewer.checked())
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
    }

    // The server ends the playback that shows, the `ended`th, and has stopped delivering any track by its id.
    private fun theNextPlayRefusesTheTrack(ended: Int) {
        jellyscale.play = { sent -> sent.subtitleTrackId?.let { refusal(422, "track-unavailable", "choose-another") } }
        jellyscale.report = { sent ->
            if (jellyscale.playbackId(ended) in sent.path) answer(410, PLAYBACK_ENDED) else empty(204)
        }
    }
}

private const val ENGLISH_ROW = 1
private const val FRENCH_ROW = 4
private const val JAPANESE_ROW = 5
