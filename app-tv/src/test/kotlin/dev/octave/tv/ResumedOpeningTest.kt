package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import dev.octave.tv.player.SkipArrow
import androidx.compose.ui.test.SemanticsMatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A film that starts partway through, taken back to its start before it has opened: it plays from 0:00, so nothing says
// where it resumed.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class ResumedOpeningTest : ServerFilmOpening() {
    @Test
    fun previousWhileTheFilmOpensSaysNothingOfResuming() {
        askForTheFilm()
        showFirstFrame()
        move(OPENING_MS)

        press(KEYCODE_MEDIA_PREVIOUS)

        assertPlaysFromItsStart()
    }

    // Try again starts the film five seconds in; Left held takes the marker back to 0:00, and its release goes there.
    @Test
    fun leftHeldBackToTheStartWhileTheFilmOpensSaysNothingOfResuming() {
        askForTheFilm()
        showFirstFrame()
        move(OPENED_MS)
        failAt(5_000)
        pressTryAgain()
        showFirstFrame()
        move(OPENING_MS)

        val held = compose.holdDown(KEYCODE_DPAD_LEFT, repeats = 0, everyMillis = 50)
        held.keep(600)
        held.release()

        assertPlaysFromItsStart()
    }

    // With reduced motion no O holds the film, and the key can still come before the first frame.
    @Test
    fun previousBeforeTheFirstFrameWithReducedMotionSaysNothingOfResuming() {
        Settings.Global.putFloat(app.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        askForTheFilm()
        assertTrue(player.state.playWhenReady)

        press(KEYCODE_MEDIA_PREVIOUS)
        showFirstFrame()

        assertPlaysFromItsStart()
    }

    @Test
    fun skippingWhileResumedAtShowsPutsTheBarAwayAndShowsTheArrow() {
        askForTheFilm()
        showFirstFrame()
        compose.runOnUiThread { player.publish(player.state.copy(durationMs = 7_200_000L)) }
        move(OPENED_MS + 100)
        compose.onNode(hasText("Resumed at 45:12")).assertIsDisplayed()

        press(KEYCODE_DPAD_RIGHT)

        compose.onNode(hasText("Resumed at", substring = true)).assertDoesNotExist()
        val arrow = compose.onNode(SemanticsMatcher.keyIsDefined(SkipArrow)).fetchSemanticsNode().config[SkipArrow]
        assertEquals(10_000L, arrow.distanceMs)
        assertTrue(arrow.forward)
    }

    private fun assertPlaysFromItsStart() {
        move(OPENED_MS)
        assertEquals(0L, player.position)
        assertTrue(player.state.isPlaying)
        compose.onNode(hasText("Resumed at", substring = true)).assertDoesNotExist()
    }
}
