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
import androidx.compose.ui.unit.dp
import dev.octave.tv.home.LETTER_TAG
import dev.octave.tv.home.NAME_TAG
import dev.octave.tv.home.TypeCard
import dev.octave.tv.home.titleFits
import dev.octave.tv.home.titleRoom
import dev.octave.tv.home.typeCardTitle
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
    private lateinit var measurer: TextMeasurer
    private var room = IntSize.Zero
    private var slot = IntSize.Zero

    @Before
    fun draw() {
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                val width = (POSTER_WIDTH / 2f).dp
                val height = (POSTER_HEIGHT / 2f).dp
                measurer = rememberTextMeasurer()
                room = with(LocalDensity.current) { titleRoom(width, height, this) }
                slot = with(LocalDensity.current) { IntSize(width.roundToPx(), height.roundToPx()) }
                Box(Modifier.testTag(SLOT_TAG)) {
                    TypeCard(shown, width, height, showTitle = { titled }, wordless = wordless)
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

    // Thai runs its words together, but its line breaks follow its own rules: a break the rules refuse is a split
    // word, and the card falls back to the letter.
    @Test
    fun aNameSplitWhereItsScriptForbidsShowsItsFirstLetter() = assertLetterAlone(THAI_SPLIT)

    // A letter is taken whole: an emoji of several code points, a joined one, or an accented letter stays itself.
    @Test
    fun theFirstLetterIsAWholeCharacter() = assertLetterAlone(EMOJI_TITLE, letter = "👩‍🚀")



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

        letterNode(FITS.take(1)).assertExists()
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

    private fun assertNameShown(title: String) {
        show(title)

        assertTrue("$title doesn't fit", titleFits(title, room, measurer))
        val layout = layout(nameNode(title))
        assertEquals(title, layout.layoutInput.text.text)
        assertEquals("lines of $title", lines(title), layout.lineCount)
        assertTrue("${layout.lineCount} lines of $title", layout.lineCount in 1..3)
        letterNode(title).assertDoesNotExist()
    }

    private fun assertLetterAlone(title: String, letter: String = title.take(1)) {
        show(title)

        assertTrue("$title fits", !titleFits(title, room, measurer))
        val layout = layout(letterNode(letter))
        assertEquals(letter, layout.layoutInput.text.text)
        assertEquals("lines of the letter", 1, layout.lineCount)
        nameNode(title).assertDoesNotExist()
    }

    private fun nameNode(title: String) =
        compose.onNode(hasTestTag(NAME_TAG) and hasText(title), useUnmergedTree = true)

    private fun letterNode(letter: String) =
        compose.onNode(hasTestTag(LETTER_TAG) and hasText(letter), useUnmergedTree = true)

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

    private companion object {
        const val SLOT_TAG = "type-card"

        const val FITS = "Dust on the Window"

        // The layout breaks this where Thai's rules do not, so the card draws its first letter.
        const val THAI_SPLIT = "ประชาธิปไตย"

        // A joined emoji, which is more than one code point and must be drawn whole.
        const val EMOJI_TITLE = "👩‍🚀 An Extremely Unreasonably Long Title"

        // Four lines at the card's width, every word short enough to sit on one.
        const val NEEDS_A_FOURTH_LINE = "A Quiet Place Beneath the Pines"

        // No spaces at all; the text lays these out by its own rules, and both fit the card.
        const val JAPANESE = "東京物語東京物語"
        const val THAI = "เรื่องเล่าของหมู่บ้าน"
    }
}

// A poster's slot, in the design's canvas pixels.
private const val POSTER_WIDTH = 198
private const val POSTER_HEIGHT = 297

// A wide card, 400 by 225, which is only as tall as its letter may be drawn.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class WideTypeCardTitleTest {
    @get:Rule
    val compose = createComposeRule()

    private var shown by mutableStateOf("")
    private lateinit var measurer: TextMeasurer
    private var room = IntSize.Zero

    @Before
    fun draw() {
        val width = (WIDE_WIDTH / 2f).dp
        val height = (WIDE_HEIGHT / 2f).dp
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                measurer = rememberTextMeasurer()
                room = with(LocalDensity.current) { titleRoom(width, height, this) }
                TypeCard(shown, width, height, showTitle = { true })
            }
        }
    }

    // Too long for the card's three lines, and its first letter carries a descender: the card draws the letter, and
    // its height cannot hold one at the full share, so the card steps it down until it fits.
    @Test
    fun aWideCardHoldsItsLetterWhole() {
        compose.runOnIdle { shown = WIDE_TITLE }
        compose.waitForIdle()

        assertTrue("$WIDE_TITLE fits", !titleFits(WIDE_TITLE, room, measurer))
        val node = compose.onNode(hasTestTag(LETTER_TAG) and hasText("g"), useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.single()
        assertEquals("g", layout.layoutInput.text.text)
        // The glyphs' own height, which a cut shows: drawn at the full share it is taller than the room, so the card
        // steps the letter down until all of it lies inside.
        assertTrue(
            "the letter is ${layout.multiParagraph.height} tall in the ${room.height} it is given",
            layout.multiParagraph.height <= room.height,
        )
    }

    private companion object {
        const val WIDE_TITLE = "great unexpected distances beyond the last ridge that the oldest map forgot"
    }
}

private const val WIDE_WIDTH = 400
private const val WIDE_HEIGHT = 225
