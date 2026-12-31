package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.accounts.MAYA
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

// Every section, every languages row and both ends of a long menu are reached whole with the remote, at the default
// text size and at 200%.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SettingsLanguagesTextSizeTest(private val textScale: Float) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()

    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        app.jellyscale.languages[MAYA] =
            """{"audioMode":"preferred","preferredAudioLanguage":"jpn","preferredSubtitleLanguage":"eng",""" +
            """"subtitleMode":"when-needed"}"""
        compose.openAsTheAccount()
        compose.openLanguages("Japanese audio, English subtitles when needed")
    }

    @After
    fun stop() = app.server.close()

    @Test
    fun theSectionsAndLanguagesAreWhole() {
        listOf("Languages", "Playback", "Sound", "Shared screen", "Signed-in devices", "Account", "About").forEach {
            assertFocusedWhole(it)
            compose.press(KEYCODE_DPAD_DOWN)
        }
        repeat(6) { compose.press(KEYCODE_DPAD_UP) }
        assertFocusedWhole("Languages")

        compose.press(KEYCODE_DPAD_RIGHT)
        listOf("Audio language", "Subtitles", "Subtitle language").forEach {
            assertFocusedWhole(it)
            compose.press(KEYCODE_DPAD_DOWN)
        }
        compose.onNode(hasText("Maya’s own, on every device where Maya is chosen.")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("English")
        repeat(200) { compose.press(KEYCODE_DPAD_DOWN) }
        assertFocusedWhole("Zulu")
        repeat(200) { compose.press(KEYCODE_DPAD_UP) }
        assertFocusedWhole("English")
        compose.press(KEYCODE_BACK)
        assertFocusedWhole("Subtitle language")
    }

    private fun assertFocusedWhole(name: String) {
        val where = "$name at ${textScale * 100}%, focused ${compose.focusedName()}"
        assertTrue(where, compose.focusedName().startsWith(name))
        compose.assertFocusedInsideTheSafeArea(where)
        compose.assertRingAroundControl()
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales() = listOf(1f, 1.3f, 2f)
    }
}
