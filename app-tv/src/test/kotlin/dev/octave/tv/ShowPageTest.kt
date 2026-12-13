package dev.octave.tv
import dev.octave.tv.ui.theme.BUTTON_LIFT

import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.text.TextLayoutResult
import dev.octave.tv.title.NOTE_CHEVRON
import org.junit.After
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

// A show's page with the remote, on the evening the Finish by tests are set in: 21:40. The viewer is 22 minutes
// from the end of Season 2's fourth episode; the fifth runs 54 minutes and the sixth 51.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class ShowPageTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() = restoreTheClock()

    // The stage opens on the action, carrying the episode's place; under it the tabs, the action's season open, and
    // its cards, each with its meta line.
    @Test
    fun aShowUnderWayOpensOnTheEpisodeItResumes() {
        compose.openSaltmarshRadio()

        assertEquals(RESUME, compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.onAllNodes(hasText("22 min left, ends at 22:02")).onFirst().assertIsDisplayed()
        compose.onNode(hasText("Show · 2023 · 3 seasons")).assertIsDisplayed()
        compose.card("Season 2").assertIsSelected()
        compose.card("Season 1").assertIsNotSelected()
        compose.card("Season 3").assertIsNotSelected()
        compose.onNode(hasText("Episode 4, 22 min left")).assertExists()
        compose.onNode(hasText("Episode 1, 51 min, Watched")).assertExists()
    }

    // The stage's keys: Up reaches the note's More; the action and the watched button
    // share a row; Down from either reaches the first choice; the choices run Left and Right; Up from them returns to
    // the action. The show's More would hold nothing the server can carry out yet, so it isn't there.
    @Test
    fun theStageRunsFromTheNotesMoreThroughTheActionsAndChoices() {
        compose.openSaltmarshRadio()

        compose.press(KEYCODE_DPAD_UP)
        assertEquals("More", compose.focusedName())
        compose.assertRingAroundControl()
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("More", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(RESUME, compose.focusedName())
        // Left from the action reaches the rail, on the screen the page was opened from; Right returns.
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Shows", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(RESUME, compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Watched", compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Watched", compose.focusedName())
        compose.onNode(hasContentDescription("More")).assertDoesNotExist()
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("the note's More", "More", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(CHOICES.first(), compose.focusedName())

        CHOICES.drop(1).forEach { choice ->
            compose.press(KEYCODE_DPAD_RIGHT)
            assertEquals(choice, compose.focusedName())
            compose.assertFocusedInsideTheSafeArea(choice, roomHangs = true)
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(CHOICES.last(), compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(RESUME, compose.focusedName())
    }

    // Down from the choices reaches the open season's tab and moves the page up; Down again its card at the
    // viewer's place. Left and Right run along the cards, the row scrolling to keep the focused one whole
    // inside the safe area; Right stops at the row's end, and Left from its first card reaches the rail, from which
    // Right returns. Up returns to the tab, and Up again to the first choice, the page moving back.
    @Test
    fun downFromTheChoicesMovesThePageUpToTheTabsAndCards() {
        compose.openSaltmarshRadio()
        val title = titleTop()
        compose.press(KEYCODE_DPAD_DOWN)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(SETTLE)
        compose.assertFocused("Season 2")
        compose.assertRingAroundControl()
        compose.assertFocusedInsideTheSafeArea("the open season's tab", roomHangs = true)
        assertTrue("the page moved up", titleTop() < title)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(SETTLE)
        compose.assertFocused("4, The Night Ferry")
        compose.assertRingAroundFocus(STILL_WIDTH)
        compose.assertFocusedInsideTheSafeArea("the viewer's place")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("4, The Night Ferry")

        repeat(4) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.mainClock.advanceTimeBy(SETTLE)
        compose.assertFocused("7, Low Pressure")
        compose.assertFocusedInsideTheSafeArea("the last card")
        repeat(6) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.mainClock.advanceTimeBy(SETTLE)
        compose.assertFocused("1, Back on Air")
        compose.assertFocusedInsideTheSafeArea("the first card")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Shows")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("1, Back on Air")

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Season 2")
        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(SETTLE)
        assertEquals(CHOICES.first(), compose.focusedName())
        assertEquals("the page moved back", title, titleTop())
    }

    // Left and Right along the tabs move focus at once, Right stopping at the end; the cards follow once focus rests
    //. The action keeps naming its episode whichever season is open. Down enters the season shown at
    // its first episode; Up returns to its tab.
    @Test
    fun theTabsShowEachSeasonOnceFocusRests() {
        compose.openSaltmarshRadio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Season 3")
        compose.card("Season 2").assertIsSelected()
        compose.mainClock.advanceTimeBy(DWELL)
        compose.card("Season 3").assertIsSelected()
        compose.onNode(hasText("Episode 1, New, 55 min")).assertExists()
        compose.onNode(hasText("Resume episode 4")).assertExists()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Season 3")

        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("1, New Frequency")
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Season 3")
        repeat(2) { compose.press(KEYCODE_DPAD_LEFT) }
        compose.assertFocused("Season 1")
        // Left from the first tab reaches the rail, and Right returns to the tab.
        compose.press(KEYCODE_DPAD_LEFT)
        compose.assertFocused("Shows")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Season 1")
    }

    // Moved up, the title's top is at the top safe edge whichever season is open: neither it nor the tabs move
    // as another season shows, its cards fewer or shorter.
    @Test
    fun theTitleAndTabsStayPutAsTheSeasonChanges() {
        compose.openSaltmarshRadio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.mainClock.advanceTimeBy(SETTLE)
        assertEquals(PAGE_SAFE_TOP.toFloat(), titleTop(), 1f)
        val tabs = compose.card("Season 2").fetchSemanticsNode().boundsInRoot

        listOf(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_LEFT).forEach { key ->
            compose.press(key)
            compose.mainClock.advanceTimeBy(SETTLE)
            assertEquals(PAGE_SAFE_TOP.toFloat(), titleTop(), 1f)
            assertEquals(tabs, compose.card("Season 2").fetchSemanticsNode().boundsInRoot)
            compose.assertFocusedInsideTheSafeArea("a season's tab", roomHangs = true)
        }
        compose.card("Season 1").assertIsSelected()
    }

    // Right held along the cards stops at the last, the row scrolled to keep it whole inside the safe area; Left
    // reaches the card before, whole too.
    @Test
    fun heldRightStopsAtTheLastCardInView() {
        compose.openSaltmarshRadio()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.pressTogether(*IntArray(8) { KEYCODE_DPAD_RIGHT })
        compose.mainClock.advanceTimeBy(SETTLE)

        compose.assertFocused("7, Low Pressure")
        compose.assertRingAroundFocus(STILL_WIDTH)
        compose.assertFocusedInsideTheSafeArea("the last card")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.mainClock.advanceTimeBy(SETTLE)
        compose.assertFocused("6, Last Request")
        compose.assertFocusedInsideTheSafeArea("the sixth card")
    }

    // Left then Down straight after one another enter the season focused once it shows, at its first episode.
    @Test
    fun downStraightAfterMovingAlongTheTabsEntersTheNewSeason() {
        compose.openSaltmarshRadio()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.pressTogether(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_DOWN)

        // The row takes focus once the page has drawn it, not in the frame the press comes back in.
        compose.waitForFocus("1, Dead Air")
        compose.card("Season 1").assertIsSelected()
    }

    // Back from a card or a tab returns to the action, the page moving back; Back from the action
    // leaves the page.
    @Test
    fun backReturnsToTheActionThenLeaves() {
        compose.openSaltmarshRadio()
        val title = titleTop()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("6, Last Request")

        compose.press(KEYCODE_BACK)
        compose.mainClock.advanceTimeBy(SETTLE)
        assertEquals(RESUME, compose.focusedName())
        assertEquals("the page moved back", title, titleTop())
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("Season 2")
        compose.press(KEYCODE_BACK)
        assertEquals(RESUME, compose.focusedName())
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Saltmarsh Radio")
        compose.assertFocusedCaption()
    }

    // The page glides up to the tabs and back; with the device asking for less motion it jumps both ways.
    @Test
    fun withReducedMotionThePageJumpsToTheTabsAndBack() {
        compose.openSaltmarshRadio()
        val title = titleTop()
        compose.press(KEYCODE_DPAD_DOWN)
        val gliding = titleTopsAfter(KEYCODE_DPAD_DOWN)
        assertTrue("the page jumped with full motion: $gliding", gliding.drop(1).distinct().size > 1)
        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(SETTLE)

        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        val down = titleTopsAfter(KEYCODE_DPAD_DOWN)
        compose.assertFocused("Season 2")
        val up = titleTopsAfter(KEYCODE_DPAD_UP)

        // The first frames may still show the page where it was; it is never anywhere between.
        assertTrue("the page did not move up", down.last() < title)
        assertTrue("the page glided down: $down", setOf(title, down.last()).containsAll(down))
        assertEquals("the page did not move back", title, up.last())
        assertTrue("the page glided back: $up", setOf(down.last(), title).containsAll(up))
    }

    // With one season its heading stands alone, taking no focus: Down from the choices reaches its card at the
    // viewer's place, here the sixth and last, whole inside the safe area; Up from a card returns to the first choice.
    @Test
    fun withOneSeasonItsHeadingStandsAlone() {
        compose.openShows()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Signal Fires")
        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(hasText("Show · 2025 · 1 season")).assertIsDisplayed()

        compose.onNode(hasText("Season 1") and isHeading()).assertHasNoClickAction()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.mainClock.advanceTimeBy(SETTLE)
        compose.assertFocused("6, The Last Beacon")
        compose.assertRingAroundFocus(STILL_WIDTH)
        compose.assertFocusedInsideTheSafeArea("the viewer's place")
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(CHOICES.first(), compose.focusedName())
    }

    // Presses that arrive before the page is drawn act on the page, and those before the screen left is back act
    // there.
    @Test
    fun quickPressesActInTheOrderTheyArrive() {
        compose.openShows()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Saltmarsh Radio")

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT)
        assertEquals("Subtitles, Off", compose.focusedName())
        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER)
        assertEquals("Subtitles, English", compose.focusedName())

        compose.pressTogether(KEYCODE_BACK, KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Signal Fires")
        compose.assertFocusedCaption()

        compose.pressTogether(KEYCODE_DPAD_CENTER, KEYCODE_BACK, KEYCODE_DPAD_LEFT)
        compose.assertFocused("Saltmarsh Radio")
    }

    // A show not started plays its first episode; its episodes are known by number alone.
    @Test
    fun aShowNotStartedPlaysItsFirstEpisode() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(8) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("The Understudies")
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Play episode 1, Ends at 22:24", compose.focusedName())
        compose.onNode(hasText("Ends at 22:24")).assertIsDisplayed()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("1, Episode 1, 44 min", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Season 1")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Season 2")
    }

    // Seven seasons' tabs all fit; the last is reached whole inside the safe area, and entered at its first episode.
    @Test
    fun aShowWithManySeasonsShowsEveryTab() {
        compose.openShows()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.assertFocused("Orrery Lane")
        compose.press(KEYCODE_DPAD_CENTER)

        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.assertFocused("Season 1")
        repeat(6) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Season 7")
        compose.assertRingAroundControl()
        compose.assertFocusedInsideTheSafeArea("the seventh season", roomHangs = true)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("1, Episode 1, 47 min", compose.focusedName())
        compose.card("Season 7").assertIsSelected()
    }

    // The note's More opens the whole note in a side sheet; Back returns to More.
    @Test
    fun theNotesMoreOpensTheWholeNote() {
        compose.openSaltmarshRadio()
        compose.press(KEYCODE_DPAD_UP)

        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName().startsWith("A late-night presenter"))
        compose.onAllNodes(hasText(NOTE_ENDING, substring = true)).onLast().assertIsDisplayed()
        compose.press(KEYCODE_DPAD_LEFT)
        assertTrue(compose.focusedName().startsWith("A late-night presenter"))
        compose.press(KEYCODE_BACK)
        assertEquals("More", compose.focusedName())
    }

    // At 200% the note is one block read from Resume: Up from Resume focuses it, whole inside the safe area, with the
    // chevron where more follow; Down scrolls it a line at a time and from its last line returns to Resume; Select
    // opens the whole note, and Back returns to the block, then to Resume.
    @Test
    @Config(fontScale = 2f)
    fun atTheLargestTextTheNotesBlockIsReadFromResume() {
        compose.openSaltmarshRadio()

        compose.press(KEYCODE_DPAD_UP)
        assertTrue("focused ${compose.focusedName()}", compose.focusedName().startsWith(NOTE_START))
        compose.assertFocusedInsideTheSafeArea("the note")
        compose.onNode(hasTestTag(NOTE_CHEVRON)).assertIsDisplayed()

        // A Down the block stays focused through is a line it scrolled; the last one leaves for Resume.
        var downs = 0
        while (compose.focusedName().startsWith(NOTE_START) && downs < MOST_LINES) {
            compose.press(KEYCODE_DPAD_DOWN)
            downs++
        }
        assertTrue("the note did not scroll a line at a time", downs > 1)
        assertEquals("Down from the note's last line", RESUME, compose.focusedName())

        compose.press(KEYCODE_DPAD_UP)
        assertTrue("focused ${compose.focusedName()}", compose.focusedName().startsWith(NOTE_START))
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue("focused ${compose.focusedName()}", compose.focusedName().startsWith(NOTE_START))
        compose.onAllNodes(hasText(NOTE_ENDING, substring = true)).onLast().assertIsDisplayed()
        compose.press(KEYCODE_BACK)
        assertTrue("focused ${compose.focusedName()}", compose.focusedName().startsWith(NOTE_START))
        compose.press(KEYCODE_BACK)
        assertEquals("Back from the note", RESUME, compose.focusedName())
    }

    // At the largest text the tabs and the cards take the page with only the title above them: Down from the choices
    // moves up to the open season's tab, then to its card at the viewer's place; Up returns to the tab and then to the
    // first choice, the words coming back.
    @Test
    @Config(fontScale = 2f)
    fun atTheLargestTextTheCardsTakeThePageWithOnlyTheTitleAboveThem() {
        compose.openSaltmarshRadio()
        compose.onNode(hasText("Saltmarsh Radio")).assertIsDisplayed()

        leaveTheChoices()
        compose.assertFocused("Season 2")
        compose.assertFocusedInsideTheSafeArea("the open season's tab", roomHangs = true)
        compose.onNode(hasText("Saltmarsh Radio")).assertIsDisplayed()
        compose.onNode(hasText("Show · 2023 · 3 seasons")).assertDoesNotExist()
        compose.onNode(hasText("Resume episode 4")).assertDoesNotExist()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("4, The Night Ferry")
        compose.assertFocusedInsideTheSafeArea("the place")
        compose.onNode(hasText(NIGHT_FERRY_NOTE)).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_UP)
        compose.assertFocused("Season 2")
        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(SETTLE)
        assertEquals(CHOICES.first(), compose.focusedName())
        compose.onNode(hasText("Show · 2023 · 3 seasons")).assertIsDisplayed()
    }

    // At large text a show that ran within one year gives that year alone, after its seasons.
    @Test
    @Config(fontScale = 2f)
    fun atTheLargestTextAShowOfOneYearGivesThatYear() {
        compose.openShowCalled("Signal Fires")

        compose.onNode(hasText("Show · 2025 · 1 season")).assertIsDisplayed()
    }

    // At the largest text the action, with another season open, still names only its episode; it and its second line
    // wrap inside the play button rather than being cut, and the button stays whole inside the safe area.
    @Test
    @Config(fontScale = 2f)
    fun atTheLargestTextTheActionIsNeverCut() {
        compose.openSaltmarshRadio()
        leaveTheChoices()
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("Season 3")
        compose.mainClock.advanceTimeBy(DWELL)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.assertFocused("1, New Frequency")
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(SETTLE)
        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(SETTLE)

        assertEquals(RESUME, compose.focusedName())
        compose.assertFocusedInsideTheSafeArea("Resume")
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        val button = compose.focusedBounds()
        listOf("Resume episode 4", "22 min left, ends at 22:02").forEach { words ->
            val node = compose.onNode(hasText(words), useUnmergedTree = true).fetchSemanticsNode()
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
            val layout = layouts.single()
            assertFalse("$words is cut short", layout.isLineEllipsized(layout.lineCount - 1))
            assertFalse("$words is cut at its foot", layout.didOverflowHeight)
            assertTrue("$words is inside the button", button.contains(node.boundsInRoot.topLeft))
            assertTrue("$words is inside the button", button.contains(node.boundsInRoot.bottomRight - Offset(1f, 1f)))
        }
    }

    // Down from the choices' last line reaches the open season's tab; where they wrap, one press a line.
    private fun leaveTheChoices() {
        var presses = 0
        while (presses < 3 && !compose.focusedName().startsWith("Season")) {
            compose.press(KEYCODE_DPAD_DOWN)
            presses++
        }
        compose.mainClock.advanceTimeBy(SETTLE)
    }

    // The title's top, which moves with the page.
    private fun titleTop() = compose.onNode(hasText("Saltmarsh Radio") and isHeading()).fetchSemanticsNode().boundsInRoot.top

    // Presses the key with the clock stopped, and gives the title's top in each of the frames after.
    private fun titleTopsAfter(key: Int): List<Float> {
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread {
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        val tops = List(FRAMES_WATCHED) {
            compose.mainClock.advanceTimeByFrame()
            titleTop()
        }
        compose.mainClock.autoAdvance = true
        return tops
    }

    private companion object {
        const val RESUME = "Resume episode 4, 22 minutes left, ends at 22:02"
        val CHOICES = listOf("Audio, English 5.1, original", "Subtitles, Off", "Quality, Automatic")

        // The dwell, and a little more.
        const val DWELL = 300L
        const val SETTLE = 1_000L
        const val FRAMES_WATCHED = 40

        // A card's still, which the ring goes round; its words below are outside it.
        const val STILL_WIDTH = 344
        const val NIGHT_FERRY_NOTE =
            "The night ferry hasn’t run in twenty years. Tonight someone is waiting for it on the slipway."
        const val NOTE_START = "A late-night presenter on a coastal station"
        const val NOTE_ENDING = "starts receiving calls from someone who should not be alive."
        const val MOST_LINES = 40
    }
}
