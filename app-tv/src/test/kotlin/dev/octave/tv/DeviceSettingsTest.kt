package dev.octave.tv

import android.content.Context
import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.ui.theme.DeviceSettings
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
import org.robolectric.shadows.ShadowLooper

// The readable secure setting behind Android TV's "High contrast text" switch before API 36.
private const val HIGH_TEXT_CONTRAST = "high_text_contrast_enabled"

// Octave follows the device's motion and contrast settings, including when they change while it is open.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = TV_1080P)
class DeviceSettingsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun turningReducedMotionOnAndOffWhileOpenChangesHowRowsScroll() {
        // Recently added shows its first seven cards whole; its eighth needs it to scroll.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(6) { compose.press(KEYCODE_DPAD_RIGHT) }

        setAnimatorDurationScale(0f)
        assertEquals("the row glided with reduced motion", 0, framesMovingAfter(KEYCODE_DPAD_RIGHT))

        // Back along it to the second card, still whole; the first needs it to scroll back.
        setAnimatorDurationScale(1f)
        repeat(6) { compose.press(KEYCODE_DPAD_LEFT) }
        assertTrue("the row jumped with full motion", framesMovingAfter(KEYCODE_DPAD_LEFT) > 0)
    }

    @Test
    fun theContrastSettingIsFollowedWhileWatched() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = DeviceSettings(context)
        val stop = settings.watch()
        assertFalse("higher contrast before the switch", settings.higherContrast)

        setHighTextContrast(true)
        assertTrue("the switch turned on was missed", settings.higherContrast)
        setHighTextContrast(false)
        assertFalse("the switch turned off was missed", settings.higherContrast)

        stop()
        setHighTextContrast(true)
        assertFalse("the switch was followed after watching stopped", settings.higherContrast)
    }

    // Presses the key with the clock stopped, and counts the frames after the first drawn in which the focused card
    // moves. A jump has already landed in the first.
    private fun framesMovingAfter(key: Int): Int {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        val lefts = List(60) {
            compose.mainClock.advanceTimeByFrame()
            compose.focusedBounds().left
        }
        compose.mainClock.autoAdvance = true
        compose.assertRingAroundFocus()
        return lefts.zipWithNext().count { (before, after) -> before != after }
    }

    private fun setAnimatorDurationScale(scale: Float) {
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, scale)
        }
        compose.waitForIdle()
    }

    private fun setHighTextContrast(enabled: Boolean) {
        val resolver = ApplicationProvider.getApplicationContext<Context>().contentResolver
        Settings.Secure.putInt(resolver, HIGH_TEXT_CONTRAST, if (enabled) 1 else 0)
        ShadowLooper.idleMainLooper()
    }
}
