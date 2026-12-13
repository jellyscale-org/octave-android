package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.home.LETTER_TAG
import dev.octave.tv.home.NAME_TAG
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The screens that draw a type card. A card with room for its name shows it; only a card with no room shows its first
// letter alone, so a focused card in a row and a card in the grid above the default text size are checked here.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = PostersApp::class)
class HomeTypeCardTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // Home's Recently added row holds a show with no picture, which draws a type card.
    @Test
    fun aFocusedCardWithNoPictureShowsItsName() {
        compose.waitForFocus("Resume")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Quiet Coast, 1961")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("The Harbour, no picture")

        compose.onNode(hasTestTag(NAME_TAG) and hasText("The Harbour") and hasAnyAncestor(isFocused()), useUnmergedTree = true)
            .assertExists()
        compose.onNode(letter("The Harbour") and hasAnyAncestor(isFocused()), useUnmergedTree = true).assertDoesNotExist()
    }
}

// Above the default text size a grid card draws its picture in a 200 canvas px slot, which its type card fills.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 1.3f)
class LargeTextGridTypeCardTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun aCardWithNoPictureShowsItsNameInItsSlot() {
        compose.openShows()
        compose.press(KEYCODE_DPAD_DOWN)

        compose.onNode(hasTestTag(NAME_TAG) and hasText("Ink and Estuary"), useUnmergedTree = true).assertExists()
    }
}

private fun letter(title: String) = hasTestTag(LETTER_TAG) and hasText(title.take(1))
