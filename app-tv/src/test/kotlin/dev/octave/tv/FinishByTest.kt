package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val MINUTE = 60_000L

// Finish by on Films, written from screen 02's B14, the TV supplement's FB rules and voice.md's Tonight's time. The
// evening is 21:40: the times offered are 22:30, 23:00, 23:30, 00:00 and 00:30.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class FinishByTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private lateinit var clock: TestClock

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        clock = compose.setTheEvening()
        compose.openFilms()
        compose.press(KEYCODE_DPAD_UP)
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
    }

    @After
    fun restore() = restoreTheClock()

    @Test
    fun opensOnAnyTimeThenFiveTimesHalfAnHourApart() {
        compose.assertFocused("Finish by: any time")

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Any time")
        compose.onNode(hasText("Finish by")).assertIsDisplayed()
        listOf("22:30", "23:00", "23:30", "00:00", "00:30").forEach { time ->
            compose.press(KEYCODE_DPAD_DOWN)
            compose.assertFocused(time)
        }
        // A held direction never leaves the sheet.
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("00:30")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("00:30")
    }

    @Test
    fun nothingInTheSheetMovesAsFocusMovesDownIt() {
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 5)
        compose.assertFocused("00:30")
    }

    @Test
    fun backClosesTheSheetUnchanged() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_BACK)

        compose.assertFocused("Finish by: any time")
        compose.onNode(hasText("39 films")).assertIsDisplayed()
        compose.onNode(hasText("Any time")).assertDoesNotExist()
    }

    // Each card then says how long it runs and when it ends; only what ends by the time stays.
    @Test
    fun choosingATimeKeepsWhatEndsByThenAndSaysWhenEachEnds() {
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Finish by 23:30")
        compose.onNode(hasText("26 of 39 films")).assertIsDisplayed()
        compose.card("Copper Sky").assertContentDescriptionEquals("Copper Sky, 2018, 1 h 49 min, ends at 23:29")
        compose.card("Glasshouse").assertContentDescriptionEquals("Glasshouse, 2024, 51 min left, ends at 22:31")
        compose.card("The Long Quiet").assertDoesNotExist()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Bumper Cars")
        compose.assertFocusedCaption()
    }

    @Test
    fun theSheetReopensOnTheTimeInUseAndAnyTimeTakesItOff() {
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("23:00")
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Finish by: any time")
        compose.onNode(hasText("39 films")).assertIsDisplayed()
    }

    // Shared by Films and Shows.
    @Test
    fun theTimeIsTheSameOnShows() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        // The plate's summary line also carries the time; the chip is the control the test means.
        compose.onNode(control("Finish by 22:30")).assertIsDisplayed()
        compose.card("Pip and the Paper Boats")
            .assertContentDescriptionEquals("Pip and the Paper Boats, 2 seasons, 11 min, ends at 21:51")
    }

    // A chosen time that passes returns to any time; the grid follows and focus stays on its title.
    @Test
    fun aTimeThatPassesReturnsToAnyTimeAndFocusStays() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("1 of 39 films")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Grandad’s 80th")

        clock.now = EVENING + 51 * MINUTE
        compose.mainClock.advanceTimeBy(2 * MINUTE)
        compose.waitForIdle()

        compose.onNode(hasText("39 films. Sort: Title, A to Z")).assertIsDisplayed()
        compose.assertFocused("Grandad’s 80th")
        compose.assertFocusedCaption()
    }

    // As the clock moves on, a focused title that no longer ends in time goes, and the card in its place has focus.
    @Test
    fun aFocusedTitleThatNoLongerFitsGivesFocusToTheCardInItsPlace() {
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Copper Sky")

        clock.now = EVENING + 2 * MINUTE
        compose.mainClock.advanceTimeBy(2 * MINUTE)
        compose.waitForIdle()

        compose.card("Copper Sky").assertDoesNotExist()
        compose.assertFocused("Glasshouse")
        compose.assertFocusedCaption()
    }

    // While the sheet is open, a time less than 45 minutes away leaves the list at the next minute.
    @Test
    fun theTimesMoveOnWhileTheSheetIsOpen() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("22:30")).assertIsDisplayed()

        clock.now = EVENING + 6 * MINUTE
        compose.mainClock.advanceTimeBy(2 * MINUTE)
        compose.waitForIdle()

        compose.onNode(hasText("22:30")).assertDoesNotExist()
        compose.onNode(hasText("01:00")).assertIsDisplayed()
        compose.assertFocused("Any time")
    }

    // Select, Down and Select pressed before anything is drawn choose the first time.
    @Test
    fun quickPressesChooseInTheSheetAsItOpens() {
        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER)

        compose.assertFocused("Finish by 23:00")
        compose.onNode(hasText("23:00")).assertDoesNotExist()
    }

    // The ring goes round the whole focused row of the sheet, inside the screen.
    @Test
    fun theFocusedRowIsWholeOnScreen() {
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(5) { compose.press(KEYCODE_DPAD_DOWN) }

        val row = compose.focusedBounds()
        assertTrue("the row is at $row", row.top >= 0 && row.bottom <= 1080 && row.right <= 1920)
    }

    // Once the times offered move past the time in use, it stays in the list in its place, checked, and the sheet
    // opens on it.
    @Test
    fun theTimeInUseStaysInTheListAfterTheOfferedTimesMovePast() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        clock.now = EVENING + 6 * MINUTE
        compose.mainClock.advanceTimeBy(2 * MINUTE)
        compose.waitForIdle()
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("22:30")
        compose.card("22:30").assertIsSelected()
        listOf("23:00", "23:30", "00:00", "00:30", "01:00").forEach { time ->
            compose.press(KEYCODE_DPAD_DOWN)
            compose.assertFocused(time)
        }
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Finish by 22:30")
    }

    // Across a change of clocks the times are half an hour apart on the clock the viewer reads.
    @Test
    fun acrossAChangeOfClocksTheTimesAreHalfAnHourApartOnTheClock() {
        setTheZone("America/New_York")
        clock.now = BEFORE_THE_CLOCKS_GO_BACK
        compose.mainClock.advanceTimeBy(2 * MINUTE)
        compose.waitForIdle()

        compose.press(KEYCODE_DPAD_CENTER)

        listOf("01:30", "02:00", "02:30", "03:00", "03:30").forEach { time ->
            compose.press(KEYCODE_DPAD_DOWN)
            compose.assertFocused(time)
        }
    }

    // Finish by is a menu button: it says it opens a menu, and whether the menu is open.
    @Test
    fun finishBySaysItIsAMenuAndWhetherItIsOpen() {
        val menu = hasText("Finish by: any time") and hasClickAction()
        compose.onNode(menu)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList))
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Collapse))

        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(menu)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Collapse))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Expand))
        compose.press(KEYCODE_BACK)
        compose.onNode(menu).assert(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand))
    }
}
