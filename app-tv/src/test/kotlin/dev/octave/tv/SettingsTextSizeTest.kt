package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Every row of the Settings page reached with the remote, whole inside the safe area and ringed, at the default text
// size, each size the TV offers and 200%: nothing is lost at large text.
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
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFocusedWhole("Skip back and forward by")
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("10 seconds")
        compose.press(KEYCODE_DPAD_UP)
        assertFocusedWhole("5 seconds")
        assertNoteOrHeadingWhole("Skip back and forward by")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("30 seconds")
        compose.press(KEYCODE_BACK)
        assertFocusedWhole("Skip back and forward by")

        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Picture limit")
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("Best for this TV")
        assertNoteOrHeadingWhole("Picture limit")
        listOf("Up to 1080p", "Up to 720p", "Up to 540p", "Up to 360p", "Up to 240p").forEach { limit ->
            compose.press(KEYCODE_DPAD_DOWN)
            assertFocusedWhole(limit)
        }
        assertNoteOrHeadingWhole("If films keep stopping to load")
        if (textScale == 2f) compose.saveDeviceShot("tv-Settings-PictureLimit-200.png")
        compose.press(KEYCODE_BACK)
        assertFocusedWhole("Picture limit")
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Sound")
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFocusedWhole("Automatic")
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Choose them myself")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.hasWords("Send as it is") }
        listOf("Dolby Digital", "Dolby Digital Plus", "Dolby TrueHD", "DTS", "DTS-HD MA").forEach { format ->
            compose.press(KEYCODE_DPAD_DOWN)
            assertFocusedWhole(format)
        }
        assertNoteOrHeadingWhole("Off: decoded on this TV")
        listOf("DTS", "Dolby TrueHD", "Dolby Digital Plus", "Dolby Digital", "Choose them myself").forEach { row ->
            compose.press(KEYCODE_DPAD_UP)
            assertFocusedWhole(row)
        }
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("About")
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFocusedWhole("Licenses")
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Credits")
        assertNoteOrHeadingWhole("For help, give these details")
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        val licences = listOf(
            "Octave", "FFmpeg 9.1", "dolby_vision 3.5.0", "Rust Standard Library 1.101.0",
            "Android Jetpack", "Kotlin", "Guava", "OkHttp,", "Okio,", "ZXing,", "Protocol Buffers",
            "Public Suffix List", "Phosphor Icons 2.1.1,", "Geist,", "Geist Serif",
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

    // Before Android 12, Playback's middle row is the Match frame rate switch, reached whole on and off. No viewer sees
    // it at 200%: Android TV passes its text size to apps only from Android 12.
    @Test
    @Config(sdk = [30])
    fun theFrameRateSwitchIsReachedWhole() {
        assumeTrue(
            "Match frame rate appears only on Android 11 and below, where the TV passes no text size to apps",
            textScale < 2f,
        )
        compose.openSettings()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Match frame rate, On")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedName().startsWith("Match frame rate, Off") }
        assertFocusedWhole("Match frame rate, Off")
    }

    private fun assertNoteOrHeadingWhole(substring: String) {
        val node = compose.onNode(hasText(substring, substring = true), useUnmergedTree = true)
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val bounds = node.boundsInRoot
        val where = "$substring at ${textScale * 100}%: $bounds"
        assertTrue(where, bounds.top >= 0f && bounds.bottom <= SAFE_FOOT)
        val layouts = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        assertFalse(where, layouts.single().hasVisualOverflow)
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

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales() = listOf(1f, 1.15f, 1.3f, 2f)
    }
}
