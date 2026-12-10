package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The widest codes the server's alphabet makes (BCDFGHJKLMNPQRSTVWXZ, two groups of four).
private val WIDEST_CODES = listOf("WWWW-WWWW", "MMMM-MMMM", "WMWM-MWMW")
private const val SAFE_RIGHT = 1920 - 96

// A viewer reads the whole code at every text size: the widest code is never cut, and stays inside the safe area.
abstract class SignInCodeFit {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val server get() = ApplicationProvider.getApplicationContext<SignInApp>().signIn

    @Test
    fun theWidestCodeShowsWhole() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.typeAddress("media.example.com")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        WIDEST_CODES.forEach { code ->
            server.send(waiting(code))
            compose.waitForIdle()

            val spoken = "Code " + code.filter { it.isLetter() }.toList().joinToString(" ")
            val node = compose.onNode(hasContentDescription(spoken)).fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.single()
            assertFalse("$code is cut", layout.isLineEllipsized(0))
            assertFalse("$code runs past its box", layout.hasVisualOverflow)
            assertTrue("$code is outside the safe area", node.boundsInRoot.right <= SAFE_RIGHT)
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignInApp::class)
class SignInCodeFitDefaultTest : SignInCodeFit()

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 1.15f, application = SignInApp::class)
class SignInCodeFit115Test : SignInCodeFit()

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 1.3f, application = SignInApp::class)
class SignInCodeFit130Test : SignInCodeFit()

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 2f, application = SignInApp::class)
class SignInCodeFit200Test : SignInCodeFit()
