package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.semantics.SemanticsActions
import android.text.format.DateFormat
import androidx.test.core.app.ApplicationProvider
import java.util.Date
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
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

// What a viewer with a remote sees on Home.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun opensOnResumeUnderTheLeadsWords() {
        compose.assertFocused("Resume")
        compose.onNode(hasText("Saltmarsh Radio") and isHeading()).assertIsDisplayed()
        compose.onNode(hasText("Season 2, episode 4: The Night Ferry")).assertIsDisplayed()
        // The lead's title leaves Continue watching, which counts the titles after it.
        compose.card("Saltmarsh Radio").assertDoesNotExist()
        compose.onNode(hasText("5 more")).assertIsDisplayed()
    }

    // Resume says when the title ends if it is resumed now.
    @Test
    fun resumeSaysWhenTheTitleEnds() {
        compose.mainClock.advanceTimeBy(1_000)
        // A clock time never breaks from its AM or PM.
        val lines = endings("22 min left", minutes = 22).map { it.replace(" AM", "\u00A0AM").replace(" PM", "\u00A0PM") }
        val anyLine = lines.map { hasText(it) }.reduce { either, other -> either or other }
        compose.onNode(anyLine, true).assertIsDisplayed()
    }

    @Test
    fun theLeadStaysAsFocusMovesAlongTheRows() {
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.mainClock.advanceTimeBy(1_000)

        compose.onNode(hasText("Saltmarsh Radio") and isHeading()).assertIsDisplayed()
        compose.onNode(hasText("Harbour Lights") and isHeading()).assertDoesNotExist()
    }

    @Test
    fun rightStopsAtDetailsAndLeftFromResumeReachesTheRail() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Details")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Details")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Resume")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Resume")
    }

    @Test
    fun eachRowKeepsItsPlaceAndStopsAtItsEnds() {
        compose.press(KEYCODE_DPAD_DOWN)
        // Far enough right that Continue watching scrolls.
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Signal Fires")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Signal Fires")

        // A row is entered at its first card, not the nearest one. Left from it reaches the rail, and Right returns.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Long Quiet")
        compose.assertRingAroundFocus()
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("The Long Quiet")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Signal Fires")
        compose.assertRingAroundFocus()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Paper Lanterns")
    }

    @Test
    fun downFromEitherButtonReachesTheFirstRowAndUpReturnsToResume() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Nine Winters North")
        compose.assertFocusedCaption()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)

        // From any card of the first row, Up lands on Resume, whichever button is nearer.
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Resume")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Velvet Static")
    }

    // The lead's page is two presses from opening: Right to Details, then Select. Back returns to Details.
    @Test
    fun theLeadsPageOpensInTwoPresses() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Details")
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play episode 1"))

        compose.press(KEYCODE_BACK)
        compose.assertFocused("Details")
    }

    // The newest title's page is three presses from Home's opening.
    @Test
    fun theNewestTitlesPageOpensInThreePresses() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Long Quiet")
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, 1 hour 57 minutes"))
        compose.onNode(hasText("The Long Quiet") and isHeading()).assertIsDisplayed()
    }

    // Films is three presses from Home's opening: Left to the rail, Down, Select, which keeps focus on Films' button,
    // now current. Right then enters the grid at its first poster.
    @Test
    fun filmsOpensInThreePresses() {
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Films")
        compose.card("Films").assertIsSelected()
        compose.onNode(hasText("39 films")).assertIsDisplayed()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Bumper Cars")
    }

    // Up from the first line does nothing; Left reaches the rail's current button, and Right returns to Resume.
    @Test
    fun upFromResumeDoesNothingAndLeftReachesTheCurrentButton() {
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Resume")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Resume")
    }

    // Returning to Home, from its own button or from another screen's, finds it where the viewer left it.
    @Test
    fun choosingHomeReturnsToItsLastPlace() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Home")

        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Home")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Glasshouse")

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Bumper Cars")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Glasshouse")
        compose.assertFocusedCaption()
    }

    // Back from the content goes to the rail with the page where it is; Back on Home's button leaves Octave.
    @Test
    fun backGoesToTheRailWithThePageInPlaceAndASecondBackLeaves() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(1_000)
        val place = compose.focusedBounds()

        compose.press(KEYCODE_BACK)
        compose.mainClock.advanceTimeBy(1_000)
        compose.assertFocused("Home")
        assertEquals(place, compose.card("East of the Orchard").fetchSemanticsNode().boundsInRoot)
        assertFalse(compose.activity.isFinishing)

        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun quickBackAfterDownStaysInOctave() {
        compose.pressTogether(KEYCODE_DPAD_DOWN, KEYCODE_BACK)

        compose.assertFocused("Home")
        assertFalse(compose.activity.isFinishing)
    }

    @Test
    fun quickBackAfterRightFromTheRailReturnsThere() {
        compose.press(KEYCODE_DPAD_LEFT)

        compose.pressTogether(KEYCODE_DPAD_RIGHT, KEYCODE_BACK)

        compose.assertFocused("Home")
        assertFalse(compose.activity.isFinishing)
    }

    @Test
    fun quickBackAfterLeftToTheRailLeaves() {
        compose.pressTogether(KEYCODE_DPAD_LEFT, KEYCODE_BACK)

        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun rightAfterBackFromALowerRowReturnsToItsCard() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Long Quiet")
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("The Long Quiet")

        // And with nothing drawn between the two presses.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.pressTogether(KEYCODE_BACK, KEYCODE_DPAD_RIGHT)
        compose.assertFocused("East of the Orchard")
        compose.assertFocusedCaption()
    }

    @Test
    fun quickUpThenDownKeepsTheLowerRowInPlace() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        val top = compose.focusedBounds().top

        compose.pressTogether(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN)

        compose.assertFocused("The Long Quiet")
        assertEquals(top, compose.focusedBounds().top, 1f)
        compose.assertFocusedCaption()
    }

    @Test
    fun theFocusedCardIsOnScreenAtOnceGoingUpARow() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.autoAdvance = false

        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeByFrame()

        compose.card("Nine Winters North").assertIsDisplayed()
    }

    // Down from the lead moves the page up, so the first row's captions end inside the safe area; Up moves it back.
    // The rail never moves.
    @Test
    fun downFromTheLeadMovesThePageButNotTheRail() {
        val rail = compose.card("Home").fetchSemanticsNode().boundsInRoot
        val lead = compose.card("Resume").fetchSemanticsNode().boundsInRoot.top
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(1_000)

        assertEquals(rail, compose.card("Home").fetchSemanticsNode().boundsInRoot)
        assertTrue("the row ends at ${compose.focusedArea("card-caption").bottom}", compose.focusedArea("card-caption").bottom <= SAFE_FOOT)

        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(lead, compose.card("Resume").fetchSemanticsNode().boundsInRoot.top, 1f)
        assertEquals(rail, compose.card("Home").fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun choosingHomeAgainKeepsTheCardsWords() {
        // Both rows scrolled until their first cards are cut.
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(7) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.assertFocused("The Cartographer’s Daughter")
        compose.assertFocusedCaption()
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Signal Fires")
        compose.assertFocusedCaption()
    }

    // In the focused row, below large text, the right edge may cut a caption; the picture still holds no words.
    @Test
    fun aCardTheRightEdgeCutsShowsItsCaption() = assertTheRightCutCardShowsItsCaption()

    @Test
    @Config(fontScale = 1.29f)
    fun justBelowLargeTextACardTheRightEdgeCutsShowsItsCaption() = assertTheRightCutCardShowsItsCaption()

    private fun assertTheRightCutCardShowsItsCaption() {
        compose.press(KEYCODE_DPAD_DOWN)
        val cut = compose.card("Signal Fires").fetchSemanticsNode().boundsInRoot
        assertEquals("the card is not cut by the edge", SCREEN_WIDTH, cut.right, 0f)

        // The caption's lines are the foot of the card, drawn right up to the edge; none are drawn on the picture.
        val screen = compose.screen()
        screen.assertWords(cut.copy(top = cut.bottom - CAPTION_FOOT))
        val picture = hasTestTag("card-picture") and hasAnyAncestor(control("Signal Fires"))
        screen.assertNoWords(compose.onNode(picture, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun aCardTheLeftEdgeCutsShowsItsCaption() {
        // Far enough right that the first card is partly off the screen.
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }

        val cut = compose.card("Nine Winters North").fetchSemanticsNode().boundsInRoot

        assertEquals("the card is not cut by the edge", 0f, cut.left, 0f)
        compose.screen().assertWords(cut.copy(top = cut.bottom - CAPTION_FOOT))
    }

    @Test
    fun screenReadersHearTheLeadAndEachCardInFullWords() {
        compose.mainClock.advanceTimeBy(1_000)
        val resume = compose.onNode(isFocused())
        resume.assert(SemanticsMatcher("names Resume and the place") { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any {
                it.startsWith("Resume, 22 minutes left")
            }
        })
        compose.card("Details").assertExists()

        val card = compose.card("Nine Winters North")
        card.assertContentDescriptionEquals("Nine Winters North, 2021, 1 hour 12 minutes left")
        card.assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        // Select resumes it, as the play mark on its picture shows.
        card.assert(SemanticsMatcher("Select resumes") { it.config[SemanticsActions.OnClick].label == "Resume" })

        // A title with no picture says so.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(16) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.card("The Glass Sea").assertContentDescriptionEquals("The Glass Sea, no picture, 2020")
        compose.card("The Glass Sea")
            .assert(SemanticsMatcher("Select opens it") { it.config[SemanticsActions.OnClick].label == null })
    }

    @Test
    fun theSameCardHasFocusAfterAndroidRebuildsTheScreen() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }

        compose.activityRule.scenario.recreate()

        compose.assertFocused("Paper Lanterns")
        compose.assertFocusedCaption()
    }

    // The spec keeps text and controls 54 px clear of the foot of the 1080 px screen.
    @Test
    fun everyFocusedCardStaysInTheSafeArea() = assertEveryCardStaysInTheSafeArea()

    @Test
    @Config(fontScale = 1.15f)
    fun everyFocusedCardStaysInTheSafeAreaWithSlightlyBiggerText() = assertEveryCardStaysInTheSafeArea()

    @Test
    @Config(fontScale = 1.29f)
    fun everyFocusedCardStaysInTheSafeAreaJustBelowLargeText() =
        // Here the pictures give way to their captions; the ring goes round the picture, however narrow.
        assertEveryCardStaysInTheSafeArea()

    private fun assertEveryCardStaysInTheSafeArea() {
        compose.press(KEYCODE_DPAD_DOWN)
        listOf(5, 17).forEach { cards ->
            repeat(cards) { index ->
                if (index > 0) compose.press(KEYCODE_DPAD_RIGHT)
                compose.mainClock.advanceTimeBy(1_000)
                compose.waitForIdle()
                val foot = compose.focusedBounds().bottom
                assertTrue("card ${index + 1} of $cards ends at $foot", foot <= SAFE_FOOT)
                compose.assertFocusedCaption()
            }
            compose.press(KEYCODE_DPAD_DOWN)
        }
    }

    // The time and when it ends, as the device shows clock times: counted from this minute or the one before, in
    // case the minute turned since Resume was drawn.
    private fun endings(length: String, minutes: Int): List<String> {
        val format = DateFormat.getTimeFormat(ApplicationProvider.getApplicationContext())
        val ends = System.currentTimeMillis() + minutes * 60_000L
        return listOf(ends, ends - 60_000L).map { "$length, ends at ${format.format(Date(it))}" }
    }

    private companion object {
        const val SAFE_FOOT = 1080 - 54
        const val SCREEN_WIDTH = 1920f
        const val CAPTION_FOOT = 72
    }
}
