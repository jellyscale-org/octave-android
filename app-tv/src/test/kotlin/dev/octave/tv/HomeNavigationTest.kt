package dev.octave.tv

import android.text.format.DateFormat
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import java.util.Date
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

// What a viewer with a remote and nothing to continue sees on Home: the newest title leads on its picture, Play
// focused, Details beside it, then Recently added. No Continue watching, no Resume, no watched state, no place line.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // The lead is Recently added's newest title, The Long Quiet, with its kind and year; it leaves the row.
    @Test
    fun opensOnPlayUnderTheLeadsWords() {
        compose.assertFocused("Play")
        compose.onNode(hasText("The Long Quiet") and isHeading()).assertIsDisplayed()
        compose.onNode(hasText("Film · 2022")).assertIsDisplayed()
        compose.card("Details").assertIsDisplayed()
        compose.onNode(hasText("Recently added") and isHeading()).assertIsDisplayed()
        compose.card("The Long Quiet").assertDoesNotExist()
        compose.card("East of the Orchard").assertIsDisplayed()
    }

    // With nothing to continue, nothing on Home says where the viewer is in a title, or that they have watched it.
    @Test
    fun noContinueWatchingResumeWatchedStateOrPlaceLineShows() {
        listOf("Continue watching", "Resume", "Mark as watched", "Watched").forEach { words ->
            compose.onNode(hasText(words, substring = true) or hasContentDescription(words, substring = true))
                .assertDoesNotExist()
        }
        val places = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        assertEquals(0, places.fetchSemanticsNodes().size)
    }

    // Play says the running time and when the film ends if played now.
    @Test
    fun playSaysTheRunningTimeAndWhenTheFilmEnds() {
        compose.mainClock.advanceTimeBy(1_000)
        // A clock time never breaks from its AM or PM.
        val lines = endings("1 h 57 min", minutes = 117).map { it.replace(" AM", " AM").replace(" PM", " PM") }
        val anyLine = lines.map { hasText(it) }.reduce { either, other -> either or other }
        compose.onNode(anyLine, true).assertIsDisplayed()
    }

    @Test
    fun theLeadStaysAsFocusMovesAlongTheRow() {
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.mainClock.advanceTimeBy(1_000)

        compose.onNode(hasText("The Long Quiet") and isHeading()).assertIsDisplayed()
        compose.onNode(hasText("Copper Sky") and isHeading()).assertDoesNotExist()
    }

    @Test
    fun rightStopsAtDetailsAndLeftFromPlayReachesTheRail() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Details")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Details")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Play")
    }

    @Test
    fun theRowKeepsItsPlaceAndStopsAtItsEnds() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("East of the Orchard")
        compose.assertRingAroundFocus()
        repeat(15) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("The Glass Sea")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("The Glass Sea")

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Glass Sea")
        compose.assertFocusedCaption()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Glass Sea")

        // Left from the row's first card reaches the rail, and Right returns.
        repeat(15) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.assertFocused("East of the Orchard")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("East of the Orchard")
    }

    @Test
    fun downFromEitherButtonReachesTheRowAndUpReturnsToPlay() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("East of the Orchard")
        compose.assertFocusedCaption()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)

        // From any card, Up lands on Play, whichever button is nearer.
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Hum")
    }

    // Details opens the lead's own title page in two presses: Right, then Select. Back returns to Details.
    @Test
    fun detailsOpensTheLeadsPage() {
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Details")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play, 1 hour 57 minutes"))
        compose.onNode(hasText("The Long Quiet") and isHeading()).assertIsDisplayed()

        compose.press(KEYCODE_BACK)
        compose.assertFocused("Details")
    }

    // A Recently added card opens its own page; Back returns to the card.
    @Test
    fun aCardOpensItsPage() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.onNode(hasText("East of the Orchard") and isHeading()).assertIsDisplayed()

        compose.press(KEYCODE_BACK)
        compose.assertFocused("East of the Orchard")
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

    // Up from the first line does nothing; Left reaches the rail's current button, and Right returns to Play.
    @Test
    fun upFromPlayDoesNothingAndLeftReachesTheCurrentButton() {
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Play")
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
        compose.assertFocused("Paper Lanterns")

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Bumper Cars")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Paper Lanterns")
        compose.assertFocusedCaption()
    }

    // Back from the content goes to the rail with the page where it is; Back on Home's button leaves Octave.
    @Test
    fun backGoesToTheRailWithThePageInPlaceAndASecondBackLeaves() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(1_000)
        val place = compose.focusedBounds()

        compose.press(KEYCODE_BACK)
        compose.mainClock.advanceTimeBy(1_000)
        compose.assertFocused("Home")
        assertEquals(place, compose.card("Paper Lanterns").fetchSemanticsNode().boundsInRoot)
        assertFalse(compose.activity.isFinishing)

        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

    // Back from Play goes to the rail too, and Right returns to Play.
    @Test
    fun backFromPlayGoesToTheRail() {
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Home")
        assertFalse(compose.activity.isFinishing)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Play")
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
    fun rightAfterBackFromTheRowReturnsToItsCard() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Paper Lanterns")
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Paper Lanterns")

        // And with nothing drawn between the two presses.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.pressTogether(KEYCODE_BACK, KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Hum")
        compose.assertFocusedCaption()
    }

    @Test
    fun quickUpThenDownKeepsTheRowInPlace() {
        compose.press(KEYCODE_DPAD_DOWN)
        val top = compose.focusedBounds().top

        compose.pressTogether(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN)

        compose.assertFocused("East of the Orchard")
        assertEquals(top, compose.focusedBounds().top, 1f)
        compose.assertFocusedCaption()
    }

    @Test
    fun playIsOnScreenAtOnceGoingUpFromTheRow() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.autoAdvance = false

        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeByFrame()

        compose.card("Play").assertIsDisplayed()
    }

    // Down from the lead keeps the row's captions inside the safe area; Up puts the lead back. The rail never moves.
    @Test
    fun downFromTheLeadKeepsTheRowInsideTheSafeAreaAndTheRailStill() {
        val rail = compose.card("Home").fetchSemanticsNode().boundsInRoot
        val lead = compose.card("Play").fetchSemanticsNode().boundsInRoot.top
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(1_000)

        assertEquals(rail, compose.card("Home").fetchSemanticsNode().boundsInRoot)
        val caption = compose.focusedArea("card-caption").bottom
        assertTrue("the row ends at $caption", caption <= SAFE_FOOT)

        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(lead, compose.card("Play").fetchSemanticsNode().boundsInRoot.top, 1f)
        assertEquals(rail, compose.card("Home").fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun choosingHomeAgainKeepsTheCardsWords() {
        // The row scrolled until its first cards are cut.
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(7) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)

        compose.assertFocused("The Understudies")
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
        compose.mainClock.advanceTimeBy(1_000)
        val (name, cut) = cards().first { (_, bounds) -> bounds.right == SCREEN_WIDTH }

        // The caption's lines are the foot of the card, drawn right up to the edge; none are drawn on the picture.
        val screen = compose.screen()
        screen.assertWords(cut.copy(top = cut.bottom - CAPTION_FOOT))
        val picture = hasTestTag("card-picture") and hasAnyAncestor(control(name))
        screen.assertNoWords(compose.onNode(picture, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot)
    }

    @Test
    fun aCardTheLeftEdgeCutsShowsItsCaption() {
        // Far enough right that the first cards are scrolled off the screen.
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(9) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.mainClock.advanceTimeBy(1_000)

        val (_, cut) = cards().first { (_, bounds) -> bounds.left == 0f }
        compose.screen().assertWords(cut.copy(top = cut.bottom - CAPTION_FOOT))
    }

    @Test
    fun screenReadersHearTheLeadAndEachCardInFullWords() {
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNode(isFocused()).assert(SemanticsMatcher("names Play and the running time") { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any {
                it.startsWith("Play, 1 hour 57 minutes, ends at ")
            }
        })
        compose.card("Details").assertExists()

        val card = compose.card("East of the Orchard")
        card.assertContentDescriptionEquals("East of the Orchard, 2020")
        // Select opens it.
        card.assert(SemanticsMatcher("Select opens it") { it.config[SemanticsActions.OnClick].label == null })

        // A title with no picture says so.
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(15) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.card("The Glass Sea").assertContentDescriptionEquals("The Glass Sea, no picture, 2020")
    }

    @Test
    fun theSameCardHasFocusAfterAndroidRebuildsTheScreen() {
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }

        compose.activityRule.scenario.recreate()

        compose.assertFocused("Hum")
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

    // With Play focused, the row under the lead draws nothing past the safe area's foot: at the default size its
    // captions show inside it; larger, only its pictures show.
    @Test
    fun theRowUnderPlayStaysInTheSafeArea() = assertRowUnderPlayInTheSafeArea()

    @Test
    @Config(fontScale = 1.15f)
    fun theRowUnderPlayStaysInTheSafeAreaWithSlightlyBiggerText() = assertRowUnderPlayInTheSafeArea()

    @Test
    @Config(fontScale = 1.29f)
    fun theRowUnderPlayStaysInTheSafeAreaJustBelowLargeText() = assertRowUnderPlayInTheSafeArea()

    private fun assertRowUnderPlayInTheSafeArea() {
        compose.mainClock.advanceTimeBy(1_000)
        compose.assertFocused("Play")
        compose.screen().assertNoWords(Rect(0f, SAFE_FOOT.toFloat(), SCREEN_WIDTH, SCREEN_HEIGHT))
        val pictures = compose.onAllNodes(hasTestTag("card-picture"), useUnmergedTree = true).fetchSemanticsNodes()
        val foot = pictures.maxOf { it.boundsInRoot.bottom }
        assertTrue("the row's pictures under Play end at $foot", foot <= SAFE_FOOT)
    }

    private fun assertEveryCardStaysInTheSafeArea() {
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(ROW_CARDS) { index ->
            if (index > 0) compose.press(KEYCODE_DPAD_RIGHT)
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            val foot = compose.focusedBounds().bottom
            assertTrue("card ${index + 1} of $ROW_CARDS ends at $foot", foot <= SAFE_FOOT)
            compose.assertFocusedCaption()
        }
    }

    // Every card laid out in the row: its name, as its accessible name starts, and where it is on the screen.
    private fun cards(): List<Pair<String, Rect>> {
        val card = hasClickAction() and hasAnyDescendant(hasTestTag("card-picture"))
        return compose.onAllNodes(card, useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
            val name = node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() ?: return@mapNotNull null
            name.substringBefore(",") to node.boundsInRoot
        }
    }

    // The time and when it ends, as the device shows clock times: counted from this minute or the one before, in
    // case the minute turned since Play was drawn.
    private fun endings(length: String, minutes: Int): List<String> {
        val format = DateFormat.getTimeFormat(ApplicationProvider.getApplicationContext())
        val ends = System.currentTimeMillis() + minutes * 60_000L
        return listOf(ends, ends - 60_000L).map { "$length, ends at ${format.format(Date(it))}" }
    }

    private companion object {
        const val SAFE_FOOT = 1080 - 54
        const val SCREEN_WIDTH = 1920f
        const val SCREEN_HEIGHT = 1080f
        const val CAPTION_FOOT = 72
        const val ROW_CARDS = 16
    }
}
