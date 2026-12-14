package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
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

// A film with no place, so it starts at its beginning.
private const val FRESH_FILM = "Paper Lanterns"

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

    private fun barShows(title: String = FILM) = compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty()

    private fun pressNow(key: Int) = compose.runOnUiThread {
        compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
    }

    // Until the first frame the O says it is loading, at once, on black and with no bar; the film waits paused.
    @Test
    fun theOSaysLoadingUntilTheFirstFrame() {
        playTheFilm()

        assertTrue(isLoading())
        assertFalse(barShows())
        assertFalse(player.state.playWhenReady)
    }

    // Waiting for the film to open, however long, is waiting to watch: the screen stays on, though the film is paused.
    @Test
    fun theScreenStaysOnWhileTheFilmWaitsToOpen() {
        playTheFilm()

        assertTrue(checkNotNull(player.shownOn).keepScreenOn)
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
        assertFalse(player.state.playWhenReady)

        pressNow(KEYCODE_DPAD_CENTER)
        compose.mainClock.advanceTimeBy(1_000)

        assertFalse(player.state.playWhenReady)
        assertEquals("Play", compose.focusedName())
    }

    // A film resumed at a place says where once the O has opened, on the bar, which hides by itself as at any time.
    // Continue watching resumes it; a title's page offers Play from the start in the first release.
    @Test
    fun aResumedFilmSaysWhereOnceItHasOpened() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(FILM)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.autoAdvance = false
        showFirstFrame()
        compose.mainClock.advanceTimeBy(300)
        assertFalse(barShows())

        compose.mainClock.advanceTimeBy(600)
        compose.onNode(hasText("Resumed at 0:45")).assertIsDisplayed()
        assertEquals(FILM, compose.focusedName())
        compose.mainClock.advanceTimeBy(5_500)
        assertFalse(barShows())
    }

    // A fresh start shows no bar by itself after the opening, until a key asks for one.
    @Test
    fun aFreshStartShowsNoBarUntilAKey() {
        compose.openFilmCalled(FRESH_FILM)
        compose.mainClock.advanceTimeBy(1_000)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.mainClock.autoAdvance = false
        assertEquals(0L, player.media?.startPositionMs)
        showFirstFrame()
        compose.mainClock.advanceTimeBy(6_000)

        assertFalse(barShows(FRESH_FILM))
        compose.mainClock.autoAdvance = true
        compose.press(KEYCODE_DPAD_UP)
        compose.onNode(hasText(FRESH_FILM)).assertIsDisplayed()
    }

    // Back while the film is held leaves it, and nothing plays.
    @Test
    fun backWhileTheFilmIsHeldLeavesIt() {
        playTheFilm()
        showFirstFrame()

        pressNow(KEYCODE_BACK)
        compose.mainClock.advanceTimeBy(1_000)

        assertTrue(player.released)
        assertFalse(player.state.playWhenReady)
        assertEquals(1, players.size)
    }

    // A key while the O grows shows the bar as at any time; the opening ends under it and plays the film.
    @Test
    fun aKeyWhileTheOGrowsShowsTheBar() {
        playTheFilm()
        showFirstFrame()
        compose.mainClock.advanceTimeBy(500)
        assertTrue(opensWith(FilmStart.OpensThroughTheO))

        pressNow(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(600)

        assertFalse(isOpening())
        assertEquals("Timeline", compose.focusedName())
        assertTrue(player.state.isPlaying)
    }

    // A wait that begins while the film opens shows the O again once the opening is over and the wait has lasted.
    @Test
    fun aWaitDuringTheOpeningShowsTheOAfterIt() {
        playTheFilm()
        showFirstFrame()
        compose.mainClock.advanceTimeBy(200)

        compose.runOnUiThread { player.buffer() }
        compose.mainClock.advanceTimeBy(1_400)

        assertFalse(isOpening())
        assertTrue(isLoading())
    }

    // A film that can't play while it opens shows why, at once, with nothing of the O over it.
    @Test
    fun aFailureDuringTheOpeningShowsWhy() {
        playTheFilm()
        showFirstFrame()
        compose.mainClock.advanceTimeBy(200)

        compose.runOnUiThread { player.fail() }
        compose.mainClock.advanceTimeBy(500)

        assertFalse(isOpening())
        assertFalse(isLoading())
        compose.onNode(hasText("This device couldn’t play this film")).assertIsDisplayed()
        assertEquals("Try again", compose.focusedName())
    }

    // Put away while the film opens, the player is let go; back, the film returns paused on the bar's Play, its lights
    // only fading out, and nothing is held.
    @Test
    fun puttingOctaveAwayWhileTheFilmOpensBringsItBackPaused() {
        playTheFilm()
        showFirstFrame()
        compose.mainClock.advanceTimeBy(200)
        val first = player

        compose.mainClock.autoAdvance = true
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        assertTrue(first.released)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        compose.runOnUiThread { player.showFirstFrame() }
        compose.waitForIdle()

        assertEquals(2, players.size)
        assertFalse(isOpening())
        assertFalse(isLoading())
        assertFalse(player.state.playWhenReady)
        assertEquals("Play", compose.focusedName())
    }

    // Mid-film the O shows a wait only once it has lasted half a second, with no bar, then goes as the film moves.
    @Test
    fun midFilmTheOShowsAWaitAfterHalfASecondWithNoBar() {
        playTheFilm()
        showFirstFrame()
        // Past the bar that says where the film resumed.
        compose.mainClock.advanceTimeBy(7_000)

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
