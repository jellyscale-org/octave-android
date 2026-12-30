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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlin.math.roundToInt

// What a viewer sees, read from the drawn pixels: words that are there but not drawn do not count.

// The palette with the device's contrast setting off, as every test but the settings' own has it.
internal val StandardColors = OctavePalette(OctaveTokensTvDark)

// The ring is 4 px wide, 4 px out from what it surrounds.
private const val RING_WIDTH = 4
private const val RING_OUTER = 8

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

private val pixelScratch = ThreadLocal.withInitial { IntArray(0) }

private fun Bitmap.readRegion(area: Rect): RegionPixels {
    val left = area.left.roundToInt().coerceAtLeast(0)
    val top = area.top.roundToInt().coerceAtLeast(0)
    val right = area.right.roundToInt().coerceAtMost(width)
    val bottom = area.bottom.roundToInt().coerceAtMost(height)
    val regionWidth = (right - left).coerceAtLeast(0)
    val regionHeight = (bottom - top).coerceAtLeast(0)
    val count = regionWidth * regionHeight
    if (count == 0) return RegionPixels(IntArray(0), 0, 0)
    var buffer = pixelScratch.get()!!
    if (buffer.size < count) {
        buffer = IntArray(count)
        pixelScratch.set(buffer)
    }
    getPixels(buffer, 0, regionWidth, left, top, regionWidth, regionHeight)
    return RegionPixels(buffer, regionWidth, regionHeight)
}

private class RegionPixels(val pixels: IntArray, val width: Int, val height: Int) {
    val size: Int get() = width * height
}

private val inkArgbs = inkColors.map(Color::toArgb).toIntArray()

internal fun Bitmap.count(area: Rect, color: Color): Int {
    val wanted = color.toArgb()
    val region = readRegion(area)
    var matches = 0
    for (index in 0 until region.size) {
        if (region.pixels[index] == wanted) matches++
    }
    return matches
}

internal fun Bitmap.inkIn(area: Rect): Int {
    val region = readRegion(area)
    var matches = 0
    for (index in 0 until region.size) {
        val pixel = region.pixels[index]
        for (ink in inkArgbs) {
            if (pixel == ink) {
                matches++
                break
            }
        }
    }
    return matches
}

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
    val region = readRegion(area)
    var lines = 0
    var inLine = false
    for (row in 0 until region.height) {
        val start = row * region.width
        var drawn = false
        for (column in 0 until region.width) {
            val pixel = region.pixels[start + column]
            for (ink in inkArgbs) {
                if (pixel == ink) {
                    drawn = true
                    break
                }
            }
            if (drawn) break
        }
        if (drawn && !inLine) lines++
        inLine = drawn
    }
    return lines
}

// The ring is drawn outside the focused card's picture, which starts at the card's top left corner. Focus lifts
// the picture (and its ring) to 1.08 about its center, so the ring the eye sees sits that much further out:
// its outer edge 8 px past the unlifted edge, lifted with the picture. A large card is wider than its picture,
// which is as wide as `pictureWidth`, or else as the picture the card draws. The ring must close all the way round
// the picture there, and its drawn pixels stay inside the safe area.
internal fun AndroidComposeTestRule<*, *>.assertRingAroundFocus(pictureWidth: Int? = null) {
    if (!mainClock.autoAdvance) mainClock.advanceTimeBy(300)
    val card = focusedBounds()
    val picture = focusedPicture("card-picture") ?: focusedPicture("episode-picture")
    val screen = screen()
    // The picture itself where it lays out a node (a large card's picture stands its ring's reach inside the
    // card), else the card's own edges and the width it is given.
    val left = picture?.left ?: card.left
    val right = picture?.right ?: (card.left + (pictureWidth?.toFloat() ?: card.width))
    val top = picture?.top ?: card.top
    val bottom = picture?.bottom ?: card.bottom
    val shape = Rect(left, top, right, bottom)
    val problem = screen.pixels().ringProblem(
        liftedRing(shape, PICTURE_LIFT),
        ringStroke(PICTURE_LIFT),
        pageSafeArea(),
        ::isRing,
        unlifted = liftedRing(shape, 1f),
    )
    assertNull("focused card at $card, picture to $right, $bottom", problem)
}

// The outer edge of the ring round `shape`, 8 px out, lifted with it about its center.
internal fun liftedRing(shape: Rect, lift: Float): PixelBox {
    val middleX = shape.center.x
    val middleY = shape.center.y
    fun lifted(middle: Float, edge: Float) = (middle + lift * (edge - middle)).roundToInt()
    return PixelBox(
        lifted(middleX, shape.left - RING_OUTER),
        lifted(middleY, shape.top - RING_OUTER),
        lifted(middleX, shape.right + RING_OUTER) - 1,
        lifted(middleY, shape.bottom + RING_OUTER) - 1,
    )
}

internal fun ringStroke(lift: Float) = (RING_WIDTH * lift).roundToInt()

// The safe area in pixels, both ends included, widened at the sides by `hang`.
internal fun pageSafeArea(hang: Int = 0) = PixelBox(PAGE_SAFE_LEFT - hang, PAGE_SAFE_TOP, PAGE_SAFE_RIGHT - 1 + hang, SAFE_FOOT - 1)

internal fun isRing(pixel: Int) = pixel == StandardColors.focusRing.toArgb()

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

// A burst that ends in the letter index leaves it with Left, and one that ends on the menu leaves it with Right: each
// returns to a card.
internal fun AndroidComposeTestRule<*, MainActivity>.backToTheGrid() {
    val focused = onNode(isFocused()).fetchSemanticsNode()
    val name = focused.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().firstOrNull().orEmpty()
    if (name.startsWith("Jump to ")) press(android.view.KeyEvent.KEYCODE_DPAD_LEFT)
    if (name in RAIL_BUTTONS) press(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
}

// The side menu's rows from the top, by their names.
internal val RAIL_BUTTONS = listOf("Account", "Search", "Home", "Films", "Shows", "Settings")
