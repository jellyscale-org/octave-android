package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import dev.octave.tv.title.PageHeading
import dev.octave.tv.ui.theme.OctaveTheme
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

// A title at the foot of its page: 112 in two lines at most, stepping down to 96 and then 72 before a word would
// split, and only then cut with an ellipsis, its whole name still read.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HeroTitleTest {
    @get:Rule
    val compose = createComposeRule()

    private var shown by mutableStateOf("")

    @Before
    fun draw() {
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                Column { PageHeading(shown, meta = null) }
            }
        }
    }

    @Test
    fun aTitleTooWideForOneLineTakesTwoAt112() {
        val layout = layoutOf("Nine Winters North")

        assertEquals(2, layout.lineCount)
        assertFalse(layout.isLineEllipsized(1))
        assertEquals(112f, canvasSize(layout))
    }

    @Test
    fun aWordTooWideAt112StepsDownAndStaysWhole() {
        val layout = layoutOf("Unquestionableness")

        assertEquals(1, layout.lineCount)
        assertFalse(layout.isLineEllipsized(0))
        assertTrue("set at ${canvasSize(layout)}", canvasSize(layout) in listOf(96f, 72f))
    }

    @Test
    fun aTitleTooLongForTwoLinesAt72IsCutWithAnEllipsisAndReadWhole() {
        val layout = layoutOf(EPIC)

        assertEquals(2, layout.lineCount)
        assertTrue(layout.isLineEllipsized(1))
        assertEquals(72f, canvasSize(layout))
        compose.onNode(hasText(EPIC) and isHeading()).assertExists()
    }

    private fun layoutOf(title: String): TextLayoutResult {
        compose.runOnIdle { shown = title }
        val node = compose.onNode(hasText(title) and isHeading()).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single()
    }

    // The type's size in canvas pixels: an sp is two of them on Android TV.
    private fun canvasSize(layout: TextLayoutResult): Float = layout.layoutInput.style.fontSize.value * 2

    private companion object {
        const val EPIC = "The Extraordinary and Altogether Unlikely Voyage of the Lighthouse Keeper's Daughter " +
            "Across the Northern Sea"
    }
}

// A film the server knows only by name: no meta line and no description, so Play stands right under the title with no
// room kept for either, and Down has nothing to reach.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class SparseTitleTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule { TestOctaveApp.configure(library = ::noYearLibrary) }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    @Test
    fun playStandsUnderTheTitleAndDownStaysOnIt() {
        compose.waitForLead("The Quiet Coast")
        compose.openTheLead()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull()?.startsWith("Play, 1 hour") == true }
        val play = compose.focusedName()
        val title = compose.onNode(hasText("The Quiet Coast") and isHeading()).fetchSemanticsNode().boundsInRoot

        // Only the gap to the buttons, and Play's room for its lifted ring, lie between them: no meta line's room.
        val gap = compose.focusedBounds().top - title.bottom
        assertTrue("$gap between the title and Play", gap < WORDS_TO_BUTTONS + TITLE_TO_FACTS)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(play, compose.focusedName())
    }

    private companion object {
        // The page's gaps, in canvas pixels: the words to the buttons, and the title to the meta line.
        const val WORDS_TO_BUTTONS = 40
        const val TITLE_TO_FACTS = 24
    }
}
