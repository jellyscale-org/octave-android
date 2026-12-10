package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyChild
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The quick filters on Films and Shows, written from screen 02's B14 and the TV supplement's QF and F rules.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class QuickFilterTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
        compose.openFilms()
        compose.press(KEYCODE_DPAD_UP)
    }

    @After
    fun restore() = restoreTheClock()

    @Test
    fun allIsChosenWithNoFilterOn() {
        compose.assertFocused("All")
        compose.card("All").assertIsOn()
        compose.card("Not watched yet").assertIsOff()
    }

    // Applied at once; focus stays on the filter; Down reaches the changed grid's first card.
    @Test
    fun notWatchedYetHidesWhatWasWatched() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("Not watched yet")
        compose.card("Not watched yet").assertIsOn()
        compose.card("All").assertIsOff()
        compose.onNode(hasText("34 of 39 films")).assertIsDisplayed()
        FILMS_WATCHED.forEach { compose.card(it).assertDoesNotExist() }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Bumper Cars")
    }

    // Started titles are not watched yet, so the two combine to what is under way.
    @Test
    fun inProgressCombinesWithNotWatchedYet() {
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("4 of 39 films")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(hasText("4 of 39 films")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_DOWN)
        FILMS_IN_PROGRESS.forEach { title ->
            compose.assertFocused(title)
            compose.assertFocusedCaption()
            compose.press(KEYCODE_DPAD_RIGHT)
        }
    }

    // Selecting a filter again takes it off.
    @Test
    fun aSecondSelectTakesAFilterOff() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.press(KEYCODE_DPAD_CENTER)

        compose.card("Not watched yet").assertIsOff()
        compose.card("All").assertIsOn()
        compose.onNode(hasText("39 films")).assertIsDisplayed()
    }

    @Test
    fun upFromTheGridLandsOnTheFirstFilterInUse() {
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.press(KEYCODE_DPAD_UP)

        compose.assertFocused("In progress")
    }

    @Test
    fun allTakesEveryOtherFilterOff() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_LEFT) }

        compose.press(KEYCODE_DPAD_CENTER)

        compose.assertFocused("All")
        compose.card("All").assertIsOn()
        compose.card("Not watched yet").assertIsOff()
        compose.card("In progress").assertIsOff()
        compose.onNode(hasText("39 films")).assertIsDisplayed()
    }

    // A filter that finds nothing says so, and All, the way back to everything, takes focus.
    @Test
    fun aFilterThatFindsNothingFocusesAll() {
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        // 22:30, which none of the started films can reach.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(hasText("No films match these filters")).assertIsDisplayed()
        compose.onNode(hasText("0 of 39 films")).assertIsDisplayed()
        compose.assertFocused("All")
        // Nothing to go down to.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("All")

        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Bumper Cars")
    }

    @Test
    fun backFromAFilterThatFindsNothingGoesToTheTopBar() {
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.press(KEYCODE_BACK)

        compose.assertFocused("Films")
    }

    // Filters belong to their own grid and are kept while the viewer is away.
    @Test
    fun eachGridKeepsItsOwnFilters() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(hasText("27 shows. Sort: Title, A to Z")).assertIsDisplayed()
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("Not watched yet. 34 of 39 films. Sort: Title, A to Z")).assertIsDisplayed()
    }

    // Choosing and moving on before anything is drawn: Down reaches the first card of the changed grid.
    @Test
    fun aQuickSelectAndDownReachesTheNewFirstCard() {
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN)

        compose.assertFocused("Glasshouse")
        compose.assertFocusedCaption()
    }

    // The quick filters are one group for a screen reader, holding the four filters and nothing else.
    @Test
    fun theQuickFiltersAreOneGroup() {
        val group = compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.IsTraversalGroup, true) and
                hasAnyChild(hasText("All")),
        ).fetchSemanticsNode()

        val names = group.children.map { it.config.getOrNull(SemanticsProperties.Text)?.joinToString() }
        assertEquals(listOf("All", "Not watched yet", "In progress", "Finish by: any time"), names)
    }
}
