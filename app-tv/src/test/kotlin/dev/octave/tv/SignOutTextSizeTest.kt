package dev.octave.tv
import dev.octave.tv.ui.theme.BUTTON_LIFT

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The Account group's rows and Sign out's question reached with the remote, whole inside the safe area and ringed,
// at the default text size, each size the TV offers and 200%.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SignOutTextSizeTest(private val textScale: Float) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()

    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        compose.openAsTheAccount()
    }

    @After
    fun stop() = app.server.close()

    @Test
    fun theAccountRowsAndSignOutsQuestionAreReachedWhole() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Account")
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole(app.shownAddress)
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Sign out")
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Use another server")
        compose.press(KEYCODE_DPAD_UP)

        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("Cancel", lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole("Sign out", lift = BUTTON_LIFT)
        compose.press(KEYCODE_BACK)

        assertFocusedWhole("Sign out")
        assertEquals(1, app.signIns.signedIn.value.size)
    }

    private fun assertFocusedWhole(name: String, lift: Float = 1f) {
        val where = "$name at ${textScale * 100}%, focused ${compose.focusedName()}"
        assertTrue(where, compose.focusedName().startsWith(name))
        compose.assertFocusedInsideTheSafeArea(where)
        try {
            compose.assertRingAroundControl(lift)
        } catch (unringed: AssertionError) {
            throw AssertionError("$where: ${unringed.message}", unringed)
        }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales() = listOf(1f, 1.15f, 1.3f, 2f)
    }
}
