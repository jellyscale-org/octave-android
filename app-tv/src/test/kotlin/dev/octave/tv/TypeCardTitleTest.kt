package dev.octave.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import dev.octave.tv.home.TypeCard
import dev.octave.tv.home.pictureHeight
import dev.octave.tv.home.pictureWidth
import dev.octave.tv.home.titleFits
import dev.octave.tv.home.titleRoom
import dev.octave.tv.home.typeCardTitle
import dev.octave.tv.ui.theme.OctaveTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// A type card shows its title in Geist Serif at its bottom left where three lines hold it whole, its first letter
// where they don't, and its hue alone where it is never meant to carry the name: never a name and an initial both.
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
        val width = pictureWidth(wide = false)
        val height = pictureHeight(width, wide = false)
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                measurer = rememberTextMeasurer()
                room = with(LocalDensity.current) { titleRoom(width, height, this) }
                slot = with(LocalDensity.current) { IntSize(width.roundToPx(), height.roundToPx()) }
                Box(Modifier.testTag(CARD_TAG)) {
                    TypeCard(shown, width, height, showTitle = { titled }, wordless = wordless)
                }
            }
        }
    }

    @Test
    fun aNameThatFitsShowsItsNameInItsThreeLines() = assertNameShown(FITS)

    @Test
    @Config(qualifiers = TV_4K)
    fun aNameThatFitsShowsItsNameInItsThreeLinesAt4K() = assertNameShown(FITS)

    @Test
    fun aNameNeedingAFourthLineShowsItsFirstLetterAlone() = assertInitialAlone(NEEDS_A_FOURTH_LINE)

    @Test
    @Config(qualifiers = TV_4K)
    fun aNameNeedingAFourthLineShowsItsFirstLetterAloneAt4K() = assertInitialAlone(NEEDS_A_FOURTH_LINE)

    // The design's own example: a single word wider than a 198 px card's room is no title at all.
    @Test
    fun aWordWiderThanTheCardShowsItsFirstLetterAlone() = assertInitialAlone("Northbound")

    // A card that carries its name but shows its pictures alone for now, as in a row that peeks in, shows the letter
    // rather than the name.
    @Test
    fun aNameHiddenForNowShowsItsFirstLetterAlone() {
        show(FITS)
        compose.runOnIdle { titled = false }
        compose.waitForIdle()

        val card = card()
        val screen = compose.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("no letter drawn in $card", screen.inkIn(card) > WORD_PIXELS)
        assertEquals("lines of words drawn in $card", 1, screen.wordLines(card))
    }

    // A card that is never meant to carry its name, as on a stage or beside a plate that names it, is its hue alone,
    // in the picture's own place and size.
    @Test
    fun aCardThatIsNeverNamedDrawsNothingOnItsHue() {
        compose.runOnIdle { wordless = true }
        show(FITS)

        val card = card()
        assertEquals("the card's width", slot.width.toFloat(), card.width, 0f)
        assertEquals("the card's height", slot.height.toFloat(), card.height, 0f)
        assertEquals("drawn on the hue", 0, compose.onRoot().captureToImage().asAndroidBitmap().inkIn(card))
    }

    private fun assertNameShown(title: String) {
        show(title)

        assertTrue("$title doesn't fit", titleFits(title, room, measurer))
        assertTrue("${lines(title)} lines for $title", lines(title) <= 3)
        val card = card()
        val screen = compose.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("no words drawn in $card", screen.inkIn(card) > WORD_PIXELS)
        assertEquals("lines of words drawn in $card", lines(title), screen.wordLines(card))
    }

    // The card's fallback is one letter on one line, whatever the name needs.
    private fun assertInitialAlone(title: String) {
        show(title)

        assertTrue("$title fits", !titleFits(title, room, measurer))
        val card = card()
        val screen = compose.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("no letter drawn in $card", screen.inkIn(card) > WORD_PIXELS)
        assertEquals("lines of words drawn in $card", 1, screen.wordLines(card))
    }

    // The name takes four lines at the card's width, where the card holds three.
    private fun assertFourthLineFallsBack() {
        assertInitialAlone(NEEDS_A_FOURTH_LINE)
        assertTrue("${lines(NEEDS_A_FOURTH_LINE)} lines", lines(NEEDS_A_FOURTH_LINE) > 3)
    }

    private fun show(title: String) {
        compose.runOnIdle { shown = title }
        compose.waitForIdle()
    }

    // The whole card, which the box around the type card marks: the letter and the words are both read inside it.
    private fun card() = compose.onNode(hasTestTag(CARD_TAG)).fetchSemanticsNode().boundsInRoot

    // As the card measures it: wrapped by words at the card's width, which is what decides between the two.
    private fun lines(title: String) =
        measurer.measure(title, typeCardTitle, constraints = Constraints(maxWidth = room.width)).lineCount

    private companion object {
        const val CARD_TAG = "type-card"

        // Far fewer pixels than the shortest line of words has.
        const val WORD_PIXELS = 100

        const val FITS = "Dust on the Window"

        // Four lines at the card's width, every word short enough to sit on one.
        const val NEEDS_A_FOURTH_LINE = "A Quiet Place Beneath the Pines"
    }
}

// A 4K Android TV: 960x540 dp at xxxhdpi, 3840 by 2160 pixels.
private const val TV_4K = "w960dp-h540dp-land-television-xxxhdpi-notouch-dpad"
