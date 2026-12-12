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

// The ink the palette draws words in. A test asks that words are shown or hidden, never which ink they take.
private val inkColors = listOf(StandardColors.textPrimary, StandardColors.textSecondary, StandardColors.textDisplay)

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
    val picture = runCatching { focusedArea("card-picture") }.getOrNull()
    val screen = screen()
    val right = card.left + (pictureWidth?.toFloat() ?: picture?.width ?: card.width)
    val bottom = picture?.bottom ?: card.bottom
    val centerX = (card.left + right) / 2
    val centerY = (card.top + bottom) / 2
    fun lifted(x: Float, y: Float) =
        (centerX + PICTURE_LIFT * (x - centerX)).roundToInt() to (centerY + PICTURE_LIFT * (y - centerY)).roundToInt()
    // Each edge scanned across the ring's whole travel: its place unlifted and lifted, since a frame caught
    // mid-lift draws it between. Where the card draws no picture node (a placeholder still, a person), the card's
    // own foot stands in for the picture's, and the scan takes up the few pixels that leaves uncertain.
    val edges = listOf(
        Triple(card.left + 40 to card.top - RING_MIDDLE, lifted(card.left + 40, card.top - RING_MIDDLE), 0 to 1),
        Triple(card.left - RING_MIDDLE to card.top + 40, lifted(card.left - RING_MIDDLE, card.top + 40), 1 to 0),
        Triple(right + RING_MIDDLE to card.top + 40, lifted(right + RING_MIDDLE, card.top + 40), 1 to 0),
    )
    val rose = StandardColors.focusRing.toArgb()
    edges.forEach { (rest, liftedPoint, step) ->
        val (stepX, stepY) = step
        val from = if (stepX == 1) minOf(rest.first.toInt(), liftedPoint.first) - 14 else rest.first.toInt()
        val to = if (stepX == 1) maxOf(rest.first.toInt(), liftedPoint.first) + 14 else rest.first.toInt()
        val fromY = if (stepY == 1) minOf(rest.second.toInt(), liftedPoint.second) - 14 else rest.second.toInt()
        val toY = if (stepY == 1) maxOf(rest.second.toInt(), liftedPoint.second) + 14 else rest.second.toInt()
        val found = (fromY..toY).any { yy -> (from..to).any { xx -> screen.getPixel(xx, yy) == rose } }
        assertTrue("ring near ${rest.first}, ${rest.second}", found)
    }
}

// Where the focused card lays out a named part of itself, so words are read only where they belong.
internal fun AndroidComposeTestRule<*, *>.focusedArea(tag: String): Rect =
    onNode(hasTestTag(tag) and hasAnyAncestor(isFocused()), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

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
