package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import dev.octave.design.OctaveTokensTvDark
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A cut note's More, focused, leaves the ellipsis ending its last line whole: the ring draws outside the room and
// the room starts a ring's reach past the line, on a film's, a show's, an episode's and an empty show's page.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class NoteMoreTest(private val textScale: Float, private val page: String) {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        RuntimeEnvironment.setFontScale(textScale)
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() = restoreTheClock()

    @Test
    fun aCutNoteKeepsItsEllipsisClearOfMoresRing() {
        val note = when (page) {
            "a film's" -> {
                compose.openNineWintersNorth(textScale > 1f)
                "A surveyor sent to map"
            }
            "a show's" -> {
                compose.openSaltmarshRadio(textScale > 1f)
                "A late-night presenter"
            }
            else -> {
                openLastRequest()
                "The village gathers"
            }
        }
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForIdle()

        assertEquals("More", compose.focusedName())
        compose.assertRingClearsTheNote(note)
    }

    // The episode page from its card on the show's page, as a viewer opens it: through the card's menu.
    private fun openLastRequest() {
        compose.openSaltmarshRadio(textScale > 1f)
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        repeat(2) { compose.press(KEYCODE_DPAD_RIGHT) }
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("6, Last Request"))
        compose.holdSelect()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()
    }

    private companion object {
        // The sample's episode note is cut only above the default text size, so that page is tested there.
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{1} page at {0} text")
        fun cases() = listOf(
            arrayOf<Any>(1f, "a film's"),
            arrayOf<Any>(1f, "a show's"),
            arrayOf<Any>(1.3f, "a film's"),
            arrayOf<Any>(1.3f, "a show's"),
            arrayOf<Any>(1.3f, "an episode's"),
        )
    }
}

// A show the server gives no episodes still draws the shared note with its More, focused as the page opens.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = EmptyShowWithNoteApp::class)
class EmptyShowNoteMoreTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun anEmptyShowsCutNoteKeepsItsEllipsisClearOfMoresRing() {
        compose.waitForCard("The Harbour")
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("More")

        assertEquals("More", compose.focusedName())
        compose.assertRingClearsTheNote("A keeper's log")
    }
}

// More's room starts a ring's reach past the line, so the drawn ring ends clear of it. The room stays a control tall,
// as the design's bare control has it.
private fun AndroidComposeTestRule<*, MainActivity>.assertRingClearsTheNote(note: String) {
    val lineRight = noteLineRight(note)
    val more = focusedBounds()
    val ringReach = (OctaveTokensTvDark.sysFocusRingOffset + OctaveTokensTvDark.sysFocusRingWidth).toFloat()

    assertTrue(
        "More's ring at ${more.left - ringReach} covers the note ending at $lineRight",
        more.left - ringReach >= lineRight,
    )
    assertTrue("More's room is ${more.height} tall", more.height >= CONTROL_HEIGHT)
}

// Where the note's last line ends, from the screen's left edge, through the drawn text's last line.
private fun AndroidComposeTestRule<*, MainActivity>.noteLineRight(note: String): Float {
    val node = onNode(theStageNote(note), useUnmergedTree = true).fetchSemanticsNode()
    val results = mutableListOf<TextLayoutResult>()
    node.config.getOrNull(GetTextLayoutResult)?.action?.invoke(results)
    val layout = results.single()
    return node.boundsInRoot.left + layout.getLineRight(layout.lineCount - 1)
}

// The note on the stage, not the same words in About, which the page composes to the side.
private fun theStageNote(note: String): SemanticsMatcher =
    hasText(note, substring = true) and SemanticsMatcher("the stage's note") {
        it.config.getOrNull(SemanticsActions.RequestFocus) == null
    }

// `sys.size.control`, the height the design gives a bare control's room.
private val CONTROL_HEIGHT = OctaveTokensTvDark.sysSizeControl.toFloat()
