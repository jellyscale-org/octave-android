package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Every row of Settings reached with the remote, whole inside the safe area and ringed, at the default text size,
// each size the TV offers and 200%: nothing is lost at large text. The panel takes a third of the screen, and half
// from 130% (the TV supplement, ST1).
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SettingsTextSizeTest(private val textScale: Float) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() = restoreTheClock()

    @Test
    fun everyRowIsReachedWhole() {
        compose.openSettings()
        assertFocusedWhole("Playback")
        val panelLeft = if (textScale >= LARGE_TEXT) 1920 - 960 else 1920 - 640
        assertTrue(compose.focusedBounds().left >= panelLeft)
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("Autoplay next episode, On")
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Skip back and forward by, 10 seconds")
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("10 seconds")
        compose.press(KEYCODE_DPAD_UP)
        assertFocusedWhole("5 seconds")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("30 seconds")
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("About Octave")
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("Version, 0.1.0")
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Licenses")
        compose.press(KEYCODE_DPAD_CENTER)
        val licences = listOf(
            "Octave", "FFmpeg 7.1.6", "Android Jetpack", "Kotlin", "Guava", "OkHttp,", "Protocol Buffers",
            "Public Suffix List", "Geist,", "Geist Serif",
        )
        licences.forEachIndexed { index, licence ->
            if (index > 0) compose.press(KEYCODE_DPAD_DOWN)
            compose.mainClock.advanceTimeBy(SETTLE)
            assertFocusedWhole(licence)
        }
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName().startsWith("Geist Serif, SIL Open Font License 1.1."))
        compose.assertFocusedInsideTheSafeArea("a licence's text at ${textScale * 100}%")
    }

    private fun assertFocusedWhole(name: String) {
        val where = "$name at ${textScale * 100}%, focused ${compose.focusedName()}"
        assertTrue(where, compose.focusedName().startsWith(name))
        compose.assertFocusedInsideTheSafeArea(where)
        try {
            compose.assertRingAroundControl()
        } catch (unringed: AssertionError) {
            throw AssertionError("$where: ${unringed.message}", unringed)
        }
    }

    companion object {
        private const val SETTLE = 1_000L
        private const val LARGE_TEXT = 1.3f

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales() = listOf(1f, 1.15f, 1.3f, 2f)
    }
}
