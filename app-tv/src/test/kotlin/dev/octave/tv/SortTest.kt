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
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    // Decision 55: Sort opens its menu, a pane of orders, with focus on the one in use.
    @Test
    fun theMenuOpensOnTheOrderInUseAsAPane() {
        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle), useUnmergedTree = true).assertExists()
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

    // Choosing applies at once and closes the menu with focus back on the pill, as the Designer rules.
    @Test
    fun choosingAnOrderReturnsFocusToThePill() {
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Sort: Newest added")
        compose.onNode(hasContentDescription("39 films")).assertExists()
    }

    // Choosing applies, closes the menu on the pill, and the grid lists the newest first.
    @Test
    fun newestAddedPutsTheNewestFirst() {
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(hasContentDescription("39 films")).assertExists()
        compose.onNode(control("Sort: Newest added")).assertExists()
        // Down from the pill reaches the first card of the new order, then along its row of six.
        compose.press(KEYCODE_DPAD_DOWN)
        FILMS_NEWEST.take(6).forEachIndexed { index, title ->
            if (index > 0) compose.press(KEYCODE_DPAD_RIGHT)
            compose.assertFocused(title)
        }
        repeat(5) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName().substringBefore(',') !in FILMS_NEWEST)
    }

    @Test
    fun theOtherOrdersReverseTheseTwo() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Sort: Title, Z to A")
        compose.onNode(control("Sort: Title, Z to A")).assertExists()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(LAST_FILM)

        // Back on the pill, the menu opens on the order in use: one Down reaches Newest added.
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Sort: Newest added")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused(FILMS_NEWEST.first())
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
        compose.assertFocused("Sort: Newest added")

        // Back returns to the row and to the menu, then on to Shows, whose own order is unchanged.
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(hasContentDescription("27 shows")).assertExists()
        compose.onNode(control("Sort: Title, A to Z")).assertExists()
        compose.assertFocused("Atlas of Small Things")
    }

    // Closed, the menu takes no input: a tap where its first row sits changes nothing, and the grid keeps its order.
    @Test
    fun aTapOnTheClosedMenuChangesNothing() {
        val row = compose.onNode(hasText("Title, A to Z"), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

        compose.onRoot().performTouchInput { click(row.center) }

        compose.onNode(control("Sort: Title, A to Z")).assertExists()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Bumper Cars")
    }

    // Select, Down, Down and Select pressed before anything is drawn choose Newest added and leave focus on the pill.
    @Test
    fun quickPressesChooseAnOrderAndLeaveFocusOnThePill() {
        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER)

        compose.assertFocused("Sort: Newest added")
    }
}
