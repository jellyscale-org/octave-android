package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The viewer makes the text larger while on Home and presses a key before the rebuilt screen is first drawn.
// Wherever that key puts focus, focus stays: putting focus back on Home's card never undoes it.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeRebuildPressTest(private val fromScale: Float, private val key: Int) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun aKeyPressedAsTheScreenIsRebuiltKeepsItsEffect() {
        RuntimeEnvironment.setFontScale(fromScale)
        compose.openWithRemote(compose.activityRule.scenario)
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Harbour Lights")

        compose.mainClock.autoAdvance = false
        RuntimeEnvironment.setFontScale(LARGER)
        compose.activityRule.scenario.recreate()
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        val pressed = focused()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals("focus after ${KeyEvent.keyCodeToString(key)}", pressed, focused())
        assertTrue("focus left the screen: $pressed", pressed.isNotEmpty())
    }

    // The name of what has focus, as a screen reader says it.
    private fun focused(): String {
        val node = compose.onAllNodes(isFocused()).fetchSemanticsNodes().singleOrNull() ?: return ""
        val config = node.config
        val described = config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }
        val text = config.getOrElse(SemanticsProperties.Text) { emptyList() }.map { it.text }
        return (described + text).joinToString()
    }

    companion object {
        private const val LARGER = 1.3f

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text from {0}, key {1}")
        fun cases(): List<Array<Any>> = listOf(1f, 1.29f, 2f).flatMap { scale ->
            listOf(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_BACK).map { arrayOf<Any>(scale, it) }
        }
    }
}
