package dev.octave.tv

import android.content.Context
import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.title.stage.SAFE_STRENGTH
import dev.octave.tv.title.stage.ScrimStrength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

private const val HIGH_TEXT_CONTRAST = "high_text_contrast_enabled"

// Frames watched after a press: past `duration.dwell`, so a scrim that rose to read again would be seen at 94%.
private const val FRAMES_WATCHED = 40

// The scrim over a film's wide picture settles at the strength the words over it need, and keeps it while focus
// moves; it goes back to 94% when the words change or the viewer asks for more contrast.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = TV_1080P)
class StageScrimTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.openNineWintersNorth()
    }

    @Test
    fun movingFocusAlongTheStageLeavesTheScrimAsItIs() {
        val settled = settledStrength()

        // Onto the watched button and More, where captions show, back to Resume, then along the choices.
        val presses = listOf(
            KEYCODE_DPAD_RIGHT,
            KEYCODE_DPAD_RIGHT,
            KEYCODE_DPAD_LEFT,
            KEYCODE_DPAD_LEFT,
            KEYCODE_DPAD_DOWN,
            KEYCODE_DPAD_RIGHT,
            KEYCODE_DPAD_RIGHT,
            KEYCODE_DPAD_UP,
        )
        presses.forEach { key ->
            assertEquals("after key $key", List(FRAMES_WATCHED) { settled }, strengthsAfter(key))
        }
    }

    // A new value in a choice changes the words' place: the scrim rises to 94% at once, then the picture is read
    // again and it eases back down.
    @Test
    fun wordsThatMoveRaiseTheScrimThenItIsReadAgain() {
        settledStrength()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(4) { compose.press(KEYCODE_DPAD_DOWN) }

        val strengths = strengthsAfter(KEYCODE_DPAD_CENTER)

        assertTrue("the scrim did not rise: $strengths", SAFE_STRENGTH in strengths)
        assertTrue(settledStrength() < SAFE_STRENGTH)
    }

    @Test
    fun withMoreContrastTheScrimStaysAtItsStrongest() {
        assertTrue(settledStrength() < SAFE_STRENGTH)

        setHighTextContrast(true)
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        assertEquals(SAFE_STRENGTH, strength())
    }

    private fun strength(): Float? = compose
        .onNode(SemanticsMatcher.keyIsDefined(ScrimStrength), useUnmergedTree = true)
        .fetchSemanticsNode()
        .config
        .getOrNull(ScrimStrength)

    // Waits for the picture to be read and the scrim to ease to its strength.
    private fun settledStrength(): Float {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.mainClock.advanceTimeBy(100)
            (strength() ?: SAFE_STRENGTH) < SAFE_STRENGTH
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        return checkNotNull(strength())
    }

    // The strength in each frame after a press, with the clock stopped.
    private fun strengthsAfter(key: Int): List<Float?> {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        val strengths = List(FRAMES_WATCHED) {
            compose.mainClock.advanceTimeByFrame()
            strength()
        }
        compose.mainClock.autoAdvance = true
        return strengths
    }

    private fun setHighTextContrast(enabled: Boolean) {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        Settings.Secure.putInt(resolver, HIGH_TEXT_CONTRAST, if (enabled) 1 else 0)
        ShadowLooper.idleMainLooper()
    }
}
