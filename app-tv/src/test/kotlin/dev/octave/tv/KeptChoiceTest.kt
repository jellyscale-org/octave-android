package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_FORCED
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_SOUND
import dev.octave.tv.QuietCoastSubtitles.FILM_ID
import dev.octave.tv.QuietCoastSubtitles.FRENCH
import dev.octave.tv.QuietCoastSubtitles.FRENCH_SOUND
import dev.octave.tv.QuietCoastSubtitles.SPANISH_BESIDE
import dev.octave.tv.QuietCoastSubtitles.TITLE
import dev.octave.tv.QuietCoastSubtitles.TITLE_WITHOUT_SIGNS
import dev.octave.tv.QuietCoastSubtitles.streamWithSound
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val OFF_ROW = 0
private const val FRENCH_ROW = 4

private const val SHOW_ID = "0d8c3a52-7b1e-4a4c-9c2f-6f1b2a9d4e11"

// An episode of The Harbour part-way through, whose card doesn't say which show it is of to the player.
private const val ONLY_THE_EPISODE = """{"entries":[{"episode":{"id":"9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12",""" +
    """"lastNumber":null,"name":null,"number":4,"ready":true,"seasonName":null,"seasonNumber":2,""" +
    """"seasonSpecials":false,"showName":"The Harbour"},"lengthMs":null,"positionMs":0,"show":{"id":"$SHOW_ID",""" +
    """"name":"The Harbour","poster":null,"widePicture":null,"year":2012}}],"next":null}"""

// What the viewer picks in Subtitles and audio is kept on the server for the next play of the film or show.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class KeptChoiceTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val now = AtomicLong(1_000_000)
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device
    private val viewer = SubtitleViewer(compose, players, now)
    private var firstFrameLater = false

    private fun player() =
        FakePlayer(firstFrameLater = firstFrameLater, audio = emptyList(), subtitles = emptyList())

    @Before
    fun open() {
        Players.make = { _, _ -> player().also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        jellyscale.delivery = "hls"
        app.signInToServer()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    @Test
    fun eachPickIsKeptForTheFilmWithTheOnesBefore() {
        jellyscale.title = TITLE_WITHOUT_SIGNS
        jellyscale.sound = ::streamWithSound
        compose.openAsTheAccount()
        viewer.playTheFilm()
        viewer.openSubtitles()
        assertFalse(saysKept())
        compose.onNode(panelHeard("Subtitles and audio")).assertExists()
        val listTop = listHeadingTop()

        viewer.chooseRow(FRENCH_ROW)
        waitUntilKept(FILM_ID, trackPicksOf(subtitles = FRENCH))
        waitForTheLine("The Quiet Coast")
        assertEquals(listTop, listHeadingTop(), 0f)
        waitForPlayer(2)
        viewer.chooseFrenchSound()
        waitUntilKept(FILM_ID, trackPicksOf(FRENCH_SOUND, FRENCH))
        waitForPlayer(3)
        compose.press(KEYCODE_DPAD_LEFT)
        viewer.chooseRow(OFF_ROW)
        waitUntilKept(FILM_ID, trackPicksOf(FRENCH_SOUND, off = true))
    }

    @Test
    fun anEpisodesPickIsKeptForItsShow() {
        jellyscale.continueWatching = { answer(200, ONLY_THE_EPISODE) }
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Play episode 4, Season 2, episode 4")
        compose.press(KEYCODE_DPAD_CENTER)
        waitForPlayer(1)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Off")

        compose.press(KEYCODE_DPAD_CENTER)

        waitUntilKept(SHOW_ID, trackPicksOf(off = true))
        waitForTheLine("The Harbour")
        compose.saveDeviceShot("tv-Player-KeptPicks-Episode.png")
    }

    @Test
    fun theLineNamesTheFilmWhenPlayUsedAKeptChoice() {
        jellyscale.title = TITLE_WITHOUT_SIGNS
        jellyscale.keptChoice = { """{"audio":"used","subtitles":"no-match"}""" }
        compose.openAsTheAccount()
        viewer.playTheFilm()
        viewer.openSubtitles()

        waitForTheLine("The Quiet Coast")
        compose.saveDeviceShot("tv-Player-KeptPicks.png")
    }

    @Test
    fun aPickThatIsNotSavedBringsNoLineAndPlaysOn() {
        jellyscale.title = TITLE_WITHOUT_SIGNS
        jellyscale.keptChoice = { """{"subtitles":"used"}""" }
        val refused = CountDownLatch(1)
        jellyscale.keepTracksAnswer = { empty(500).also { refused.countDown() } }
        compose.openAsTheAccount()
        viewer.playTheFilm()
        viewer.openSubtitles()
        waitForTheLine("The Quiet Coast")

        viewer.chooseRow(OFF_ROW)

        assertTrue(refused.await(TIMEOUT, TimeUnit.MILLISECONDS))
        compose.waitUntil(TIMEOUT) { !saysKept() }
        assertTrue(players.last().state.playWhenReady)
    }

    @Test
    fun keptSubtitlesThatAreNotSentSayWhatShowsInstead() {
        jellyscale.title = TITLE_WITHOUT_SIGNS
        jellyscale.namesSubtitles = { FRENCH }
        playWithSpanishNotSent()

        waitForNotice("Showing French subtitles.")
        viewer.openSubtitles()
        assertEquals(listOf("French"), viewer.checked())
        assertTrue(compose.onAllNodes(hasContentDescription("Spanish Couldn’t load")).fetchSemanticsNodes().isNotEmpty())
        assertFalse(saysKept())
        assertTrue(jellyscale.trackPicks.isEmpty())
    }

    @Test
    fun keptSubtitlesThatAreNotSentSayThatOnlySignsShow() {
        jellyscale.title = TITLE
        jellyscale.namesSubtitles = { ENGLISH_FORCED }
        playWithSpanishNotSent()

        waitForNotice("Only signs and foreign words will show.")
    }

    @Test
    fun keptSubtitlesThatAreNotSentSayThatNoneShow() {
        jellyscale.title = TITLE_WITHOUT_SIGNS
        playWithSpanishNotSent()

        waitForNotice("Subtitles are off.")
    }

    @Test
    fun keptTracksTheFilmLacksSayNothing() {
        jellyscale.title = TITLE_WITHOUT_SIGNS
        jellyscale.keptChoice = { """{"audio":"no-match","subtitles":"no-match"}""" }
        compose.openAsTheAccount()
        viewer.playTheFilm()
        viewer.letPass(2_000)
        assertFalse(saysWords("Couldn’t"))

        viewer.openSubtitles()
        assertFalse(saysKept())
    }

    // The sound's notice waits for the film to open, and the subtitles' for the sound's, each with its own time.
    @Test
    fun aKeptSoundThatIsNotSentSaysWhatPlaysOnceTheFilmOpensAndThenTheSubtitlesSayTheirs() {
        firstFrameLater = true
        jellyscale.title = TITLE_WITHOUT_SIGNS
        jellyscale.sound = ::streamWithSound
        jellyscale.namesAudio = { ENGLISH_SOUND }
        jellyscale.keptChoice = {
            """{"audio":"not-delivered","audioTrackId":"$FRENCH_SOUND","subtitles":"not-delivered",""" +
                """"subtitleTrackId":"$SPANISH_BESIDE"}"""
        }
        compose.openAsTheAccount()
        viewer.playTheFilm()
        players.last().buffer(loading = true)
        viewer.letPass(8_000)
        assertFalse(saysWords("Couldn’t"))

        players.last().showFirstFrame()
        compose.waitUntil(TIMEOUT) { saysWords("Couldn’t play French") }
        assertTrue(saysWords("Playing English"))
        viewer.letPass(5_000)
        assertTrue(saysWords("Couldn’t play French"))
        assertFalse(saysWords("Couldn’t load Spanish"))

        viewer.letPass(2_000)
        assertFalse(saysWords("Couldn’t play French"))
        assertTrue(saysWords("Couldn’t load Spanish"))
        viewer.openSubtitles()
        assertFalse(saysKept())
        val frenchSound = hasContentDescription("French", substring = true) and
            hasContentDescription("Couldn’t play on this TV", substring = true)
        compose.onNode(frenchSound).assertIsNotSelected()
        assertTrue(jellyscale.trackPicks.isEmpty())
    }

    private fun playWithSpanishNotSent() {
        jellyscale.keptChoice = { """{"subtitles":"not-delivered","subtitleTrackId":"$SPANISH_BESIDE"}""" }
        compose.openAsTheAccount()
        viewer.playTheFilm()
    }

    private fun waitForNotice(secondLine: String) = compose.waitUntil(TIMEOUT) {
        compose.hasWords("Couldn’t load Spanish subtitles.") && compose.hasWords(secondLine)
    }

    // On screen, and heard as part of the panel's name as it opens.
    private fun waitForTheLine(title: String) = compose.waitUntil(TIMEOUT) {
        val heard = panelHeard("Subtitles and audio. Kept for $title")
        compose.hasWords("Kept for $title") && compose.onAllNodes(heard).fetchSemanticsNodes().isNotEmpty()
    }

    private fun panelHeard(name: String) = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, name)

    private fun listHeadingTop(): Float = compose.onNode(hasText("Audio")).fetchSemanticsNode().boundsInRoot.top

    private fun saysKept() = saysWords("Kept for")

    private fun saysWords(words: String) =
        compose.onAllNodes(hasText(words, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun waitUntilKept(titleId: String, picks: String) =
        compose.waitUntil(TIMEOUT) { jellyscale.trackPicks[titleId] == picks }

    private fun waitForPlayer(count: Int) {
        compose.waitUntil(TIMEOUT) { players.size == count && players.last().media != null }
        compose.waitForIdle()
    }
}
