package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Sort on Films and Shows.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SortTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.openFilms()
        // Up to the sort line, whose one control is Sort.
        compose.press(KEYCODE_DPAD_UP)
    }

    // Decision 55: the menu hangs 16 px under the pill, 560 wide, and focus opens on the row in use.
    @Test
    fun theMenuHangsUnderThePillOnTheOrderInUse() {
        val pill = compose.focusedBounds()

        compose.press(KEYCODE_DPAD_CENTER)

        val menu = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertEquals("the menu's top under the pill", pill.bottom + 16f, menu.top, 1f)
        assertEquals("the menu's width", 560f, menu.width, 1f)
        compose.assertFocused("Title, A to Z")
    }

    @Test
    fun theMenuOpensOnTheOrderInUse() {
        compose.assertFocused("Sort: Title, A to Z")

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Title, A to Z")
        listOf("Title, Z to A", "Newest added", "Oldest added").forEach { order ->
            compose.press(KEYCODE_DPAD_DOWN)
            compose.assertFocused(order)
        }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Oldest added")
    }

    // Choosing applies, closes the sheet and focuses the first card; Sort says the order in use.
    @Test
    fun newestAddedPutsTheNewestFirst() {
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(hasText("39 films")).assertIsDisplayed()
        compose.onNode(control("Sort: Newest added")).assertExists()
        // The first row in the newest order, then the card straight below its last one.
        FILMS_NEWEST.take(5).forEachIndexed { index, title ->
            if (index > 0) compose.press(KEYCODE_DPAD_RIGHT)
            compose.assertFocused(title)
            compose.assertFocusedCaption()
        }
        repeat(4) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(FILMS_NEWEST[5])
        compose.assertFocusedCaption()
    }

    @Test
    fun theOtherOrdersReverseTheseTwo() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused(LAST_FILM)
        compose.onNode(control("Sort: Title, Z to A")).assertExists()

        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Yarrow Station")
    }

    @Test
    fun backClosesTheMenuUnchanged() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_BACK)

        compose.assertFocused("Sort: Title, A to Z")
        compose.onNode(hasText("Newest added")).assertDoesNotExist()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Bumper Cars")
    }

    // The order is kept for Films and Shows separately.
    @Test
    fun eachGridKeepsItsOwnOrder() {
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(hasText("27 shows")).assertIsDisplayed()
        compose.onNode(control("Sort: Title, A to Z")).assertExists()
        compose.assertFocused("Atlas of Small Things")
    }

    // Select, Down, Down and Select pressed before anything is drawn choose Newest added and reach its first card.
    @Test
    fun quickPressesChooseAnOrderAndReachItsFirstCard() {
        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER)

        compose.assertFocused(FILMS_NEWEST.first())
        compose.assertFocusedCaption()
    }
}
