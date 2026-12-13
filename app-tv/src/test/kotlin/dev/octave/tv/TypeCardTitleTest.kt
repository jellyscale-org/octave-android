package dev.octave.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import dev.octave.tv.home.LETTER_TAG
import dev.octave.tv.home.NAME_TAG
import dev.octave.tv.home.TypeCard
import dev.octave.tv.home.WORDS_FOOT
import dev.octave.tv.home.WORDS_FOOT_ABOVE_LINE
import dev.octave.tv.home.pictureHeight
import dev.octave.tv.home.pictureWidth
import dev.octave.tv.home.titleFits
import dev.octave.tv.home.titleRoom
import dev.octave.tv.home.typeCardTitle
import dev.octave.tv.ui.theme.OctaveTheme
import dev.octave.design.OctaveTokensTvDark as Tokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A type card shows its name in Geist Serif at its bottom left where three lines hold it whole, its first letter
// where they don't, and its hue alone where it is never meant to carry the name: never a name and a letter both.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class TypeCardTitleTest {
    @get:Rule
    val compose = createComposeRule()

    private var shown by mutableStateOf("")
    private var titled by mutableStateOf(true)
    private var wordless by mutableStateOf(false)
    private var placeLine by mutableStateOf(false)
    private lateinit var measurer: TextMeasurer
    private var room = IntSize.Zero
    private var slot = IntSize.Zero

    @Before
    fun draw() {
        val width = pictureWidth(wide = false)
        val height = pictureHeight(width, wide = false)
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                measurer = rememberTextMeasurer()
                room = with(LocalDensity.current) { titleRoom(width, height, foot(), this) }
                slot = with(LocalDensity.current) { IntSize(width.roundToPx(), height.roundToPx()) }
                Box(Modifier.testTag(SLOT_TAG)) {
                    TypeCard(shown, width, height, showTitle = { titled }, wordless = wordless, placeLine = placeLine)
                }
            }
        }
    }

    @Test
    fun aNameThatFitsShowsItsName() = assertNameShown(FITS)

    @Test
    @Config(qualifiers = TV_4K)
    fun aNameThatFitsShowsItsNameAt4K() = assertNameShown(FITS)

    @Test
    fun aNameNeedingAFourthLineShowsItsFirstLetter() = assertLetterAlone(NEEDS_A_FOURTH_LINE)

    @Test
    @Config(qualifiers = TV_4K)
    fun aNameNeedingAFourthLineShowsItsFirstLetterAt4K() = assertLetterAlone(NEEDS_A_FOURTH_LINE)

    // The design's own example: a word wider than a 198 px card is no title at all.
    @Test
    fun aWordWiderThanTheCardShowsItsFirstLetter() = assertLetterAlone("Northbound")

    // The text lays out its own lines, so a script that separates words by something other than a space still fits,
    // and a name that breaks inside a word still falls back.
    @Test
    fun aNameBrokenBetweenItsOwnWordsKeepsItsName() =
        listOf(JAPANESE, THAI, "Ink\u2003and\u2003Estuary").forEach(::assertNameShown)

    // A card that carries its name but shows its pictures alone for now, as in a row that peeks in, shows the letter.
    @Test
    fun aNameHiddenForNowShowsItsFirstLetter() {
        show(FITS)
        compose.runOnIdle { titled = false }
        compose.waitForIdle()

        letterNode(FITS).assertExists()
        nameNode(FITS).assertDoesNotExist()
    }

    // A card that is never meant to carry its name, as on a stage or beside a plate that names it, is its hue alone, in
    // the picture's own place and size.
    @Test
    fun aCardThatIsNeverNamedDrawsNoWords() {
        compose.runOnIdle { wordless = true }
        show(FITS)

        val card = compose.onNode(hasTestTag(SLOT_TAG)).fetchSemanticsNode().boundsInRoot
        assertEquals("the card's width", slot.width.toFloat(), card.width, 0f)
        assertEquals("the card's height", slot.height.toFloat(), card.height, 0f)
        compose.onAllNodes(hasTestTag(NAME_TAG) or hasTestTag(LETTER_TAG), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun theNameSitsSixteenPxAboveTheFoot() {
        show(FITS)
        assertWordsInsets(WORDS_FOOT)
    }

    // On a card that carries a place line, the name's last line sits 16 px above the line, which takes 14 px from the
    // foot and is 4 tall.
    @Test
    fun aboveAPlaceLineTheNameSitsThirtyFourPxAboveTheFoot() {
        compose.runOnIdle { placeLine = true }
        show(FITS)
        assertWordsInsets(WORDS_FOOT_ABOVE_LINE)
    }

    @Test
    fun aboveAPlaceLineTheLetterSitsThirtyFourPxAboveTheFoot() {
        compose.runOnIdle { placeLine = true }
        show(NEEDS_A_FOURTH_LINE)
        assertWordsInsets(WORDS_FOOT_ABOVE_LINE)
    }

    private fun assertNameShown(title: String) {
        show(title)

        assertTrue("$title doesn't fit", titleFits(title, room, measurer))
        val layout = layout(nameNode(title))
        assertEquals(title, layout.layoutInput.text.text)
        assertEquals("lines of $title", lines(title), layout.lineCount)
        assertTrue("${layout.lineCount} lines of $title", layout.lineCount in 1..3)
        letterNode(title).assertDoesNotExist()
    }

    private fun assertLetterAlone(title: String) {
        show(title)

        assertTrue("$title fits", !titleFits(title, room, measurer))
        val layout = layout(letterNode(title))
        assertEquals(title.take(1), layout.layoutInput.text.text)
        assertEquals("lines of the letter", 1, layout.lineCount)
        nameNode(title).assertDoesNotExist()
    }

    // The card's words: 16 px in from either side, and `foot` canvas px above the card's foot.
    private fun assertWordsInsets(foot: Int) {
        val card = compose.onNode(hasTestTag(SLOT_TAG)).fetchSemanticsNode().boundsInRoot
        val words = drawnWords().fetchSemanticsNode().boundsInRoot
        val side = Tokens.sysSpaceS / 2f * compose.density.density
        assertEquals("the side inset", side, words.left - card.left, 1f)
        assertEquals("the foot inset", foot / 2f * compose.density.density, card.bottom - words.bottom, 1f)
    }

    private fun drawnWords(): SemanticsNodeInteraction =
        compose.onNode(hasTestTag(NAME_TAG) or hasTestTag(LETTER_TAG), useUnmergedTree = true)

    private fun nameNode(title: String) =
        compose.onNode(hasTestTag(NAME_TAG) and hasText(title), useUnmergedTree = true)

    private fun letterNode(title: String) =
        compose.onNode(hasTestTag(LETTER_TAG) and hasText(title.take(1)), useUnmergedTree = true)

    private fun show(title: String) {
        compose.runOnIdle { shown = title }
        compose.waitForIdle()
    }

    private fun layout(node: SemanticsNodeInteraction): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single()
    }

    // As the card sets it: at the card's width, in the room the card leaves its words.
    private fun lines(title: String) =
        measurer.measure(title, typeCardTitle, constraints = Constraints(maxWidth = room.width)).lineCount

    private fun foot() = if (placeLine) WORDS_FOOT_ABOVE_LINE else WORDS_FOOT

    private companion object {
        const val SLOT_TAG = "type-card"

        const val FITS = "Dust on the Window"

        // Four lines at the card's width, every word short enough to sit on one.
        const val NEEDS_A_FOURTH_LINE = "A Quiet Place Beneath the Pines"

        // No spaces at all; the text lays these out by its own rules, and both fit the card.
        const val JAPANESE = "東京物語東京物語"
        const val THAI = "เรื่องเล่าของหมู่บ้าน"
    }
}

// A 4K Android TV: 960x540 dp at xxxhdpi, 3840 by 2160 pixels.
private const val TV_4K = "w960dp-h540dp-land-television-xxxhdpi-notouch-dpad"
