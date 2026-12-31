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
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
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

// What a viewer with a remote and nothing to continue sees on Home: the newest title leads on its picture with no
// facts line, Play focused, Details beside it, then Recently added (first card kept, no captions, clipped 12 px at foot).
// Down moves Recently added up to its poster-row place (heading y 508, posters y 586), with title and facts above.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeNavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // With nothing to continue, The Long Quiet leads with no facts line and stays in Recently added as the first card.
    @Test
    fun opensOnPlayUnderTheLeadsWords() {
        compose.assertFocused("Play")
        compose.onNode(hasText("The Long Quiet") and isHeading()).assertIsDisplayed()
        compose.onNode(hasText("Film · 2022")).assertDoesNotExist()
        compose.card("Details").assertIsDisplayed()
        compose.onNode(hasText("Recently added") and isHeading()).assertIsDisplayed()
        compose.card("The Long Quiet").assertIsDisplayed()
        compose.card("East of the Orchard").assertIsDisplayed()
        compose.onNode(hasTestTag("card-caption"), useUnmergedTree = true).assertDoesNotExist()
    }

    // With nothing to continue, nothing on Home says where the viewer is in a title, or that they have watched it.
    @Test
    fun noContinueWatchingResumeWatchedStateOrPlaceLineShows() {
        listOf("Continue watching", "Resume", "Start over", "Mark as watched", "Watched").forEach { words ->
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
        val lines = endings("1 h 57 min", minutes = 117).map { it.replace(" AM", " AM").replace(" PM", " PM") }
        val anyLine = lines.map { hasText(it) }.reduce { either, other -> either or other }
        compose.onNode(anyLine, true).assertIsDisplayed()
    }

    // Moving focus along Recently added updates the big title and facts line immediately to the focused card.
    @Test
    fun theLeadStaysAsFocusMovesAlongTheRow() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Long Quiet")
        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Copper Sky")
        compose.onNode(hasText("Copper Sky") and isHeading()).assertIsDisplayed()
        compose.onNode(hasText("Film · 2018")).assertIsDisplayed()
        compose.onNode(hasText("The Long Quiet") and isHeading()).assertDoesNotExist()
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
        compose.assertFocused("The Long Quiet")
        compose.assertRingAroundFocus()
        repeat(16) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("The Glass Sea")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("The Glass Sea")

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Glass Sea")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Glass Sea")

        // Left from the row's first card reaches the rail, and Right returns.
        repeat(16) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.assertFocused("The Long Quiet")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("The Long Quiet")
    }

    @Test
    fun downFromEitherButtonReachesTheRowAndUpReturnsToPlay() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("The Long Quiet")
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Paper Lanterns")

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Paper Lanterns")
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
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.onNode(hasText("East of the Orchard") and isHeading()).assertIsDisplayed()

        compose.press(KEYCODE_BACK)
        compose.assertFocused("East of the Orchard")
    }

    @Test
    fun filmsOpensInThreePresses() {
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Bumper Cars")
        compose.card("Films").assertIsSelected()
        compose.onNode(hasContentDescription("39 films")).assertExists()
    }

    @Test
    fun upFromPlayDoesNothingAndLeftReachesTheCurrentButton() {
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Play")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Home")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Play")
    }

    @Test
    fun choosingHomeReturnsToItsLastPlace() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Home")

        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("East of the Orchard")

        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("Bumper Cars")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.assertFocused("East of the Orchard")
    }

    @Test
    fun backGoesToTheRailWithThePageInPlaceAndASecondBackLeaves() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.mainClock.advanceTimeBy(1_000)
        val place = compose.focusedBounds()

        compose.press(KEYCODE_BACK)
        compose.mainClock.advanceTimeBy(1_000)
        compose.assertFocused("Home")
        assertEquals(place.translate(MENU_PUSH, 0f), compose.card("East of the Orchard").fetchSemanticsNode().boundsInRoot)
        assertFalse(compose.activity.isFinishing)

        compose.press(KEYCODE_BACK)
        assertTrue(compose.activity.isFinishing)
    }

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
        compose.assertFocused("East of the Orchard")
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("East of the Orchard")

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.pressTogether(KEYCODE_BACK, KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Paper Lanterns")
    }

    @Test
    fun quickUpThenDownKeepsTheRowInPlace() {
        compose.press(KEYCODE_DPAD_DOWN)
        val top = compose.focusedBounds().top

        compose.pressTogether(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN)

        compose.assertFocused("The Long Quiet")
        assertEquals(top, compose.focusedBounds().top, 1f)
    }

    @Test
    fun playIsOnScreenAtOnceGoingUpFromTheRow() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.autoAdvance = false

        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeByFrame()

        compose.card("Play").assertIsDisplayed()
    }

    // Down from the empty-CW lead brings Recently added to its fixed poster-row place (y 586..946), rail still.
    @Test
    fun downFromTheLeadKeepsTheRowInsideTheSafeAreaAndTheRailStill() {
        val rail = compose.card("Home").fetchSemanticsNode().boundsInRoot
        val lead = compose.card("Play").fetchSemanticsNode().boundsInRoot.top
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(1_000)

        assertEquals(rail, compose.card("Home").fetchSemanticsNode().boundsInRoot)
        assertEquals(586f, compose.focusedBounds().top, 1f)
        assertEquals(946f, compose.focusedBounds().bottom, 1f)

        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(lead, compose.card("Play").fetchSemanticsNode().boundsInRoot.top, 1f)
        assertEquals(rail, compose.card("Home").fetchSemanticsNode().boundsInRoot)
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
        card.assert(SemanticsMatcher("Select opens it") { it.config[SemanticsActions.OnClick].label == null })

        compose.press(KEYCODE_DPAD_DOWN)
        repeat(16) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.card("The Glass Sea").assertContentDescriptionEquals("The Glass Sea, no picture, 2020")
    }

    @Test
    fun theSameCardHasFocusAfterAndroidRebuildsTheScreen() {
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }

        compose.activityRule.scenario.recreate()

        compose.assertFocused("Paper Lanterns")
    }

    // Focused poster cards stay at fixed y 586..946 inside the safe area across text sizes below 130%.
    @Test
    fun everyFocusedCardStaysInTheSafeArea() = assertEveryCardStaysInTheSafeArea()

    @Test
    @Config(fontScale = 1.15f)
    fun everyFocusedCardStaysInTheSafeAreaWithSlightlyBiggerText() = assertEveryCardStaysInTheSafeArea()

    @Test
    @Config(fontScale = 1.29f)
    fun everyFocusedCardStaysInTheSafeAreaJustBelowLargeText() = assertEveryCardStaysInTheSafeArea()

    // With nothing to continue and Play focused, Recently added starts at y 732 (last 12 px cut by screen foot 1080).
    @Test
    fun theRowUnderPlayStaysInTheSafeArea() = assertRowUnderPlayPlaces()

    @Test
    @Config(fontScale = 1.15f)
    fun theRowUnderPlayStaysInTheSafeAreaWithSlightlyBiggerText() = assertRowUnderPlayPlaces()

    @Test
    @Config(fontScale = 1.29f)
    fun theRowUnderPlayStaysInTheSafeAreaJustBelowLargeText() = assertRowUnderPlayPlaces()

    private fun assertRowUnderPlayPlaces() {
        compose.mainClock.advanceTimeBy(1_000)
        compose.assertFocused("Play")
        val pictures = compose.onAllNodes(hasTestTag("card-picture"), useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(732f, pictures.minOf { it.boundsInRoot.top }, 1f)
        assertEquals(1092f, pictures.maxOf { it.boundsInRoot.bottom }, 1f)
    }

    private fun assertEveryCardStaysInTheSafeArea() {
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(ROW_CARDS) { index ->
            if (index > 0) compose.press(KEYCODE_DPAD_RIGHT)
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
            val foot = compose.focusedBounds().bottom
            assertTrue("card ${index + 1} of $ROW_CARDS ends at $foot", foot <= SAFE_FOOT)
        }
    }

    private fun endings(length: String, minutes: Int): List<String> {
        val format = DateFormat.getTimeFormat(ApplicationProvider.getApplicationContext())
        val ends = System.currentTimeMillis() + minutes * 60_000L
        return listOf(ends, ends - 60_000L).map { "$length, ends at ${format.format(Date(it))}" }
    }

    private companion object {
        const val SAFE_FOOT = 1080 - 54
        const val ROW_CARDS = 17
    }
}

private const val MENU_PUSH = 248f
