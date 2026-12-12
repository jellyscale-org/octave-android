package dev.octave.tv
import dev.octave.tv.ui.theme.BUTTON_LIFT

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.player.Players
import kotlinx.coroutines.Dispatchers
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

// What a film's page opens: the watched button, More's side sheet and About, and the
// page at the largest text. Nothing on the page moves while they open and close.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class FilmPageSheetsTest {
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
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        restoreTheClock()
    }

    // Select marks it at once and says so; the button reads Watched, on, and focus stays on it. Select again
    // undoes it. The words go after a while.
    @Test
    fun theWatchedButtonMarksAndUnmarksInPlace() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.onNode(isFocused()).assertIsOff()
        compose.onNode(hasText("Mark as watched")).assertIsDisplayed()

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Watched", compose.focusedName())
        compose.onNode(isFocused()).assertIsOn()
        compose.onNode(hasText("Marked as watched.")).assertIsDisplayed()
        compose.onNode(hasText("Mark as watched")).assertDoesNotExist()
        compose.assertRingAroundControl(lift = BUTTON_LIFT)

        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(isFocused()).assertIsOff()
        compose.onNode(hasText("Marked as not watched.")).assertIsDisplayed()
        compose.onNode(hasText("Mark as watched")).assertIsDisplayed()
        compose.mainClock.advanceTimeBy(LINGER)
        compose.onNode(hasText("Marked as not watched.")).assertDoesNotExist()
    }

    // More opens a side sheet on Start over, its one action until the server has place actions, with the film's
    // running time and when it ends if started now; Back closes it on More, and the page behind never moves. Start over plays from the start (4 presses from Resume).
    @Test
    fun moreOpensASideSheetAndNothingMoves() {
        compose.openNineWintersNorth()
        val resume = compose.focusedBounds()
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(START_OVER, compose.focusedName())
        compose.onNode(hasText("2 h 28 min, ends at 00:08")).assertIsDisplayed()
        compose.assertRingAroundControl()
        compose.assertFocusedInsideTheSafeArea("Start over")
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(START_OVER, compose.focusedName())
        listOf("Remove from Continue watching", "Clear your place").forEach {
            compose.onNode(hasText(it)).assertDoesNotExist()
        }
        assertEquals(resume, compose.onNode(hasText("Resume")).fetchSemanticsNode().boundsInRoot)

        compose.press(KEYCODE_BACK)
        assertEquals("More", compose.focusedName())
        assertEquals(resume, compose.onNode(hasText("Resume")).fetchSemanticsNode().boundsInRoot)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Nine Winters North", compose.focusedName())
        assertEquals(0L, players.last().position)
    }

    // The description's More opens About over the page: the whole description, the facts and everyone, as one block
    // inside the safe area, which Down scrolls. Back returns to More, and the page never moved.
    @Test
    fun theDescriptionsMoreOpensAboutAndNothingMoves() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_UP)
        val more = compose.focusedBounds()

        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName().startsWith("A surveyor sent to map"))
        assertTrue(compose.focusedName().contains(WHOLE_ENDING))
        assertTrue(compose.focusedName().contains("Cast and crew. Ingrid Hale, Maren Voss"))
        assertTrue(compose.focusedName().contains("Ola Strand, Writer"))
        assertTrue(compose.focusedName().endsWith(SOURCES))
        compose.assertFocusedInsideTheSafeArea("About")
        compose.press(KEYCODE_DPAD_DOWN)
        assertTrue(compose.focusedName().startsWith("A surveyor sent to map"))

        compose.press(KEYCODE_BACK)
        assertEquals("More", compose.focusedName())
        assertEquals(more, compose.focusedBounds())
        compose.press(KEYCODE_BACK)
        compose.assertFocused("Nine Winters North")
    }

    // Below the stage, the first five of the eight people, in the server's order, as one item a screen reader hears
    // whole; the facts are in About. Select on it opens About at its people, where Up scrolls back toward the
    // description; Back returns to Cast and crew.
    @Test
    fun castAndCrewShowsFiveAndOpensAboutAtItsPeople() {
        compose.openNineWintersNorth()
        compose.onNode(hasText("Cast and crew")).assertIsDisplayed()
        listOf("Genre", "Drama, adventure", "Ni vintrar nord").forEach {
            compose.onNode(hasText(it)).assertDoesNotExist()
        }
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.mainClock.advanceTimeBy(SETTLE)
        assertTrue(compose.focusedName().endsWith("Sofia Marchetti, Radio operator"))
        assertFalse(compose.focusedName().contains("Jonah Nkemelu"))

        compose.press(KEYCODE_DPAD_CENTER)
        assertAbout()
        assertTrue(compose.focusedName().contains("Genre, Drama, adventure"))
        assertTrue(compose.focusedName().contains("Original title, Ni vintrar nord"))
        val atPeople = aboutScrolled()
        assertTrue("About opens at its people", atPeople > 0f)
        compose.press(KEYCODE_DPAD_UP)
        assertTrue("Up scrolls back", aboutScrolled() < atPeople)
        compose.press(KEYCODE_BACK)
        assertTrue(compose.focusedName().startsWith("Cast and crew. Ingrid Hale"))

        // From the description's More, About opens at its top.
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        assertAbout()
        assertEquals(0f, aboutScrolled())
    }

    // How far About has scrolled, as a screen reader is told.
    private fun aboutScrolled(): Float =
        compose.onNode(isFocused()).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    // At 200% the page is still the stage: Up from Resume reads the description as a block, Down scrolls it and from
    // its last line returns; the choices run under the actions and Down from the last reaches Cast and crew, whole
    // inside the safe area. Select on either opens About, and Back returns to it; Back from either returns to Resume.
    @Test
    @Config(fontScale = 2f)
    fun atTheLargestTextThePageIsStillTheStage() {
        compose.openNineWintersNorth(large = true)

        compose.press(KEYCODE_DPAD_UP)
        assertTrue(compose.focusedName().startsWith("A surveyor sent to map"))
        compose.assertFocusedInsideTheSafeArea("the description")
        var downs = 0
        while (compose.focusedName().startsWith("A surveyor") && downs < MOST_LINES) {
            compose.press(KEYCODE_DPAD_DOWN)
            downs++
        }
        // It scrolled at least a line before Down left it.
        assertTrue(downs > 1)
        assertEquals(RESUME, compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        assertAbout()
        compose.press(KEYCODE_BACK)
        assertTrue(compose.focusedName().startsWith("A surveyor sent to map"))
        compose.press(KEYCODE_BACK)
        assertEquals(RESUME, compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Watched", compose.focusedName())
        compose.assertFocusedInsideTheSafeArea("Watched")

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Audio, English 5.1, original", compose.focusedName())
        repeat(3) { compose.press(KEYCODE_DPAD_RIGHT) }
        assertEquals("Quality, Automatic", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.mainClock.advanceTimeBy(SETTLE)
        assertTrue("focused " + compose.focusedName(), compose.focusedName().startsWith("Cast and crew. Ingrid Hale"))
        compose.assertFocusedInsideTheSafeArea("Cast and crew")
        compose.press(KEYCODE_DPAD_CENTER)
        assertAbout()
        compose.press(KEYCODE_BACK)
        assertTrue(compose.focusedName().startsWith("Cast and crew. Ingrid Hale"))
        compose.press(KEYCODE_DPAD_UP)
        compose.mainClock.advanceTimeBy(SETTLE)
        assertEquals("Audio, English 5.1, original", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(RESUME, compose.focusedName())
    }

    // About, read as one block with the whole description, everyone and where the facts come from.
    private fun assertAbout() {
        assertTrue(compose.focusedName().startsWith("A surveyor sent to map"))
        assertTrue(compose.focusedName().contains("Ola Strand, Writer"))
        assertTrue(compose.focusedName().endsWith(SOURCES))
        compose.assertFocusedInsideTheSafeArea("About")
    }

    private companion object {
        const val RESUME = "Resume, 1 hour 12 minutes left, ends at 22:52"
        const val START_OVER = "Start over, 2 hours 28 minutes, ends at 00:08"
        const val SOURCES = "Facts and pictures come from your server, which may take them from TMDB."
        const val LINGER = 4_500L
        const val SETTLE = 1_000L
        const val MOST_LINES = 30
        const val WHOLE_ENDING = "the only one left who remembers the route."
    }
}
