package dev.octave.tv

import android.content.Context
import android.provider.Settings
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.title.stage.SAFE_STRENGTH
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

// The most a shade changes in one frame of an ease of `duration.crossfade`: over a fifth of the way from 40% to 94%.
private const val LARGEST_STEP = 0.12f

// The press's own frame, and the next, which draws the new shade.
private const val FRAMES_TO_JUMP = 2

// No title's page is on screen.
private val NONE = Shades(null, null)

// The scrim over a film's wide picture settles at the strength the words over it need, and keeps it while focus
// moves; it eases to 94% with the description, facts and cast, and when the viewer asks for more contrast.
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
    fun movingFocusAlongTheButtonsLeavesTheScrimAsItIs() {
        val settled = compose.settledShades()

        // Onto More, where its caption shows, and back to Play, twice.
        listOf(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT).forEach { key ->
            assertEquals("after key $key", List(SHADE_FRAMES) { settled }, compose.shadesAfter(key))
        }
    }

    // Down to the description, facts and cast eases the shade once to its strongest, where it stays; Up eases it once
    // back to exactly what it was. No frame jumps, and nothing is read again.
    @Test
    fun downEasesTheScrimOnceToItsStrongestAndUpOnceBack() {
        val settled = compose.settledShades()

        val down = compose.shadesAfter(KEYCODE_DPAD_DOWN)
        val up = compose.shadesAfter(KEYCODE_DPAD_UP)

        assertEasesOnce("Down", settled, down, STRONGEST)
        assertEasesOnce("Up", STRONGEST, up, settled)
    }

    // Up while Down's ease is under way goes back from the shade as it is drawn.
    @Test
    fun turningBackPartwayCarriesOnFromTheScrimDrawn() {
        val settled = compose.settledShades()
        val partway = compose.shadesAfter(KEYCODE_DPAD_DOWN, frames = 8).last()
        assertTrue("the ease was over: $partway", partway.words!! > settled.words!! && partway.words < SAFE_STRENGTH)

        val up = compose.shadesAfter(KEYCODE_DPAD_UP)

        assertEasesOnce("Up", partway, up, settled)
    }

    // The page's reading outlives the player: the page comes back under the shade it had, from its first frame.
    @Test
    fun theScrimIsAsItWasFromTheFirstFrameAfterThePlayer() {
        val settled = compose.settledShades()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.shades() == NONE }

        val back = compose.shadesAfter(KEYCODE_BACK).toMutableList()
        // The first Back hides the player's band where it shows.
        if (compose.shades() == NONE) back += compose.shadesAfter(KEYCODE_BACK)

        assertEquals(listOf(settled), back.filter { it != NONE }.distinct())
    }

    @Test
    fun withReducedMotionTheScrimReachesTheSameEndsAtOnce() {
        val settled = compose.settledShades()
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        compose.waitForIdle()

        assertEquals(listOf(STRONGEST), compose.shadesAfter(KEYCODE_DPAD_DOWN).drop(FRAMES_TO_JUMP).distinct())
        assertEquals(listOf(settled), compose.shadesAfter(KEYCODE_DPAD_UP).drop(FRAMES_TO_JUMP).distinct())
    }

    @Test
    fun withMoreContrastTheScrimStaysAtItsStrongest() {
        assertTrue(checkNotNull(compose.settledShades().words) < SAFE_STRENGTH)

        setHighTextContrast(true)
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()

        assertEquals(STRONGEST, compose.shades())
    }

    // From the shade before the press, never turning back and never far in one frame, to `end`, where it stays.
    private fun assertEasesOnce(press: String, start: Shades, frames: List<Shades>, end: Shades) {
        val shown = listOf(start) + frames
        listOf(Shades::title, Shades::words).forEach { part ->
            val strengths = shown.map { checkNotNull(part(it)) }
            val rising = part(end)!! > part(start)!!
            val steps = strengths.zipWithNext { before, after -> if (rising) after - before else before - after }
            assertTrue("after $press the shade turned back: $strengths", steps.all { it >= -ROUNDING })
            assertTrue("after $press the shade jumped: $strengths", steps.all { it <= LARGEST_STEP })
        }
        assertEquals("after $press", end, frames.last())
    }

    private fun setHighTextContrast(enabled: Boolean) {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        Settings.Secure.putInt(resolver, HIGH_TEXT_CONTRAST, if (enabled) 1 else 0)
        ShadowLooper.idleMainLooper()
    }
}
