package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_MEDIA_PLAY
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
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

// The player pauses the film itself when its sound goes, as when a sound system is switched off: the viewer sees it
// paused, as after their own pause, and plays it again from Play.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SoundPauseTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_CENTER)
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    @Test
    fun aFilmPausedForItsSoundShowsTheTimelineAndSelectPlaysIt() {
        val picture = checkNotNull(player.shownOn)
        assertEquals(FILM, compose.focusedName())

        pauseForSound()

        assertEquals("Timeline", compose.focusedName())
        assertFalse(picture.keepScreenOn)
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(player.state.isPlaying)
        assertTrue(picture.keepScreenOn)
    }

    @Test
    fun theRemotesPlayKeyPlaysAFilmPausedForItsSound() {
        pauseForSound()

        compose.press(KEYCODE_MEDIA_PLAY)
        assertTrue(player.state.isPlaying)
    }

    // Another app holding the sound for a moment, as for a voice search, leaves the film meant to play: it goes on by
    // itself, so nothing shows and the screen stays on.
    @Test
    fun aMomentaryHoldOnTheSoundShowsNothingAndKeepsTheScreenOn() {
        val picture = checkNotNull(player.shownOn)

        compose.runOnUiThread { player.suppress(true) }
        compose.waitForIdle()
        assertEquals(FILM, compose.focusedName())
        assertTrue(picture.keepScreenOn)

        compose.runOnUiThread { player.suppress(false) }
        compose.waitForIdle()
        assertEquals(FILM, compose.focusedName())
        assertTrue(picture.keepScreenOn)
        assertTrue(player.state.isPlaying)
    }

    private fun pauseForSound() {
        compose.runOnUiThread { player.pauseForSound() }
        compose.waitForIdle()
    }
}
