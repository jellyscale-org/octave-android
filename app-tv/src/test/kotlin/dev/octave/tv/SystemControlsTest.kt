package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import dev.octave.tv.player.Players
import kotlinx.coroutines.Dispatchers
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
import org.robolectric.shadows.ShadowLooper

private const val FILM = "The Long Quiet"
private const val PLACE_MS = 45_900L

private val SEEKS = listOf(
    Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
    Player.COMMAND_SEEK_BACK,
    Player.COMMAND_SEEK_FORWARD,
)
private val TRANSPORT_AND_SEEKS = SEEKS + listOf(Player.COMMAND_PLAY_PAUSE, Player.COMMAND_STOP)

// The system's playback controls, as Google Assistant and the media keys the player leaves reach Octave: through its
// media session, which acts as the remote's own keys do, names what plays and never its link, and goes with the player.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SystemControlsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext
    private var controller: MediaController? = null

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() {
        controller?.release()
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    // The Long Quiet, played from its start by Home's Play, then played on to `PLACE_MS`.
    private fun playTheFilm() {
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.runOnUiThread { player.position = PLACE_MS }
        compose.waitForIdle()
    }

    // A controller of the system's, connected to the session open now.
    private fun systemController(): MediaController {
        val session = checkNotNull(Players.session) { "no media session is open" }
        val future = MediaController.Builder(compose.activity, session.token).buildAsync()
        ShadowLooper.idleMainLooper()
        return future.get().also { controller = it }
    }

    private fun command(action: MediaController.() -> Unit) {
        compose.runOnUiThread { checkNotNull(controller).action() }
        ShadowLooper.idleMainLooper()
        compose.waitForIdle()
    }

    @Test
    fun theSystemsPauseShowsTheTimelineAndItsPlayPlaysAgain() {
        playTheFilm()
        systemController()

        command { pause() }
        assertFalse(player.state.playWhenReady)
        assertEquals("Timeline", compose.focusedName())
        assertFalse(checkNotNull(controller).playWhenReady)

        command { play() }
        assertTrue(player.state.isPlaying)
        assertTrue(checkNotNull(controller).playWhenReady)
    }

    // "Rewind 30 seconds" asks for a place; rewind and fast forward step by the skip chosen in Settings.
    @Test
    fun theSystemsSeeksMoveTheFilmAndKeepItPlaying() {
        playTheFilm()
        systemController()

        command { seekTo(PLACE_MS - 30_000) }
        assertEquals(PLACE_MS - 30_000, player.position)
        command { seekBack() }
        assertEquals(PLACE_MS - 40_000, player.position)
        command { seekForward() }
        assertEquals(PLACE_MS - 30_000, player.position)
        command { seekTo(-5_000) }
        assertEquals(0L, player.position)
        command { seekTo(FILM_MS + 60_000) }
        assertEquals(FILM_MS, player.position)
        assertTrue(player.state.isPlaying)
    }

    @Test
    fun theSystemsStopPausesAtThePlace() {
        playTheFilm()
        systemController()

        command { stop() }
        assertFalse(player.state.playWhenReady)
        assertEquals(PLACE_MS, player.position)
        assertEquals("Timeline", compose.focusedName())
    }

    // The sound going pauses the film as the viewer's own pause would; Play from the system plays it again.
    @Test
    fun theSystemsPlayPlaysAFilmPausedForItsSound() {
        playTheFilm()
        systemController()
        compose.runOnUiThread { player.pauseForSound() }
        compose.waitForIdle()
        assertEquals("Timeline", compose.focusedName())

        command { play() }
        assertTrue(player.state.isPlaying)
    }

    @Test
    fun theSessionNamesTheFilmAndNeverItsLink() {
        playTheFilm()
        val item = checkNotNull(systemController().currentMediaItem)

        assertEquals(FILM, item.mediaMetadata.title)
        assertNull(item.mediaMetadata.subtitle)
        assertNull(item.localConfiguration)
        assertNull(item.requestMetadata.mediaUri)
        val link = checkNotNull(player.media).link
        assertFalse(item.mediaId.contains(link))
        assertEquals(90_000L, checkNotNull(controller).duration)
    }

    @Test
    fun theSessionNamesAnEpisodeUnderItsShow() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_CENTER)
        val episode = compose.focusedName()
        val metadata = checkNotNull(systemController().currentMediaItem).mediaMetadata

        assertEquals("Saltmarsh Radio", metadata.title)
        assertEquals(episode, metadata.subtitle)
    }

    @Test
    fun leavingTheFilmLetsTheSessionGo() {
        playTheFilm()
        systemController()
        val sessionPlayer = checkNotNull(Players.session).player

        // Back hides the band where it shows, then leaves.
        repeat(2) { if (!player.released) compose.press(KEYCODE_BACK) }
        ShadowLooper.idleMainLooper()

        compose.assertFocused("Play")
        assertTrue(player.released)
        assertNull(Players.session)
        assertFalse(checkNotNull(controller).isConnected)
        // Released, the session's player stands idle, though the film was playing.
        assertEquals(Player.STATE_IDLE, sessionPlayer.playbackState)
    }

    // While the film can't play, the system is offered nothing to do, so the Assistant can't say it paused the film.
    @Test
    fun aFilmThatCantPlayOffersTheSystemNothingToDo() {
        playTheFilm()
        val controller = systemController()

        compose.runOnUiThread { player.fail() }
        settle()

        TRANSPORT_AND_SEEKS.forEach { command -> assertFalse("command $command", controller.isCommandAvailable(command)) }
        assertEquals(FILM, controller.mediaMetadata.title)
    }

    // Until the film's length is known there is no place to seek to, so no seek is offered; play and pause are.
    @Test
    fun noSeekIsOfferedUntilTheFilmsLengthIsKnown() {
        playTheFilm()
        val controller = systemController()

        compose.runOnUiThread { player.publish(player.state.copy(durationMs = null)) }
        settle()

        SEEKS.forEach { command -> assertFalse("command $command", controller.isCommandAvailable(command)) }
        command { seekTo(30_000) }
        assertEquals(PLACE_MS, player.position)
        command { pause() }
        assertFalse(player.state.playWhenReady)
    }

    private fun settle() {
        compose.waitForIdle()
        ShadowLooper.idleMainLooper()
        compose.waitForIdle()
    }

    // Put away, Octave holds no session, so no Now Playing card stays on Home; back in front, it has one again.
    @Test
    fun goingAwayLetsTheSessionGoAndComingBackOpensOne() {
        playTheFilm()
        systemController()

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        ShadowLooper.idleMainLooper()
        assertNull(Players.session)
        assertFalse(checkNotNull(controller).isConnected)

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        controller?.release()
        systemController()
        command { play() }
        assertTrue(player.state.isPlaying)
    }

    // The Assistant's "rewind 30 seconds" is a place reckoned from where the system last heard the film was.
    @Test
    fun aSkipFromTheRemoteReachesTheSystem() {
        playTheFilm()
        val controller = systemController()

        compose.press(KEYCODE_MEDIA_FAST_FORWARD)
        ShadowLooper.idleMainLooper()

        // The controller moves the place on by itself while the film plays, a few milliseconds here.
        assertEquals((PLACE_MS + 10_000).toDouble(), controller.currentPosition.toDouble(), 1_000.0)
    }
}
