package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.toSize
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// From 130% a title's page is one column that scrolls by whole items: as focus moves down it and a menu opens,
// nothing draws outside the safe area but the ring of what lies at its edge, and nothing is drawn cut mid-line.
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class PageSafeAreaTest(private val textScale: Float) {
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
    fun aFilmsPageShowsOnlyWholeItemsInsideTheSafeArea() {
        compose.openNineWintersNorth()
        assertNothingPartlyShown("Resume")
        // The cast and details, on to their foot.
        repeat(5) { step ->
            compose.press(KEYCODE_DPAD_DOWN)
            assertNothingPartlyShown("Down ${step + 1}")
        }
        upTo("Play")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertNothingPartlyShown("a menu open")
        compose.press(KEYCODE_BACK)
        assertDescriptionShowsOnlyWholeItems()
    }

    @Test
    fun aShowsPageShowsOnlyWholeItemsInsideTheSafeArea() {
        compose.openSaltmarshRadio()
        assertNothingPartlyShown("Resume")
        // The season's tab, its card, then the cast and details on to their foot.
        repeat(5) { step ->
            compose.press(KEYCODE_DPAD_DOWN)
            assertNothingPartlyShown("Down ${step + 1}")
        }
        upTo("1, Dead Air")
        compose.press(KEYCODE_DPAD_RIGHT)
        assertNothingPartlyShown("the next card")
        upTo("Play")
        // At 130% the show's note fits, and has no More.
        if (textScale > 1.3f) assertDescriptionShowsOnlyWholeItems()
    }

    private fun upTo(name: String) {
        repeat(MOST_PRESSES) { if (!compose.focusedName().startsWith(name)) compose.press(KEYCODE_DPAD_UP) }
        assertTrue(compose.focusedName(), compose.focusedName().startsWith(name))
    }

    // From a button: the description's More, then the whole description read down to its foot and past it, and closed.
    private fun assertDescriptionShowsOnlyWholeItems() {
        compose.press(KEYCODE_DPAD_UP)
        assertNothingPartlyShown("the description's More")
        compose.press(KEYCODE_DPAD_CENTER)
        assertNothingPartlyShown("the description open")
        repeat(3) { step ->
            compose.press(KEYCODE_DPAD_DOWN)
            assertNothingPartlyShown("Down ${step + 1} from the description open")
        }
    }

    // No words beyond the ring's reach above or below the safe area, and no control or words drawn where they are
    // only partly shown.
    private fun assertNothingPartlyShown(where: String) {
        compose.mainClock.advanceTimeBy(SETTLE)
        val screen = compose.screen()
        val context = "$where at ${textScale * 100}%"
        assertEquals("$context: words above the safe area", 0, screen.inkIn(Rect(0f, 0f, WIDTH, ABOVE)))
        assertEquals("$context: words below the safe area", 0, screen.inkIn(Rect(0f, BELOW, WIDTH, HEIGHT)))
        // An open sheet's words are drawn over the page's: the page's are read only beside the sheet.
        val inSheet = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))
        val sheetLeft = compose.onAllNodes(inSheet).fetchSemanticsNodes().minOfOrNull { it.boundsInRoot.left } ?: WIDTH
        compose.onAllNodes(SemanticsMatcher("words") { it.hasWords() }, useUnmergedTree = true).fetchSemanticsNodes()
            .filter { it.isPartlyShown() }
            .forEach { node ->
                // A row's cards are cut by the screen's sides, words and all, as every row's are.
                val whole = Rect(node.positionInRoot, node.size.toSize())
                if ((whole.left < 0f || whole.right > WIDTH) && node.boundsInRoot.top >= ABOVE &&
                    node.boundsInRoot.bottom <= BELOW
                ) {
                    return@forEach
                }
                val name = node.config.getOrNull(SemanticsProperties.ContentDescription)
                    ?: node.config.getOrNull(SemanticsProperties.Text)
                val bounds = node.boundsInRoot
                val seen = if (inSheet.matches(node)) bounds else Rect(bounds.left, bounds.top, minOf(bounds.right, sheetLeft), bounds.bottom)
                assertEquals("$context: $name is partly shown", 0, screen.inkIn(seen))
            }
    }

    private fun SemanticsNode.hasWords(): Boolean {
        val config = config
        val scrollsItself = config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null
        if (scrollsItself) return false
        // Unmerged, the tree still holds the page whose place the cast and details have taken.
        if (generateSequence(parent) { it.parent }.any { it.config.isClearingSemantics }) return false
        return config.getOrNull(SemanticsProperties.Text) != null ||
            config.getOrNull(SemanticsProperties.ContentDescription) != null
    }

    // Cut by what it scrolls in: what shows of it is less than all of it.
    private fun SemanticsNode.isPartlyShown(): Boolean {
        val shown = boundsInRoot
        if (shown.isEmpty) return false
        val whole = Rect(positionInRoot, size.toSize())
        return shown.height < whole.height - 1 || shown.width < whole.width - 1
    }

    companion object {
        private const val SETTLE = 1_000L
        private const val MOST_PRESSES = 10
        private const val WIDTH = 1920f
        private const val HEIGHT = 1080f

        // The safe area less the ring's reach, which may draw beyond it.
        private const val ABOVE = 54f - 8f
        private const val BELOW = 1080f - 54f + 8f

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "text at {0}")
        fun textScales() = listOf(1.3f, 2f)
    }
}
