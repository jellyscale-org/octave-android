package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.octave.tv.home.HomeCard
import dev.octave.tv.home.LETTER_TAG
import dev.octave.tv.home.NAME_TAG
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.ui.theme.OctaveTheme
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

    // A Continue watching card keeps its ring and its words when focused; the mark it once carried over its picture is
    // gone for good, and only the ring and the lift show its focus.
    @Test
    fun aFocusedContinueWatchingCardKeepsItsRingAndItsWords() {
        compose.waitForFocus("Resume")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Quiet Coast, 1961")

        compose.assertFocusedCaption()
    }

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

// A card too narrow for its words, as a row shrinks its pictures to make room, still shows the name it has room for.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class ShrunkHomeCardTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun aShrunkCardShowsTheNameItHasRoomFor() {
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                HomeCard(SampleCard("It", SampleKind.Film(2019), note = null), wide = false, shrinkSteps = 2, focused = true, captioned = { true })
            }
        }

        compose.onNode(hasTestTag(NAME_TAG) and hasText("It"), useUnmergedTree = true).assertExists()
        compose.onNode(hasTestTag(LETTER_TAG), useUnmergedTree = true).assertDoesNotExist()
    }
}

private fun letter(title: String) = hasTestTag(LETTER_TAG) and hasText(title.take(1))
