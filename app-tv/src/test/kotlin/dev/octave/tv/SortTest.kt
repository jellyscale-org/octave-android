package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Sort on Films and Shows, written from screen 02's B6 and the TV supplement's F3 and F4.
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
        // Up to the filter line, then Right past every filter to Sort, the line's last stop.
        compose.press(KEYCODE_DPAD_UP)
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
    }

    @Test
    fun theSheetOpensOnTheOrderInUse() {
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

        compose.onNode(hasText("39 films. Sort: Newest added")).assertIsDisplayed()
        FILMS_NEWEST.forEach { title ->
            compose.assertFocused(title)
            compose.assertFocusedCaption()
            compose.press(KEYCODE_DPAD_RIGHT)
        }
    }

    @Test
    fun theOtherOrdersReverseTheseTwo() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused(LAST_FILM)
        compose.onNode(hasText("39 films. Sort: Title, Z to A")).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_UP)
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Yarrow Station")
    }

    @Test
    fun backClosesTheSheetUnchanged() {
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

        compose.onNode(hasText("27 shows. Sort: Title, A to Z")).assertIsDisplayed()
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
