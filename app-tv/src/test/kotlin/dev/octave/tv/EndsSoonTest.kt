package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import mockwebserver3.MockResponse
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

private const val ENDS_SOON = "Jellyscale-Ends-Soon"
private const val CONVERSION_STOPPED = """{"action":"play-again","reason":"conversion-stopped","service":"jellyscale"}"""
private const val NOTICE_TITLE = "This may stop soon"
private const val STOPPED_HEADING = "The Quiet Coast stopped"
private const val BACK_TO_FILM = "Back to The Quiet Coast"
private const val PLAYS_FROM = "Play from 45:22"

private fun noticeBody(address: String) =
    "It’s being converted for this TV as it plays, and the conversion is slower than the film right now. " +
        "$address may be busy."

private fun stoppedBody(address: String) =
    "It’s converted for this TV as it plays, and the conversion fell behind the film. " +
        "$address may be busy, or need a faster machine."

// A playing film whose reports are answered with the server's warning that its conversion may stop, and the stop that
// follows: the warning shows once over the film without pausing it, then only beside the player bar, clears with the
// next report that lacks it, and the stop offers Play from where the film was.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class EndsSoonTest {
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

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file")) }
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

    // The header shows the notice, announced politely, with nothing pausing, moving focus or asking for a press; the
    // bar coming up leaves it there.
    @Test
    fun theHeaderShowsTheNoticeOverTheFilmWithoutPausingIt() {
        playTheFilm()
        val focusBefore = compose.focusedNameOrNull()

        answerWith(ENDS_SOON_HEADER)
        moveOn(10_000)

        compose.onNode(hasText(NOTICE_TITLE)).assertIsDisplayed()
        compose.onNode(hasText(noticeBody(app.origin))).assertIsDisplayed()
        assertPolite(NOTICE_TITLE, noticeBody(app.origin))
        assertTrue(player.state.playWhenReady)
        assertEquals(focusBefore, compose.focusedNameOrNull())
        assertEquals(1, jellyscale.plays.size)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText(NOTICE_TITLE)).assertIsDisplayed()
    }

    // It goes by itself, then comes and goes with the bar, unannounced.
    @Test
    fun itGoesByItselfAndThenShowsOnlyBesideTheBar() {
        playTheFilm()
        answerWith(ENDS_SOON_HEADER)
        moveOn(10_000)

        passTime(10_000)
        assertFalse(compose.hasWords(NOTICE_TITLE))

        compose.press(KEYCODE_DPAD_UP)
        compose.onNode(hasText(NOTICE_TITLE)).assertIsDisplayed()
        assertAnnounced(0)

        passTime(5_000)
        assertFalse(compose.hasWords(NOTICE_TITLE))
    }

    @Test
    fun theFirstBackEndsItAndTheNextLeavesTheFilm() {
        playTheFilm()
        // "Resumed at" has gone, and the bar with it.
        passTime(6_000)
        answerWith(ENDS_SOON_HEADER)
        moveOn(10_000)

        compose.press(KEYCODE_BACK)
        assertFalse(compose.hasWords(NOTICE_TITLE))
        assertFalse(player.released)

        compose.press(KEYCODE_BACK)
        compose.waitForPagePlay()
    }

    // With the bar up, Back takes the notice alone; the next Back hides the bar as ever, and the next bar has the
    // notice beside it, which Back doesn't stop at.
    @Test
    fun backWithTheBarUpEndsTheNoticeBeforeTheBar() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        answerWith(ENDS_SOON_HEADER)
        moveOn(10_000)
        val bar = compose.focusedName()

        compose.press(KEYCODE_BACK)
        assertFalse(compose.hasWords(NOTICE_TITLE))
        assertEquals(bar, compose.focusedName())

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_UP)
        compose.onNode(hasText(NOTICE_TITLE)).assertIsDisplayed()

        compose.press(KEYCODE_BACK)
        assertFalse(compose.hasWords(NOTICE_TITLE))
        compose.press(KEYCODE_BACK)
        compose.waitForPagePlay()
    }

    // Subtitles and audio is on top of the notice, so Back closes it first.
    @Test
    fun backClosesAPanelBeforeItEndsTheNotice() {
        playTheFilm()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.hasWords("Subtitles and audio") }
        answerWith(ENDS_SOON_HEADER)
        moveOn(10_000)

        compose.press(KEYCODE_BACK)
        // Focus back on its button says the panel has closed.
        assertEquals("Subtitles and audio", compose.focusedName())
        compose.onNode(hasText(NOTICE_TITLE)).assertIsDisplayed()

        compose.press(KEYCODE_BACK)
        assertFalse(compose.hasWords(NOTICE_TITLE))
    }

    // The next report without the header clears it, and a later one brings it back.
    @Test
    fun theNextReportWithoutTheHeaderClearsItAndItCanComeBack() {
        playTheFilm()

        answerWith(ENDS_SOON_HEADER)
        moveOn(10_000)
        compose.onNode(hasText(NOTICE_TITLE)).assertIsDisplayed()

        // The same header again changes nothing: still the one notice, reading the same.
        moveOn(10_000)
        assertPolite(NOTICE_TITLE, noticeBody(app.origin))

        answerWith(null)
        moveOn(10_000)
        assertFalse(compose.hasWords(NOTICE_TITLE))

        answerWith(ENDS_SOON_HEADER)
        moveOn(10_000)
        compose.onNode(hasText(NOTICE_TITLE)).assertIsDisplayed()
        compose.onNode(hasText(noticeBody(app.origin))).assertIsDisplayed()
    }

    // A value the app doesn't know, or one that isn't a single reason, says nothing.
    @Test
    fun anUnknownOrMalformedValueShowsNothing() {
        playTheFilm()

        listOf("slower", "conversion-stopped, conversion-stopped", "Conversion-Stopped", "").forEach { value ->
            answerWith(value)
            moveOn(10_000)
            assertFalse(value, compose.hasWords(NOTICE_TITLE))
        }
        assertEquals(1, jellyscale.plays.size)
    }

    // The stop screen says the title stopped and offers Play from the place the film was, focused, which plays from
    // there with no other Play before it, and says so on the bar.
    @Test
    fun theStopOffersPlayFromWhereTheFilmWas() {
        playTheFilm()
        answerWith(ENDS_SOON_HEADER)
        moveOn(10_000)
        answerStopped()
        moveOn(10_000)

        // Ten seconds further on than a stop with no warning before it.
        compose.waitForFocus("Play from 45:32")
        compose.onNode(hasText(STOPPED_HEADING)).assertIsDisplayed()
        compose.onNode(hasText(stoppedBody(app.origin))).assertIsDisplayed()
        compose.onNode(hasText(BACK_TO_FILM)).assertIsDisplayed()
        assertFalse(compose.hasWords(NOTICE_TITLE))
        assertFalse(compose.hasWords("Play in lower quality"))
        assertEquals(1, jellyscale.plays.size)

        jellyscale.report = null
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        assertEquals(SERVER_PLACE_MS + 20_000, jellyscale.plays[1].json.getLong("startMs"))
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.onNode(hasText("Resumed at 45:32")).assertIsDisplayed()
    }

    // Back to the title leaves the film for the title's page.
    @Test
    fun backToTheTitleLeavesTheStopForItsPage() {
        playTheFilm()
        answerStopped()
        moveOn(10_000)
        compose.waitForFocus(PLAYS_FROM)

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(BACK_TO_FILM, compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)

        compose.waitForPagePlay()
        assertEquals(1, jellyscale.plays.size)
    }

    private fun answerWith(value: String?) {
        jellyscale.report = {
            val response = MockResponse.Builder().code(204)
            if (value != null) response.addHeader(ENDS_SOON, value)
            response.build()
        }
    }

    private fun answerStopped() {
        jellyscale.report = { answer(410, CONVERSION_STOPPED) }
    }

    // One polite live region holds the whole notice as a single node reading its two lines in order, so it is spoken
    // once as one text.
    private fun assertPolite(heading: String, body: String) {
        val polite = assertAnnounced(1)
        val spoken = polite[0].fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }
        assertEquals(listOf(heading, body), spoken)
    }

    private fun assertAnnounced(count: Int) =
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .also { it.assertCountEquals(count) }

    private fun passTime(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        reportsSent()
    }

    private fun moveOn(ms: Long) {
        player.position += ms
        now.addAndGet(ms)
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitForIdle()
        reportsSent()
        compose.waitForIdle()
    }

    private fun reportsSent() {
        val sent = CountDownLatch(1)
        ServerPlaying.reports.execute { sent.countDown() }
        assertTrue(sent.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}

private const val ENDS_SOON_HEADER = "conversion-stopped"
