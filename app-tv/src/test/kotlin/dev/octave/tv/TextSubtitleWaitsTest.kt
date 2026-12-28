package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.QuietCoastSubtitles.ENGLISH
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_FORCED
import dev.octave.tv.QuietCoastSubtitles.LOADING
import dev.octave.tv.QuietCoastSubtitles.NOT_LOADED
import dev.octave.tv.QuietCoastSubtitles.TITLE
import dev.octave.tv.QuietCoastSubtitles.UNAVAILABLE
import dev.octave.tv.QuietCoastSubtitles.refusal
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val ENGLISH_ROW = 1
private const val FRENCH_ROW = 4
private const val OTHER_VERSION = "1f9c7b30-6a2d-4e51-b0c4-8d3e5f6a7b21"
private const val STILL_LOADING = "English subtitles are still loading."
private const val LATE_CUE = "WEBVTT\n\n01:40.000 --> 01:42.000\nThe mast is down.\n"

// Text subtitles the server is still reading from the film: the film never waits for them, the app asks again for as
// long as the server says it is reading, and every other answer ends the wait.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class TextSubtitleWaitsTest {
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
        app.server.close()
    }

    @Test
    fun aFirstPickShowsOnceTheServerHasReadTheTrack() {
        readingFor(answers = 3)
        viewer.playTheFilm()
        pickEnglish()

        compose.waitUntil(TIMEOUT) { viewer.letPass(500); player.showsText }
        assertEquals(4, jellyscale.subtitleTexts.size)
        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertEquals(listOf("English"), viewer.checked())
        assertTrue(player.state.playWhenReady)
    }

    @Test
    fun aFilmStartingWithTextAlreadyChosenDoesNotWaitForIt() {
        val held = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = held
        jellyscale.namesSubtitles = { ENGLISH }
        viewer.playTheFilm()

        // The film plays while the text is still unanswered.
        assertNull(player.subtitleText)
        assertTrue(player.state.playWhenReady)
        held.countDown()
        compose.waitUntil(TIMEOUT) { viewer.letPass(500); player.showsText }
    }

    @Test
    fun aWaitSaysItIsLoadingAndGivesUpAfterAMinute() {
        jellyscale.subtitleText = { stillReading() }
        viewer.playTheFilm()
        pickEnglish()

        viewer.letPass(3_000)
        assertEquals(listOf("English $LOADING"), viewer.checked())
        viewer.letPass(47_000)
        assertEquals(listOf("English $LOADING"), viewer.checked())
        viewer.letPass(14_000)
        assertEquals(listOf("Off"), viewer.checked())
        assertTrue(rowSays(NOT_LOADED))
        assertTrue(player.state.playWhenReady)
    }

    @Test
    fun aLongWaitIsSaidOnceWithThePanelClosed() {
        jellyscale.subtitleText = { stillReading() }
        viewer.playTheFilm()
        pickEnglish()
        compose.press(KEYCODE_BACK)

        viewer.letPass(9_000)
        assertFalse(compose.hasWords(STILL_LOADING))
        viewer.letPass(1_500)
        assertTrue(compose.hasWords(STILL_LOADING))
        viewer.letPass(6_500)
        assertFalse(compose.hasWords(STILL_LOADING))
    }

    @Test
    fun signsThatShowByThemselvesWaitInSilence() {
        jellyscale.subtitleText = { stillReading() }
        jellyscale.namesSubtitles = { ENGLISH_FORCED }
        viewer.playTheFilm()

        viewer.letPass(12_000)
        assertTrue(jellyscale.subtitleTexts.size > 1)
        assertFalse(compose.hasWords(STILL_LOADING))
    }

    @Test
    fun a503WithNoRetryAfterFailsAtAboutTenSeconds() =
        failsAtAboutTenSeconds(refusal(503, "unavailable"))

    @Test
    fun aServerErrorFailsAtAboutTenSeconds() = failsAtAboutTenSeconds(refusal(500, "failed"))

    private fun failsAtAboutTenSeconds(answer: MockResponse) {
        jellyscale.subtitleText = { answer }
        viewer.playTheFilm()
        pickEnglish()

        viewer.letPass(8_000)
        assertEquals(listOf("English $LOADING"), viewer.checked())
        viewer.letPass(4_000)
        assertEquals(listOf("Off"), viewer.checked())
        assertTrue(rowSays(NOT_LOADED))
    }

    @Test
    fun aTrackTheServerCannotGiveFailsAtOnce() {
        jellyscale.subtitleText = { refusal(422, "track-unavailable", "choose-another") }
        viewer.playTheFilm()
        pickEnglish()

        compose.waitUntil(TIMEOUT) { viewer.letPass(500); rowSays(UNAVAILABLE) }
        assertEquals(listOf("Off"), viewer.checked())
        assertEquals(1, jellyscale.subtitleTexts.size)
    }

    @Test
    fun textThatIsNotWebVttSaysItCouldNotLoad() {
        jellyscale.subtitleText = { answer(200, "<html>Service unavailable</html>") }
        viewer.playTheFilm()
        pickEnglish()

        compose.waitUntil(TIMEOUT) { viewer.letPass(500); rowSays(NOT_LOADED) }
        assertEquals(listOf("Off"), viewer.checked())
        assertEquals(1, jellyscale.subtitleTexts.size)
        assertTrue(player.state.playWhenReady)
    }

    @Test
    fun offEndsTheWait() {
        jellyscale.subtitleText = { stillReading() }
        viewer.playTheFilm()
        pickEnglish()
        viewer.letPass(3_000)

        viewer.chooseRow(0)
        viewer.letPass(1_500)
        val asked = jellyscale.subtitleTexts.size
        viewer.letPass(5_000)
        assertEquals(asked, jellyscale.subtitleTexts.size)
        assertEquals(listOf("Off"), viewer.checked())
    }

    @Test
    fun anotherPickEndsTheWaitForTheFirst() {
        val english = jellyscale.folderPath(2)
        jellyscale.subtitleText = { sent -> if (sent.path.startsWith(english)) stillReading() else cueAnswer() }
        viewer.playTheFilm()
        pickEnglish()
        viewer.letPass(3_000)

        viewer.chooseRow(FRENCH_ROW)
        compose.waitUntil(TIMEOUT) { viewer.letPass(500); player.showsText }
        val askedOfEnglish = askedIn(english)
        viewer.letPass(5_000)
        assertEquals(askedOfEnglish, askedIn(english))
        assertEquals(listOf("French"), viewer.checked())
    }

    @Test
    fun seekingWhileTheTextIsReadDoesNotHoldTheFilm() {
        val ready = AtomicInteger()
        jellyscale.subtitleText = { if (ready.get() == 0) stillReading() else cueAnswer() }
        viewer.playTheFilm()
        pickEnglish()
        compose.press(KEYCODE_BACK)
        val playing = player
        val seeks = player.seeks
        val before = player.position
        val plays = jellyscale.plays.size

        compose.press(KEYCODE_MEDIA_FAST_FORWARD)
        viewer.letPass(2_000)
        assertEquals(seeks + 1, player.seeks)
        assertNotEquals(before, player.position)
        assertTrue(player.state.playWhenReady)
        ready.set(1)
        compose.waitUntil(TIMEOUT) { viewer.letPass(500); player.showsText }
        assertEquals(playing, player)
        assertEquals(plays, jellyscale.plays.size)
    }

    @Test
    fun anAudioPickShowsTheTextAlreadyReadOnTheNewPlaybacksClock() {
        val first = jellyscale.folderPath(2)
        jellyscale.streamStartMs = { number -> if (number < 3) 0 else 4_000 }
        jellyscale.subtitleText = { sent -> if (sent.path.startsWith(first)) answer(200, LATE_CUE) else stillReading() }
        viewer.playTheFilm()
        pickEnglish()
        compose.waitUntil(TIMEOUT) { viewer.letPass(500); player.showsText }
        assertEquals(100_000L, player.subtitleText?.nextChangeAfter(0))
        val before = players.size

        viewer.chooseFrenchSound()

        compose.waitUntil(TIMEOUT) { viewer.letPass(500); players.size > before && player.showsText }
        assertEquals(96_000L, player.subtitleText?.nextChangeAfter(0))

        // Nothing is waited for, so no limit ends or remarks on what was carried over.
        viewer.letPass(61_000)
        assertTrue(player.showsText)
        assertEquals(listOf("English"), viewer.checked())
        assertFalse(rowSays(QuietCoastSubtitles.LOADING))
        assertFalse(rowSays(QuietCoastSubtitles.NOT_LOADED))
        assertEquals(1, jellyscale.subtitleTexts.size)
    }

    @Test
    fun textStillBeingReadIsAskedForOnTheNewPlaybacksLink() {
        val ready = AtomicInteger()
        jellyscale.subtitleText = { if (ready.get() == 0) stillReading() else cueAnswer() }
        viewer.playTheFilm()
        pickEnglish()
        viewer.letPass(3_000)

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { viewer.letPass(500); askedIn(jellyscale.folderPath(3)) > 0 }
        ready.set(1)

        compose.waitUntil(TIMEOUT) { viewer.letPass(500); player.showsText }
    }

    @Test
    fun aPlaybackOfAnotherVersionAsksForItsOwnText() {
        jellyscale.versionOf = { number -> if (number < 3) "7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69" else OTHER_VERSION }
        viewer.playTheFilm()
        pickEnglish()
        compose.waitUntil(TIMEOUT) { viewer.letPass(500); player.showsText }

        viewer.chooseFrenchSound()

        compose.waitUntil(TIMEOUT) { viewer.letPass(500); askedIn(jellyscale.folderPath(3)) == 1 }
    }

    @Test
    fun offLetsTheReadTextGoSoTheSameTrackIsAskedForAgain() {
        viewer.playTheFilm()
        pickEnglish()
        compose.waitUntil(TIMEOUT) { viewer.letPass(500); player.showsText }

        viewer.chooseRow(0)
        viewer.chooseRow(ENGLISH_ROW)

        compose.waitUntil(TIMEOUT) { viewer.letPass(500); jellyscale.subtitleTexts.size == 2 && player.showsText }
    }

    private fun pickEnglish() {
        viewer.openSubtitles()
        viewer.chooseRow(ENGLISH_ROW)
        compose.waitUntil(TIMEOUT) { viewer.letPass(500); jellyscale.subtitleTexts.isNotEmpty() }
    }

    private fun readingFor(answers: Int) {
        val asked = AtomicInteger()
        jellyscale.subtitleText = { if (asked.incrementAndGet() <= answers) stillReading() else cueAnswer() }
    }

    private fun stillReading() = refusal(503, "unavailable").newBuilder().addHeader("Retry-After", "1").build()

    private fun cueAnswer() = MockResponse.Builder().code(200).body(ONE_CUE).build()

    private fun askedIn(folder: String) = jellyscale.subtitleTexts.count { it.path.startsWith(folder) }

    private fun rowSays(note: String) =
        compose.onAllNodes(hasContentDescription("English $note", substring = true)).fetchSemanticsNodes().isNotEmpty()
}
