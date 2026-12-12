package dev.octave.tv

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onRoot
import dev.octave.design.OctaveTokensTvDark
import dev.octave.tv.ui.theme.OctavePalette
import dev.octave.tv.ui.theme.PICTURE_LIFT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import kotlin.math.roundToInt

// What a viewer sees, read from the drawn pixels: words that are there but not drawn do not count.

// The palette with the device's contrast setting off, as every test but the settings' own has it.
internal val StandardColors = OctavePalette(OctaveTokensTvDark)

private const val RING_MIDDLE = 6

// Far fewer pixels than the shortest line of words has.
private const val WORD_PIXELS = 100

// The ink the palette draws words in, including the secondary tone it takes on a blue ground. A test asks
// that words are shown or hidden, never which ink they take.
private val inkColors = listOf(
    StandardColors.textPrimary,
    StandardColors.textSecondary,
    StandardColors.textDisplay,
    Color(0xFFC9D2DD),
)

// A control by its name: a tab by its words, a letter by what a screen reader says, a card by the start of it.
internal fun control(name: String): SemanticsMatcher =
    (hasText(name) or hasContentDescription(name) or namedFirst(name)) and hasClickAction()

private fun namedFirst(name: String) = SemanticsMatcher("named $name first") { node ->
    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("$name, ") }
}

internal fun AndroidComposeTestRule<*, *>.card(name: String): SemanticsNodeInteraction =
    onNode(control(name))

internal fun AndroidComposeTestRule<*, *>.assertFocused(name: String) {
    card(name).assertIsFocused()
}

internal fun AndroidComposeTestRule<*, *>.focusedBounds(): Rect =
    onNode(isFocused()).fetchSemanticsNode().boundsInRoot

internal fun AndroidComposeTestRule<*, *>.screen(): Bitmap {
    waitForIdle()
    return onRoot().captureToImage().asAndroidBitmap()
}

internal fun Bitmap.count(area: Rect, color: Color): Int {
    val wanted = color.toArgb()
    val columns = area.left.roundToInt().coerceAtLeast(0) until area.right.roundToInt().coerceAtMost(width)
    val lines = area.top.roundToInt().coerceAtLeast(0) until area.bottom.roundToInt().coerceAtMost(height)
    return lines.sumOf { y -> columns.count { x -> getPixel(x, y) == wanted } }
}

internal fun Bitmap.inkIn(area: Rect): Int = inkColors.sumOf { count(area, it) }

internal fun Bitmap.assertWords(area: Rect) {
    val found = inkIn(area)
    assertTrue("no words drawn in $area: $found pixels", found > WORD_PIXELS)
}

internal fun Bitmap.assertNoWords(area: Rect) {
    val found = inkIn(area)
    assertEquals("words drawn in $area", 0, found)
}

// How many separate lines of words are drawn in an area, read row by row from the pixels.
internal fun Bitmap.wordLines(area: Rect): Int {
    val columns = area.left.roundToInt().coerceAtLeast(0) until area.right.roundToInt().coerceAtMost(width)
    var lines = 0
    var inLine = false
    for (y in area.top.roundToInt().coerceAtLeast(0) until area.bottom.roundToInt().coerceAtMost(height)) {
        val drawn = inkColors.any { color -> columns.any { x -> getPixel(x, y) == color.toArgb() } }
        if (drawn && !inLine) lines++
        inLine = drawn
    }
    return lines
}

// The ring is drawn outside the focused card's picture, which starts at the card's top left corner. Focus lifts
// the picture (and its ring) to 1.08 about its center, so the ring the eye sees sits that much further out:
// 6 px past the unlifted edge, lifted with the picture. A large card is wider than its picture, which is as wide
// as `pictureWidth`, or else as the picture the card draws.
internal fun AndroidComposeTestRule<*, *>.assertRingAroundFocus(pictureWidth: Int? = null) {
    if (!mainClock.autoAdvance) mainClock.advanceTimeBy(300)
    val card = focusedBounds()
    val picture = focusedPicture("card-picture") ?: focusedPicture("episode-picture")
    val screen = screen()
    // The picture itself where it lays out a node (a large card's picture stands its ring's reach inside the
    // card), else the card's own edges and the width it is given.
    val picLeft = picture?.left ?: card.left
    val right = picture?.right ?: (card.left + (pictureWidth?.toFloat() ?: card.width))
    val picTop = picture?.top ?: card.top
    val bottom = picture?.bottom ?: card.bottom
    val centerX = (picLeft + right) / 2
    val centerY = (picTop + bottom) / 2
    fun lifted(x: Float, y: Float) =
        (centerX + PICTURE_LIFT * (x - centerX)).roundToInt() to (centerY + PICTURE_LIFT * (y - centerY)).roundToInt()
    // The lifted shape and its whole ring (the stroke's outer edge, 2 px past its middle) stay inside the
    // safe area on all four sides.
    val outer = RING_MIDDLE + 2f
    fun liftedEdge(center: Float, edge: Float) = center + PICTURE_LIFT * (edge - center)
    val liftedLeft = liftedEdge(centerX, picLeft - outer)
    val liftedRight = liftedEdge(centerX, right + outer)
    val liftedTop = liftedEdge(centerY, picTop - outer)
    val liftedBottom = liftedEdge(centerY, bottom + outer)
    assertTrue(
        "lifted ring leaves the safe area: $card, picture to $right, $bottom",
        liftedLeft >= PAGE_SAFE_LEFT - 1f && liftedRight <= PAGE_SAFE_RIGHT + 1f &&
            liftedTop >= PAGE_SAFE_TOP - 1f && liftedBottom <= SAFE_FOOT + 1f,
    )
    // Each of the four edges is looked for between its unlifted place and where the lift puts it, and nowhere
    // else: rose past the lift, or short of it, is not this card's ring.
    val rose = StandardColors.focusRing.toArgb()
    fun assertVerticalEdge(x: Float, y: Float) {
        val rest = y.roundToInt()
        val liftedY = lifted(x, y).second
        val found = (minOf(rest, liftedY)..maxOf(rest, liftedY)).any { yy -> screen.getPixel(x.roundToInt(), yy) == rose }
        assertTrue("ring near ${x.roundToInt()}, $y", found)
    }
    fun assertHorizontalEdge(x: Float, y: Float) {
        val rest = x.roundToInt()
        val liftedX = lifted(x, y).first
        val found = (minOf(rest, liftedX)..maxOf(rest, liftedX)).any { xx -> screen.getPixel(xx, y.roundToInt()) == rose }
        assertTrue("ring near $x, ${y.roundToInt()}", found)
    }
    assertVerticalEdge(picLeft + 40, picTop - RING_MIDDLE)
    assertVerticalEdge(picLeft + 40, bottom + RING_MIDDLE)
    assertHorizontalEdge(picLeft - RING_MIDDLE, picTop + 40)
    assertHorizontalEdge(right + RING_MIDDLE, picTop + 40)
}

// Where the focused card lays out a named part of itself, so words are read only where they belong.
internal fun AndroidComposeTestRule<*, *>.focusedArea(tag: String): Rect =
    onNode(hasTestTag(tag) and hasAnyAncestor(isFocused()), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

// The focused card's picture where it lays one out under `tag`, or none: a row may compose more than one
// picture under the focused card while it moves, so the first is taken, not demanded to be the only one.
private fun AndroidComposeTestRule<*, *>.focusedPicture(tag: String): Rect? =
    onAllNodes(hasTestTag(tag) and hasAnyAncestor(isFocused()), useUnmergedTree = true)
        .fetchSemanticsNodes().firstOrNull()?.boundsInRoot

// The ring marks the focused card, which draws its words in its caption, under its picture, never on the picture.
internal fun AndroidComposeTestRule<*, *>.assertFocusedCaption(pictureWidth: Int? = null) {
    assertRingAroundFocus(pictureWidth)
    screen().assertWords(focusedArea("card-caption"))
}

// Where every control on the screen is laid out, in the screen's order.
private fun AndroidComposeTestRule<*, *>.controlBounds(): List<Rect> =
    onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.boundsInRoot }

// Presses `key` `times` times: focus moves each time, and no control on the screen moves with it.
internal fun AndroidComposeTestRule<*, MainActivity>.assertNothingMovesAsFocusMoves(key: Int, times: Int) {
    val before = controlBounds()
    repeat(times) { step ->
        val from = focusedBounds()
        press(key)
        assertNotEquals("focus stayed at press ${step + 1}", from, focusedBounds())
        assertEquals("controls moved as focus moved at press ${step + 1}", before, controlBounds())
    }
}

// A burst that ends in the letter index leaves it with Left, which returns to a card.
internal fun AndroidComposeTestRule<*, MainActivity>.leaveTheLetters() {
    val focused = onNode(isFocused()).fetchSemanticsNode()
    val name = focused.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().firstOrNull().orEmpty()
    if (name.startsWith("Jump to ")) press(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
}
