package dev.octave.tv
import dev.octave.tv.ui.theme.BUTTON_LIFT

import dev.octave.session.SignInState
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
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

private const val NEW_CODE = "New code"

// The rows of the field's own ink within a band round it, so words drawn past its edge are read too.
private fun AndroidComposeTestRule<*, *>.wordRowsNear(field: Rect): List<Int> {
    val screen = screen()
    val ink = StandardColors.textPrimary.toArgb()
    val columns = field.left.toInt() until field.right.toInt()
    val lines = field.top.toInt() - BAND until field.bottom.toInt() + BAND
    return lines.filter { line -> columns.any { column -> screen.getPixel(column, line) == ink } }
}

// Far enough to catch a line drawn past the field's edge, and short of the label above it.
private const val BAND = 24
private const val OTHER_SERVER = "Use another server"

// At 200% text: the address step is one column, and on the code screen the code, its QR code and the buttons stay
// on the right, one above the other; the steps are a block on the left that Left reaches and Up and Down scroll.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 2f, application = SignInApp::class)
class SignInLargeTextTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val server get() = ApplicationProvider.getApplicationContext<SignInApp>().signIn

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForTheAddress()
    }

    // At 200% text the field still holds the address: every line of ink sits inside it, and the whole field inside
    // the safe area.
    @Test
    fun theFieldHoldsTheAddressAtLargerText() {
        compose.typeAddress("media.example.com")

        val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode().boundsInRoot
        val ink = compose.wordRowsNear(field)
        assertTrue("no words drawn in the field", ink.isNotEmpty())
        assertTrue("the words run above the field: $ink in $field", ink.first() >= field.top)
        assertTrue("the words run below the field: $ink in $field", ink.last() < field.bottom)
        compose.assertFocusedInsideTheSafeArea("the field")
    }

    @Test
    fun theAddressStepIsOneColumnWithItsControlsInside() {
        compose.assertFocusedInsideTheSafeArea("the field")
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Continue", compose.focusedName())
        compose.assertFocusedInsideTheSafeArea("Continue")
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
    }

    @Test
    fun theButtonsAreAColumnAndLeftReadsTheSteps() {
        showCode()

        compose.onNode(hasContentDescription("Code B D F G H J K L")).assertIsDisplayed()
        compose.onNode(hasText("Left reads all the steps.")).assertIsDisplayed()
        assertEquals(NEW_CODE, compose.focusedName())
        compose.assertFocusedInsideTheSafeArea(NEW_CODE)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(OTHER_SERVER, compose.focusedName())
        compose.assertFocusedInsideTheSafeArea(OTHER_SERVER)
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(NEW_CODE, compose.focusedName())

        compose.press(KEYCODE_DPAD_LEFT)
        assertTrue(compose.focusedName().startsWith("Sign in"))
        compose.assertFocusedInsideTheSafeArea("the steps")
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP, KEYCODE_DPAD_LEFT).forEach { key ->
            compose.press(key)
            assertTrue(compose.focusedName().startsWith("Sign in"))
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(NEW_CODE, compose.focusedName())

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_LEFT)
        assertTrue(compose.focusedName().startsWith("Sign in"))
        compose.press(KEYCODE_BACK)
        assertEquals(NEW_CODE, compose.focusedName())
        assertFalse(compose.activity.isFinishing)
    }

    // A note goes first, where the block starts, so it is never below the fold, and is read first.
    @Test
    fun aNoteComesFirst() {
        showCode()
        server.send(SignInState.Refused("account-off", "sign-in"))
        compose.waitForIdle()

        compose.press(KEYCODE_DPAD_LEFT)

        assertTrue(compose.focusedName().startsWith("That account can’t sign in right now"))
        assertEquals(0f, stepsScrolled())
    }

    // Down in the steps brings up the lines below the block's foot, and Up takes them back. A note makes the block
    // run past its foot.
    @Test
    fun downAndUpScrollTheSteps() {
        showCode()
        server.send(SignInState.Refused("account-off", "sign-in"))
        compose.waitForIdle()
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(0f, stepsScrolled())

        compose.press(KEYCODE_DPAD_DOWN)
        val down = stepsScrolled()
        assertTrue("the steps did not scroll", down > 0f)

        compose.press(KEYCODE_DPAD_UP)
        assertEquals(0f, stepsScrolled())
    }

    private fun stepsScrolled(): Float =
        compose.onNode(isFocused()).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun showCode() {
        compose.typeAddress("media.example.com")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        server.send(waiting())
        compose.waitForIdle()
    }
}
