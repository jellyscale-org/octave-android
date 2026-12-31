package dev.octave.tv

import androidx.compose.ui.geometry.Rect
import dev.octave.tv.title.stage.BrightestUnder
import dev.octave.tv.title.stage.Fill
import dev.octave.tv.title.stage.Mark
import dev.octave.tv.title.stage.Need
import dev.octave.tv.title.stage.Rgb
import dev.octave.tv.title.stage.SourceBox
import dev.octave.tv.title.stage.leastStrength
import dev.octave.tv.title.stage.luminance
import dev.octave.tv.title.stage.ofTitle
import dev.octave.tv.title.stage.over
import dev.octave.tv.title.stage.pictureShare
import dev.octave.tv.title.stage.underTitle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// How strong the stage's scrim must be under the words over a picture, as the web's stage works it out.
class ScrimContrastTest {
    private val ground = Rgb(16f, 16f, 16f)
    private val white = Rgb(255f, 255f, 255f)
    private val black = Rgb(0f, 0f, 0f)
    private val secondary = Rgb(170f, 165f, 157f)
    private val primary = Rgb(236f, 232f, 225f)
    private val ring = Rgb(242f, 154f, 192f)

    @Test
    fun overWhiteTheScrimIsTheLeastStrengthThatKeepsEveryWordAndRingWithFivePercentToSpare() {
        val needs = listOf(Need(white, secondary, 4.5f), Need(white, ring, 3f))

        val strength = leastStrength(needs, ground, 0.4f, 0.94f)

        assertTrue(contrast(secondary, over(ground, white, strength)) >= 4.5 * 1.05)
        assertTrue(contrast(ring, over(ground, white, strength)) >= 3 * 1.05)
        assertTrue(contrast(secondary, over(ground, white, strength - 0.01f)) < 4.5 * 1.05)
    }

    // On a title's page the title, large display type, needs 3:1 and is read apart from the meta line and the rest
    // under it, which need 4.5:1: over white on the decision's blue ground the title's scrim is the lighter.
    @Test
    fun onATitlesPageTheTitleIsReadApartFromTheWordsUnderIt() {
        val blueGround = Rgb(8f, 21f, 36f)
        val title = Mark(Rect(120f, 560f, 980f, 760f), primary, 3f, null)
        val meta = Mark(Rect(120f, 790f, 700f, 826f), secondary, 4.5f, null)
        val marks = listOf(title, meta)
        fun strength(picked: List<Mark>) =
            leastStrength(picked.map { Need(white, it.color, it.ratio) }, blueGround, 0.4f, 0.94f)

        assertEquals(listOf(title), ofTitle(marks))
        assertEquals(listOf(meta), underTitle(marks))
        val titleStrength = strength(ofTitle(marks))
        val rest = strength(underTitle(marks))

        assertTrue("title $titleStrength, the rest $rest", titleStrength < rest)
        assertTrue(contrast(primary, over(blueGround, white, titleStrength)) >= 3)
        assertTrue(contrast(secondary, over(blueGround, white, rest)) >= 4.5)
    }

    @Test
    fun overBlackTheScrimRestsAtItsFloorAndWhatNoStrengthHoldsKeepsTheCeiling() {
        assertEquals(0.4f, leastStrength(listOf(Need(black, secondary, 4.5f)), ground, 0.4f, 0.94f))
        assertEquals(0.94f, leastStrength(listOf(Need(white, Rgb(60f, 60f, 60f), 4.5f)), ground, 0.4f, 0.94f))
    }

    // The round buttons' icons lie on their own see-through fill, which counts.
    @Test
    fun aButtonsIconIsCheckedOnItsOwnFillOverWhatTheScrimLeaves() {
        val icon = Rgb(236f, 232f, 225f)
        val bare = leastStrength(listOf(Need(white, icon, 4.5f)), ground, 0f, 0.94f)
        val filled = leastStrength(listOf(Need(white, icon, 4.5f, Fill(Rgb(36f, 36f, 36f), 0.5f))), ground, 0f, 0.94f)

        assertTrue("$filled < $bare", filled < bare)
    }

    // Strips of 64 rows: a bright pixel on a strip's last row and one on the next strip's first are each found under
    // the word over it, and a word far from both sees neither.
    @Test
    fun brightPixelsEitherSideOfAStripsEdgeAreFoundOnlyUnderTheirWords() {
        val width = 32
        val onRow63 = SourceBox(0, 60, 16, 64)
        val onRow64 = SourceBox(16, 64, 32, 70)
        val farAway = SourceBox(0, 100, 32, 120)
        val brightest = BrightestUnder(listOf(onRow63, onRow64, farAway))
        val first = IntArray(width * 64) { OPAQUE_BLACK }.also { it[63 * width + 4] = OPAQUE_WHITE }
        val second = IntArray(width * 64) { OPAQUE_BLACK }.also { it[0 * width + 20] = OPAQUE_RED }

        brightest.fold(first, 0, 0, width, 64)
        brightest.fold(second, 0, 64, width, 64)

        assertEquals(white, brightest.brightest(0))
        assertEquals(Rgb(255f, 0f, 0f), brightest.brightest(1))
        assertEquals(black, brightest.brightest(2))
    }

    @Test
    fun aWordOffThePictureSeesNothingOfIt() {
        val brightest = BrightestUnder(listOf(SourceBox(0, 0, 0, 0)))

        brightest.fold(IntArray(16) { OPAQUE_WHITE }, 0, 0, 4, 4)

        assertNull(brightest.brightest(0))
    }

    // At the stage's foot the picture fades onto the page, so less of it shows under the words there.
    @Test
    fun lessOfThePictureShowsTowardTheStagesFoot() {
        val height = 908f
        val shares = listOf(0f, 745f, 800f, 844f, 880f, 908f).map { pictureShare(it, height) }

        assertEquals(1f, shares[0])
        assertEquals(0f, shares[5])
        assertEquals(shares.sortedDescending(), shares)
    }

    // The picture fades in from the stage's top, so a word higher up sees less of it.
    @Test
    fun lessOfThePictureShowsTowardTheStagesTop() {
        val shares = listOf(0f, 48f, 96f).map { pictureShare(it, 780f, fadeIn = 96f) }

        assertEquals(0f, shares[0])
        assertEquals(0.5f, shares[1], 0.01f)
        assertEquals(1f, shares[2], 0.01f)
    }

    // Without a foot fade, the full picture shows all the way down to the screen's foot.
    @Test
    fun withNoFootFadeTheWholePictureShowsToTheFoot() {
        val height = 1080f
        val shares = listOf(0f, 840f, 984f, 1080f).map { pictureShare(it, height, fadeOut = false) }

        assertEquals(listOf(1f, 1f, 1f, 1f), shares)
    }

    private fun contrast(first: Rgb, second: Rgb): Double {
        val (light, dark) = listOf(luminance(first), luminance(second)).sortedDescending()
        return (light + 0.05) / (dark + 0.05)
    }

    private companion object {
        const val OPAQUE_BLACK = 0xff000000.toInt()
        const val OPAQUE_WHITE = 0xffffffff.toInt()
        const val OPAQUE_RED = 0xffff0000.toInt()
    }
}
