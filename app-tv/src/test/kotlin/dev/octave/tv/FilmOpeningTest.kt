package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.player.FilmOpens
import dev.octave.tv.player.FilmStart
import dev.octave.tv.player.FilmStarts
import dev.octave.tv.player.Players
import kotlinx.coroutines.Dispatchers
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

private const val FILM = "Nine Winters North"
private const val LOADING = "Loading…"
private const val PATIENCE_MS = 500L

// How a film opens through the O and how the O shows a wait, with the remote. Resume on Nine Winters North plays the
// debug build's test film; the Player library stands behind its interface, as a player whose first frame comes when
// the test says.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class FilmOpeningTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext
    private val startBefore = FilmStarts.tested

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(firstFrameLater = true).also { players += it } }
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        FilmStarts.tested = startBefore
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }
        restoreTheClock()
    }

    private fun reduceMotion() {
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        compose.waitForIdle()
    }

    // Plays the film, which waits for its first frame; the test's clock then moves only when told.
    private fun playTheFilm() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.autoAdvance = false
    }

    private fun showFirstFrame() {
        compose.runOnUiThread { player.showFirstFrame() }
        aMoment()
    }

    // A change in the player reaches the screen within two frames: the wait's end is heard a frame after it.
    private fun aMoment() {
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeByFrame()
    }

    private fun isLoading() = compose.onAllNodes(hasContentDescription(LOADING)).fetchSemanticsNodes().isNotEmpty()

    private fun opensWith(start: FilmStart) =
        compose.onAllNodes(SemanticsMatcher.expectValue(FilmOpens, start)).fetchSemanticsNodes().isNotEmpty()

    private fun isOpening() = compose.onAllNodes(SemanticsMatcher.keyIsDefined(FilmOpens)).fetchSemanticsNodes().isNotEmpty()

    private fun barShows() = compose.onAllNodes(hasText(FILM)).fetchSemanticsNodes().isNotEmpty()

    // Until the first frame the O says it is loading, at once, on black and with no bar; the film waits paused.
    @Test
    fun theOSaysLoadingUntilTheFirstFrame() {
        playTheFilm()

        assertTrue(isLoading())
        assertFalse(barShows())
        assertFalse(player.state.playWhenReady)
    }

    // The film opens through the O: it holds its first frame, paused, while Play lands, plays as the O grows, and
    // the opening is over in about 800 ms.
    @Test
    fun theFilmOpensThroughTheOHoldingItsFirstFrame() {
        playTheFilm()
        showFirstFrame()

        assertTrue(opensWith(FilmStart.OpensThroughTheO))
        assertFalse(isLoading())
        compose.mainClock.advanceTimeBy(300)
        assertFalse(player.state.playWhenReady)
        compose.mainClock.advanceTimeBy(200)
        assertTrue(player.state.isPlaying)
        compose.mainClock.advanceTimeBy(400)
        assertFalse(isOpening())
    }

    // The switch for testing with viewers: the light draws Play, holding the first frame as long, and is over in
    // about 650 ms.
    @Test
    fun theTestedStartCanBeTheLightDrawingPlay() {
        FilmStarts.tested = FilmStart.LightDrawsPlay
        playTheFilm()
        showFirstFrame()

        assertTrue(opensWith(FilmStart.LightDrawsPlay))
        compose.mainClock.advanceTimeBy(300)
        assertFalse(player.state.playWhenReady)
        compose.mainClock.advanceTimeBy(200)
        assertTrue(player.state.isPlaying)
        compose.mainClock.advanceTimeBy(250)
        assertFalse(isOpening())
    }

    // With reduced motion the O still shows a wait, and the film opens with a 200 ms crossfade, playing at once.
    @Test
    fun withReducedMotionTheFilmCrossfadesInAndPlaysAtOnce() {
        reduceMotion()
        playTheFilm()
        assertTrue(isLoading())

        showFirstFrame()

        assertTrue(opensWith(FilmStart.Crossfade))
        assertTrue(player.state.isPlaying)
        compose.mainClock.advanceTimeBy(300)
        assertFalse(isOpening())
    }

    // A film with no picture never shows a first frame: ready, it opens all the same, after a second.
    @Test
    fun aFilmWithNoPictureStillOpensOnceReady() {
        playTheFilm()

        compose.runOnUiThread { player.ready() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(500)
        assertFalse(player.state.playWhenReady)
        compose.mainClock.advanceTimeBy(1_500)

        assertTrue(player.state.isPlaying)
        assertFalse(isLoading())
    }

    // The viewer's own pause while the film is held is kept once it opens.
    @Test
    fun aPauseWhileTheFilmIsHeldIsKept() {
        playTheFilm()
        showFirstFrame()

        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KEYCODE_DPAD_CENTER))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KEYCODE_DPAD_CENTER))
        }
        compose.mainClock.advanceTimeBy(1_000)

        assertFalse(player.state.playWhenReady)
        assertEquals("Play", compose.focusedName())
    }

    // The opening is the start: no bar shows by itself after it, until a key asks for one.
    @Test
    fun noBarShowsAfterTheOpeningUntilAKey() {
        playTheFilm()
        showFirstFrame()
        compose.mainClock.advanceTimeBy(6_000)

        assertFalse(barShows())
        assertEquals(FILM, compose.focusedName())
        compose.mainClock.autoAdvance = true
        compose.press(KEYCODE_DPAD_UP)
        compose.onNode(hasText(FILM)).assertIsDisplayed()
    }

    // Mid-film the O shows a wait only once it has lasted half a second, with no bar, then goes as the film moves.
    @Test
    fun midFilmTheOShowsAWaitAfterHalfASecondWithNoBar() {
        playTheFilm()
        showFirstFrame()
        compose.mainClock.advanceTimeBy(1_000)

        compose.runOnUiThread { player.buffer() }
        compose.mainClock.advanceTimeBy(PATIENCE_MS - 100)
        assertFalse(isLoading())
        // The test clock moves a frame at a time, so the wait ends a frame or two after it is due.
        compose.mainClock.advanceTimeBy(400)
        assertTrue(isLoading())
        assertFalse(barShows())

        compose.runOnUiThread { player.ready() }
        aMoment()
        assertFalse(isLoading())
        assertTrue(opensWith(FilmStart.LightsOut))
        compose.mainClock.advanceTimeBy(300)
        assertFalse(isOpening())
    }

    // With reduced motion the O still shows a wait mid-film.
    @Test
    fun withReducedMotionTheOStillShowsAWaitMidFilm() {
        reduceMotion()
        playTheFilm()
        showFirstFrame()
        compose.mainClock.advanceTimeBy(1_000)

        compose.runOnUiThread { player.buffer() }
        compose.mainClock.advanceTimeBy(PATIENCE_MS + 300)

        assertTrue(isLoading())
    }
}
