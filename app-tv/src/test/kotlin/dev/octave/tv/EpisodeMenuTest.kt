package dev.octave.tv
import dev.octave.tv.ui.theme.BUTTON_LIFT

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_MENU
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onLast
import dev.octave.tv.player.Players
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// An episode's card on a show's page: Select plays it; holding Select, the Menu key or an accessibility action opens
// its menu, which reaches its page. At 21:40 on the test evening.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class EpisodeMenuTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        // The film's link is read in step with the screen, so the player opens once the press is handled.
        Players.linkContext = Dispatchers.Main
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
        compose.openSaltmarshRadio()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    // Select on a card plays that episode, from the start where it isn't under way (6 presses from Resume).
    @Test
    fun selectOnAnEpisodePlaysIt() {
        onEpisodeSix()

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Last Request", compose.focusedName())
        assertEquals(0L, players.last().position)
    }

    @Test
    fun nothingInTheEpisodeMenuMovesAsFocusMovesDownIt() {
        onEpisodeSix()
        compose.holdSelect()

        compose.assertNothingMovesAsFocusMoves(KEYCODE_DPAD_DOWN, times = 2)
        assertEquals("Episode page", compose.focusedName())
    }

    // Holding Select opens the menu on Play, headed by which episode it is, its running time, when it ends and its
    // whole description; the rest of the hold plays nothing. Back returns to the card.
    @Test
    fun holdingSelectOpensTheEpisodeMenu() {
        onEpisodeSix()

        compose.holdSelect()

        assertEquals("Play", compose.focusedName())
        compose.assertRingAroundControl()
        compose.assertFocusedInsideTheSafeArea("Play")
        listOf("Season 2, episode 6", "51 min, ends at 22:31").forEach { compose.onNode(hasText(it)).assertIsDisplayed() }
        // The whole description, in the menu as well as on the card behind it.
        compose.onAllNodes(hasText(LAST_REQUEST_NOTE)).onLast().assertIsDisplayed()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Mark as watched", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Episode page", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Episode page", compose.focusedName())
        assertTrue(players.isEmpty())

        compose.press(KEYCODE_BACK)
        compose.assertFocused("6, Last Request")
    }

    // The Menu key opens the same menu; marking changes the card at once, says so, and the menu offers the opposite
    // (8 presses from Resume, as with holding Select).
    @Test
    fun theMenuKeyOpensTheMenuAndMarkingChangesTheRow() {
        onEpisodeSix()

        compose.press(KEYCODE_MENU)
        assertEquals("Play", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)

        compose.onNode(hasText("Marked as watched.")).assertIsDisplayed()
        assertEquals("Mark as not watched", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("6, Last Request, Watched"))
        // The line saying so stays above the row of cards, clear of the focused one.
        val said = compose.onNode(hasText("Marked as watched.")).fetchSemanticsNode().boundsInRoot
        assertTrue("the line covers the cards: $said", said.bottom < compose.focusedBounds().top)
    }

    // The episode under way offers Resume first, then Mark as watched and Start over, then Episode page; actions the
    // server can't carry out yet are left out. Marking it watched keeps its place: Resume still comes first.
    @Test
    fun theEpisodeUnderWayKeepsItsPlaceWhenMarked() {
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.holdSelect()
        assertEquals(listOf("Resume", "Mark as watched", "Start over", "Episode page"), offered())
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("4, The Night Ferry, Watched"))
        compose.holdSelect()
        assertEquals(listOf("Resume", "Mark as not watched", "Start over", "Episode page"), offered())
        compose.onNode(hasText("Resume episode 4")).assertExists()
    }

    // The menu's actions from the first down to the last, which Down stops at.
    private fun offered(): List<String> {
        val names = mutableListOf(compose.focusedName())
        while (true) {
            compose.press(KEYCODE_DPAD_DOWN)
            if (compose.focusedName() == names.last()) return names
            names += compose.focusedName()
        }
    }

    // A card offers the menu's actions to accessibility services, and names its hold.
    @Test
    fun aCardOffersTheMenusActionsToAccessibilityServices() {
        onEpisodeSix()
        val card = compose.onNode(isFocused())
        val config = card.fetchSemanticsNode().config

        val labels = config.getOrNull(SemanticsActions.CustomActions).orEmpty().map { it.label }
        assertEquals(listOf("Play", "Mark as watched", "Episode page"), labels)
        assertEquals("Open the episode menu", config.getOrNull(SemanticsActions.OnLongClick)?.label)
        compose.runOnUiThread {
            config[SemanticsActions.CustomActions].first { it.label == "Mark as watched" }.action()
        }
        compose.waitForIdle()
        assertTrue(compose.focusedName().startsWith("6, Last Request, Watched"))
    }

    // Episode page, at the menu's end, opens a page laid out as a film's; its watched button marks the card too, and
    // Back returns to the card (9 presses from Resume), and Back again to Resume (1).
    @Test
    fun theEpisodePageOpensFromTheMenuAndBackReturnsToTheCard() {
        onEpisodeSix()
        compose.holdSelect()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }

        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Play, Ends at 22:31", compose.focusedName())
        compose.assertRingAroundControl(lift = BUTTON_LIFT)
        listOf("Saltmarsh Radio, season 2, episode 6", "Last Request", "Ends at 22:31").forEach {
            compose.onNode(hasText(it)).assertIsDisplayed()
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Watched", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        listOf("Audio, English 5.1, original", "Subtitles, Off", "Quality, Automatic").forEach { row ->
            assertEquals(row, compose.focusedName())
            compose.press(KEYCODE_DPAD_RIGHT)
        }

        compose.press(KEYCODE_BACK)
        compose.assertFocused("6, Last Request")
        assertTrue(compose.focusedName().startsWith("6, Last Request, Watched"))
        compose.press(KEYCODE_BACK)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Resume episode 4"))
    }

    // From Resume: Down three times to the viewer's place, Right twice.
    private fun onEpisodeSix() {
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.assertFocused("6, Last Request")
    }

    private companion object {
        const val LAST_REQUEST_NOTE =
            "The village gathers round the one wireless that still works, to hear who the last request is for."
    }
}
