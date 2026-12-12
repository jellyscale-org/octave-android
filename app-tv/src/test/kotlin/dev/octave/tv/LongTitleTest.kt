package dev.octave.tv

import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import dev.octave.tv.grid.PLATE_WORDS_WIDTH
import dev.octave.tv.grid.plateTitleStyle
import dev.octave.tv.title.StageTitle
import dev.octave.tv.ui.theme.OctaveTheme
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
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

// A long title on a stage wraps by words and steps down to stay whole, ending with an ellipsis only past three lines
// at the smallest step, where its whole name is still read; above the Films and Shows grid it keeps one line,
// stepping down before it is cut.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class LongTitleTest {
    @get:Rule
    val compose = createComposeRule()

    private var shown by mutableStateOf("")
    private lateinit var measurer: TextMeasurer
    private var plateWidth = 0

    @Before
    fun draw() {
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                measurer = rememberTextMeasurer()
                plateWidth = with(LocalDensity.current) { PLATE_WORDS_WIDTH.tvDp.roundToPx() }
                StageTitle(shown, Modifier)
            }
        }
    }

    @Test
    fun aShortTitleTakesOneLine() {
        assertEquals(listOf("Glasshouse"), stageLines("Glasshouse"))
    }

    @Test
    fun aTitleTooWideForOneLineWrapsByWordsToTwo() {
        assertEquals(listOf("Nine Winters", "North"), stageLines("Nine Winters North"))
    }

    // One word wider than the measure at the largest size: the title steps down until the word fits its line.
    @Test
    fun aWordWiderThanTheMeasureStaysWhole() {
        assertEquals(listOf("Unquestionableness"), stageLines("Unquestionableness"))
        assertEquals(listOf("Antidisestablishmentarian"), stageLines("Antidisestablishmentarian"))
    }

    @Test
    fun aTitleTooLongForThreeLinesEndsWithAnEllipsisAndIsReadWhole() {
        val layout = stageLayout(EPIC)

        assertEquals("lines", 3, layout.lineCount)
        assertTrue("the third line not cut with an ellipsis", layout.isLineEllipsized(2))
        compose.onNode(hasText(EPIC)).assertExists()
    }

    @Test
    fun theGridsTitleStepsDownToStayOnOneLine() {
        listOf("Glasshouse", "Saltmarsh Radio", "Nine Winters North").forEach { title ->
            val layout = plateLayout(title)
            assertEquals("$title's lines", 1, layout.lineCount)
            assertFalse("$title cut", layout.isLineEllipsized(0))
        }
    }

    @Test
    fun theGridsTitleIsCutOnlyPastTheSmallestStep() {
        val layout = plateLayout("Antidisestablishmentarian")

        assertEquals("lines", 1, layout.lineCount)
        assertTrue("not cut with an ellipsis", layout.isLineEllipsized(0))
    }

    private fun stageLines(title: String): List<String> {
        val layout = stageLayout(title)
        assertFalse("$title cut", (0 until layout.lineCount).any(layout::isLineEllipsized))
        return (0 until layout.lineCount).map { line ->
            title.substring(layout.getLineStart(line), layout.getLineEnd(line, visibleEnd = true)).trim()
        }
    }

    private fun stageLayout(title: String): TextLayoutResult {
        compose.runOnIdle { shown = title }
        val node = compose.onNode(hasText(title)).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single()
    }

    // The grid's title as its plate measures it, at the plate's width.
    private fun plateLayout(title: String): TextLayoutResult {
        compose.waitForIdle()
        val style = plateTitleStyle(title, OctaveType.hero, measurer, plateWidth)
        // As the plate draws it: one line, ending with an ellipsis where it is cut.
        return measurer.measure(title, style, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = plateWidth))
    }

    private companion object {
        const val EPIC = "The Extraordinary and Entirely Unbelievable Voyages of the Lighthouse Keeper's Youngest " +
            "Daughter Across the Northern Sea and Back Again Before the Winter"
    }
}
