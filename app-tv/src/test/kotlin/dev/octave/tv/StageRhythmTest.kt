package dev.octave.tv

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

// At 200% the stage's words still sit on the rhythm's gaps: each gap is the design's, from one line's baseline to the
// next one's cap line as a viewer sees them, never from the edges of measured text boxes.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, fontScale = 2f)
class StageRhythmTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun open() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() = restoreTheClock()

    @Test
    fun theFactLineAndTheDescriptionSitTheLinesGapApart() {
        compose.openNineWintersNorth(large = true)

        val facts = compose.word(hasText("2021, 2 h 28 min"))
        val note = compose.word(hasText("A surveyor sent to map", substring = true))

        // `l` at 200%: the description's cap line sits `l` under the fact line's baseline.
        assertEquals("the fact line to the description", LARGEST_LINE_GAP.toDouble(), note.capTop - facts.baseline, 1.0)
    }

    @Test
    fun theActionsAndTheChoicesSitTheChoicesGapApart() {
        compose.openNineWintersNorth(large = true)

        val resume = compose.bounds(control("Resume"))
        val audio = compose.word(hasText("Audio"))

        // `2xl` at 200%: the first choice's cap line sits `2xl` under the actions' foot.
        assertEquals(
            "the actions to the choices",
            LARGEST_CHOICES_GAP.toDouble(),
            audio.capTop - resume.bottom,
            1.0,
        )
    }

    private fun AndroidComposeTestRule<*, MainActivity>.bounds(matcher: SemanticsMatcher): Rect =
        onNode(matcher).fetchSemanticsNode().boundsInRoot

    // Where a line of words is drawn: its box, the last baseline in it, and its first cap line, from the screen's top.
    private class Word(val bounds: Rect, val baseline: Double, val capTop: Double)

    private fun AndroidComposeTestRule<*, MainActivity>.word(matcher: SemanticsMatcher): Word {
        val node = onNode(matcher, useUnmergedTree = true).fetchSemanticsNode()
        val layout = node.config.layout()
        val bounds = node.boundsInRoot
        val capHeight = with(compose.density) { layout.layoutInput.style.fontSize.toPx() } * CAP_HEIGHT
        val baseline = bounds.top + layout.getLineBaseline(layout.lineCount - 1)
        val capTop = bounds.top + layout.firstBaseline - capHeight
        return Word(bounds, baseline.toDouble(), capTop.toDouble())
    }

    private fun SemanticsConfiguration.layout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        getOrNull(GetTextLayoutResult)?.action?.invoke(results)
        return results.single()
    }

    companion object {
        // Geist's and Geist Serif's cap height, as the rhythm measures it.
        private const val CAP_HEIGHT = 0.71f

        // The TV rhythm's steps at 200%: `l` between lines, `2xl` between the actions and the choices.
        private const val LARGEST_LINE_GAP = 40
        private const val LARGEST_CHOICES_GAP = 96
    }
}
