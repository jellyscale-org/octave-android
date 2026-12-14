package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.ui.theme.BUTTON_LIFT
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

private const val SETTINGS = "Settings"
private const val USE_ANOTHER_SERVER = "Use another server"
private const val SIGN_OUT = "Sign out"

// The account menu's rows and Sign out's question reached with the remote, whole inside the safe area and ringed, at
// the default text size, each size the TV offers and 200%.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class AccountMenuTextSizeTest(private val textScale: Float) {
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
    fun theMenuAndSignOutsQuestionAreReachedWhole() {
        compose.press(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)

        assertFocusedWhole(SETTINGS)
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole(USE_ANOTHER_SERVER)
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole(SIGN_OUT)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertFocusedWhole("Cancel", lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertFocusedWhole(SIGN_OUT, lift = BUTTON_LIFT)
        compose.press(KEYCODE_BACK)

        assertFocusedWhole(SIGN_OUT)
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
