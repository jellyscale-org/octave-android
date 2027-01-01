package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.SAM
import dev.octave.design.R as SharedR
import java.util.concurrent.CountDownLatch
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// On a TV signed in to an account, Settings' Shared screen choices are reached whole with the remote, and About's
// facts are shown whole, at the default text size and at 200%.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SharedScreenTextSizeTest(private val textScale: Float) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()

    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        app.jellyscale.servesIdentity = true
        app.jellyscale.profiles.has("credential-1", MAYA to "Maya", SAM to "Sam")
        compose.openAndChooseTheFirstProfile()
    }

    @After
    fun stop() = app.server.close()

    @Test
    fun sharedScreenAndAboutAreWhole() {
        openAtSharedScreen()
        waitForSectionValues()
        assertFocusedWhole("Shared screen")
        compose.press(KEYCODE_DPAD_RIGHT)
        assertFocusedWhole("Ask who’s watching")
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Go straight to Maya")
        assertShownWhole("Ask who’s watching keeps each profile’s history hidden until someone chooses. Going straight shows that profile’s history at once, to anyone looking.")
        compose.press(KEYCODE_BACK)

        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        assertFocusedWhole("About")
        compose.waitUntil(TIMEOUT) { compose.hasWords("jellyscale 1.0.0") }
        listOf("Octave", "0.1.0", "Server", "jellyscale 1.0.0", "Contract", "v1").forEach(::assertShownWhole)
    }

    // A value the server gives late can make its row taller, after focus has come to a row below it.
    @Test
    fun aValueArrivingLateLeavesTheFocusedSectionWhole() {
        val held = CountDownLatch(1)
        app.jellyscale.languagesAnswer = {
            held.await()
            null
        }
        openAtSharedScreen()

        held.countDown()
        waitForSectionValues()

        assertFocusedWhole("Shared screen")
    }

    private fun openAtSharedScreen() {
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
    }

    // Languages' value comes from the server in its own time, and moves the rows below it as it lands.
    private fun waitForSectionValues() {
        val loading = "Languages, ${compose.activity.getString(SharedR.string.state_loading)}"
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription(loading, substring = true)).fetchSemanticsNodes().isEmpty()
        }
    }

    private fun assertFocusedWhole(name: String) {
        val where = "$name at ${textScale * 100}%, focused ${compose.focusedName()}"
        assertTrue(where, compose.focusedName().startsWith(name))
        compose.assertFocusedInsideTheSafeArea(where)
        compose.assertRingAroundControl()
    }

    // The words lie inside the safe area, none of them cut off.
    private fun assertShownWhole(words: String) {
        val node = compose.onNode(hasText(words), useUnmergedTree = true).fetchSemanticsNode()
        val bounds = node.boundsInRoot
        val where = "$words at ${textScale * 100}%: $bounds"
        assertTrue(where, bounds.left >= PAGE_SAFE_LEFT && bounds.right <= PAGE_SAFE_RIGHT && bounds.bottom <= SAFE_FOOT)
        val layouts = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        assertFalse(where, layouts.single().hasVisualOverflow)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales() = listOf(1f, 1.3f, 2f)
    }
}
