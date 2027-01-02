package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.player.LoadTrouble
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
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

private const val FILM = "The Quiet Coast"
private const val NOT_STARTING = "The Quiet Coast isn’t starting"
private const val KEEPS_STOPPING = "The Quiet Coast keeps stopping"
private const val UNKNOWN_CAUSE = "Octave couldn’t tell why. Try again, or choose something else."
private const val NOT_READY = "Still getting ready. Try again in a moment."
private const val BACK_TO_FILM = "Back to The Quiet Coast"

// The reports' clock, standing still.
private const val STILL_MS = 1_000_000L

// How far into the film the viewer is before it waits.
private const val WATCHED_MS = 30_000L

// A film from the server that waits and waits: only the O shows until the wait passes its bound, then the film stops
// where it was and says why as far as Octave saw, with Try again, which carries on from there. The Player library stands
// behind its interface, waiting as each test says; the bounds themselves are WatchdogTest's.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class StallTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device

    // A first frame that never comes, until a test says so.
    private var firstFrameLater = false

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(settlesLater = true, firstFrameLater = firstFrameLater).also { players += it } }
        // The reports' clock stands still: the only reports are the ones a stop sends.
        ServerPlaying.clock = Clock { STILL_MS }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file")) }
        app.signInToServer()
        compose.openAsTheAccount()
    }

    // Held by a test whose Play is never answered.
    private val replacement = CountDownLatch(1)

    @After
    fun restore() {
        replacement.countDown()
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    // No first frame: the O alone, with no bar and no words, until the start bound; then the film stops, saying it
    // isn't starting and that Octave couldn't tell why, with Try again focused and Back to the title beside it. The
    // server hears where the viewer was, paused, and the playback ends; no other player opens.
    @Test
    fun aFilmWithNoFirstFrameSaysItIsntStartingAndStopsThere() {
        firstFrameLater = true
        playTheFilm()

        // Early enough that the time Play took to answer can't bring the bound before it.
        waitFor(5_000)
        assertOnlyTheO()

        waitFor(11_000)
        compose.waitForFocus("Try again")
        compose.onNode(hasText(NOT_STARTING)).assertIsDisplayed()
        compose.onNode(hasText(UNKNOWN_CAUSE)).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(BACK_TO_FILM, compose.focusedName())
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Try again", compose.focusedName())
        reportsSent()
        assertTrue(player.released)
        assertEquals(1, players.size)
        assertEquals(listOf("$PLAYBACKS/${jellyscale.playbackId(1)}"), jellyscale.ends.map { it.path })
        val last = jellyscale.reports.last().json
        assertTrue(last.getBoolean("paused"))
        assertEquals(SERVER_PLACE_MS, last.getLong("positionMs"))
    }

    // The server answered that the film is still being made: the line says so, and Try again plays from the same
    // place in a new playback.
    @Test
    fun aStartTheServerIsStillMakingSaysSoAndTryAgainStartsAtTheSamePlace() {
        firstFrameLater = true
        playTheFilm()
        compose.runOnUiThread { player.buffer(loading = true, trouble = LoadTrouble.NOT_READY) }

        waitFor(16_000)
        compose.waitForFocus("Try again")
        compose.onNode(hasText(NOT_STARTING)).assertIsDisplayed()
        compose.onNode(hasText(NOT_READY)).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        assertEquals(SERVER_PLACE_MS, jellyscale.plays.last().json.getLong("startMs"))
        assertEquals(SERVER_PLACE_MS, player.media?.startPositionMs)
        assertEquals(app.origin + jellyscale.linkPath(2), player.media?.link)
        assertFalse(compose.hasWords(NOT_STARTING))
    }

    // Mid-film, a wait while the player is still fetching gets its own bound, well past the start's, showing only the
    // O; past it the film stops where it was, says it keeps stopping, and Try again carries on from that place.
    @Test
    fun aWaitMidFilmPastItsBoundSaysItKeepsStoppingAndTryAgainCarriesOnFromThere() {
        playTheFilm()
        watch(WATCHED_MS)
        compose.runOnUiThread { player.buffer(loading = true) }

        waitFor(40_000)
        assertOnlyTheO()

        waitFor(21_000)
        compose.waitForFocus("Try again")
        compose.onNode(hasText(KEEPS_STOPPING)).assertIsDisplayed()
        compose.onNode(hasText(UNKNOWN_CAUSE)).assertIsDisplayed()
        reportsSent()
        val last = jellyscale.reports.last().json
        assertTrue(last.getBoolean("paused"))
        assertEquals(SERVER_PLACE_MS + WATCHED_MS, last.getLong("positionMs"))

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        assertEquals(SERVER_PLACE_MS + WATCHED_MS, jellyscale.plays.last().json.getLong("startMs"))
        assertEquals(SERVER_PLACE_MS + WATCHED_MS, player.media?.startPositionMs)
        assertEquals(1, jellyscale.ends.size)
    }

    // Mid-film, a server still making the next part keeps the player asking: only the O until the fetching bound,
    // then the film keeps stopping because the server is still getting it ready.
    @Test
    fun aServerStillMakingThePartMidFilmSaysSoPastTheFetchingBound() {
        playTheFilm()
        watch(WATCHED_MS)
        compose.runOnUiThread { player.buffer(loading = true, trouble = LoadTrouble.NOT_READY) }

        waitFor(40_000)
        assertOnlyTheO()

        waitFor(21_000)
        compose.waitForFocus("Try again")
        compose.onNode(hasText(KEEPS_STOPPING)).assertIsDisplayed()
        compose.onNode(hasText(NOT_READY)).assertIsDisplayed()
    }

    // The server ended the playback and never answers the Play for the next one, while the player of the old one still
    // fetches: the film waits no longer than a start does.
    @Test
    fun aPlaybackTheServerEndedWhoseReplacementNeverComesStopsAtTheStartsBound() {
        playTheFilm()
        watch(WATCHED_MS)
        jellyscale.playWaitsFor = replacement
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        compose.press(KEYCODE_MEDIA_PAUSE)
        compose.press(KEYCODE_MEDIA_PLAY)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        compose.runOnUiThread { player.buffer(loading = true) }

        waitFor(16_000)
        compose.waitForFocus("Try again")
        compose.onNode(hasText(KEEPS_STOPPING)).assertIsDisplayed()
    }

    // Waits that come again and again, each under the bound, show only the O each time and never stop the film.
    @Test
    fun repeatedWaitsUnderTheBoundShowOnlyTheOAndNeverStopTheFilm() {
        playTheFilm()

        repeat(6) {
            compose.runOnUiThread { player.buffer() }
            waitFor(13_000)
            assertOnlyTheO()
            compose.runOnUiThread { player.ready() }
            watch(2_000)
        }

        assertFalse(compose.hasWords(KEEPS_STOPPING))
        assertEquals(1, players.size)
        assertFalse(player.released)
        assertTrue(jellyscale.ends.isEmpty())
    }

    // A viewer who pauses during a wait is waiting by choice: however long it lasts, the film is never stopped.
    @Test
    fun aViewerWhoPausesDuringAWaitIsNeverStopped() {
        playTheFilm()
        watch(WATCHED_MS)
        compose.runOnUiThread { player.buffer() }
        waitFor(5_000)

        compose.press(KEYCODE_MEDIA_PAUSE)
        waitFor(120_000)

        assertFalse(compose.hasWords(KEEPS_STOPPING))
        assertFalse(player.released)
        assertTrue(jellyscale.ends.isEmpty())
    }

    // A start brought back paused after Octave was put away waits on the viewer, however long; once they press Play it
    // is a start again, with the start's bound, even while the player is still fetching.
    @Test
    fun aStartBroughtBackPausedHasTheStartsBoundOnceTheViewerPlays() {
        firstFrameLater = true
        playTheFilm()
        waitFor(5_000)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.runOnUiThread { player.buffer(loading = true) }

        waitFor(30_000)
        assertFalse(compose.hasWords(NOT_STARTING))

        compose.press(KEYCODE_MEDIA_PLAY)
        waitFor(16_000)
        compose.waitForFocus("Try again")
        compose.onNode(hasText(NOT_STARTING)).assertIsDisplayed()
    }

    // The server stopped answering: the words are the lost connection's, under the film's title, naming the server and
    // never the TV, and they are announced as an alert.
    @Test
    fun aWaitWithNoAnswerFromTheServerSaysTheConnectionWasLostAsAnAlert() {
        playTheFilm()
        watch(WATCHED_MS)
        compose.runOnUiThread { player.buffer(loading = true, trouble = LoadTrouble.NO_ANSWER) }

        waitFor(61_000)
        compose.waitForFocus("Try again")
        val heading = "Lost the connection to ${app.origin}"
        compose.onNode(hasText(heading)).assertIsDisplayed()
        compose.onNode(hasText("The network may be down, or ${app.origin} may be off. Try again once it’s back.")).assertIsDisplayed()
        assertFalse(compose.hasWords(KEEPS_STOPPING))
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive)
                .and(hasAnyDescendant(hasText(FILM)))
                .and(hasAnyDescendant(hasText(heading))),
        ).assertExists()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(BACK_TO_FILM, compose.focusedName())
    }

    // The film never started and the media link gave no answer, but the server still answered for the playback: it
    // never blames the connection, asks before ending the playback, and announces the neutral words as an alert.
    @Test
    fun aStartWithNoMediaAnswerButALiveServerSaysItIsntStartingAndNotArriving() {
        jellyscale.deliveryAnswer = { answer(200, validDeliveryJson()) }
        firstFrameLater = true
        playTheFilm()
        compose.runOnUiThread { player.buffer(loading = true, trouble = LoadTrouble.NO_ANSWER) }

        waitFor(16_000)
        compose.waitForFocus("Try again")
        val body = "It isn’t arriving from ${app.origin} fast enough to play. Try again in a few minutes."
        compose.onNode(hasText(NOT_STARTING)).assertIsDisplayed()
        compose.onNode(hasText(body)).assertIsDisplayed()
        assertFalse(compose.hasWords("Lost the connection to ${app.origin}"))
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive)
                .and(hasAnyDescendant(hasText(NOT_STARTING)))
                .and(hasAnyDescendant(hasText(body))),
        ).assertExists()
        reportsSent()
        val deliveryIndex = jellyscale.requests.indexOfFirst { it.method == "GET" && it.path.endsWith("/delivery") }
        val endIndex = jellyscale.requests.indexOfFirst { it.method == "DELETE" }
        assertTrue("expected GET /delivery before DELETE", deliveryIndex in 0 until endIndex)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(BACK_TO_FILM, compose.focusedName())
    }

    // Mid-film, the media link gave no answer but the server still answered for the playback: it says the film stopped
    // because it isn't arriving fast enough, and Try again plays from the same place.
    @Test
    fun aWaitMidFilmWithALiveServerSaysItStoppedAndTryAgainCarriesOnFromThere() {
        jellyscale.deliveryAnswer = { answer(200, validDeliveryJson()) }
        playTheFilm()
        watch(WATCHED_MS)
        compose.runOnUiThread { player.buffer(loading = true, trouble = LoadTrouble.NO_ANSWER) }

        waitFor(61_000)
        compose.waitForFocus("Try again")
        val heading = "$FILM stopped"
        val body = "It isn’t arriving from ${app.origin} fast enough to play. Try again in a few minutes."
        compose.onNode(hasText(heading)).assertIsDisplayed()
        compose.onNode(hasText(body)).assertIsDisplayed()
        assertFalse(compose.hasWords("Lost the connection to ${app.origin}"))
        reportsSent()
        val deliveryIndex = jellyscale.requests.indexOfFirst { it.method == "GET" && it.path.endsWith("/delivery") }
        val endIndex = jellyscale.requests.indexOfFirst { it.method == "DELETE" }
        assertTrue("expected GET /delivery before DELETE", deliveryIndex in 0 until endIndex)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        assertEquals(SERVER_PLACE_MS + WATCHED_MS, jellyscale.plays.last().json.getLong("startMs"))
        assertEquals(SERVER_PLACE_MS + WATCHED_MS, player.media?.startPositionMs)
    }

    // An episode that isn't arriving shows its show and place above the heading and Back names the show.
    @Test
    fun anEpisodeThatIsntArrivingNamesItsShowAndPlace() {
        jellyscale.deliveryAnswer = { answer(200, validDeliveryJson()) }
        firstFrameLater = true
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }
        compose.runOnUiThread { player.buffer(loading = true, trouble = LoadTrouble.NO_ANSWER) }

        waitFor(16_000)
        compose.waitForFocus("Try again")
        compose.onNode(hasText("The Harbour · Season 1, episode 1")).assertIsDisplayed()
        compose.onNode(hasText("Episode 1 isn’t starting")).assertIsDisplayed()
        compose.onNode(hasText("It isn’t arriving from ${app.origin} fast enough to play. Try again in a few minutes.")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Back to The Harbour", compose.focusedName())
    }

    private fun validDeliveryJson(): String =
        """{"revision":0,"versionId":"$FIRST_VERSION_ID","selectedAudioTrackId":null,""" +
            """"how":{"as":"as-it-is","container":{"sent":"as-it-is"},""" +
            """"picture":{"codec":"h264","hdr":"sdr","height":1080,"sent":"as-it-is","shown":"sdr","width":1920},""" +
            """"sound":{"sent":"as-it-is"},"why":[]}}"""

    // An episode names its show and its place there above the heading, which names it by its number where it has no
    // name of its own, and goes back to its show, whose page the player was opened from.
    @Test
    fun anEpisodeThatIsntStartingGoesBackToItsShow() {
        firstFrameLater = true
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() }

        waitFor(16_000)
        compose.waitForFocus("Try again")
        compose.onNode(hasText("Episode 1 isn’t starting")).assertIsDisplayed()
        compose.onNode(hasText("The Harbour · Season 1, episode 1")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Back to The Harbour", compose.focusedName())
    }

    // The O, read as "Loading…", with no bar and no message.
    private fun assertOnlyTheO() {
        compose.onNode(hasContentDescription("Loading…")).assertExists()
        compose.onNode(hasContentDescription("Pause")).assertDoesNotExist()
        compose.onNode(hasContentDescription("Play")).assertDoesNotExist()
        assertFalse(compose.hasWords("Try again"))
    }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
    }

    // The film plays on this far, and the screen sees it move.
    private fun watch(ms: Long) {
        player.position += ms
        waitFor(1_100)
    }

    private fun waitFor(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
        compose.waitForIdle()
    }

    // Everything handed to the reporting thread so far has been sent.
    private fun reportsSent() {
        val sent = CountDownLatch(1)
        ServerPlaying.reports.execute { sent.countDown() }
        assertTrue(sent.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}
