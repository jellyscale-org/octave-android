package dev.octave.tv

import android.view.KeyEvent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import dev.octave.design.OctaveTokensTvDark as Tokens

// What a viewer sees of focus and the side menu in one drawn frame: what has focus, null where nothing has; where it
// stands; and how wide the menu's rows are, which is how far open the menu is, or null on a screen with no menu.
internal data class ShownFrame(val focus: String?, val at: Rect?, val menuWidth: Float?) {
    val menuClosed get() = menuWidth == null || menuWidth <= CLOSED_ROW
}

// A closed menu's row: a round button, in canvas pixels.
private const val CLOSED_ROW = 72.5f

// Room for a poster's lifted ring past its edge, in canvas pixels.
private const val RING_ROOM = 32f

// The server answers on a thread of its own, so each frame gives it a moment to.
private const val ANSWER_MOMENT_MILLIS = 5L

// Draws `frames` frames, the test's clock held still between them, and says what each showed.
internal fun AndroidComposeTestRule<*, MainActivity>.watch(frames: Int): List<ShownFrame> {
    mainClock.autoAdvance = false
    return List(frames) {
        Thread.sleep(ANSWER_MOMENT_MILLIS)
        mainClock.advanceTimeByFrame()
        shownFrame()
    }
}

private fun AndroidComposeTestRule<*, MainActivity>.shownFrame(): ShownFrame {
    val focus = focusedNameOrNull()
    val menuRow = onAllNodes(control("Settings")).fetchSemanticsNodes().singleOrNull()
    return ShownFrame(focus, if (focus == null) null else focusedBounds(), menuRow?.boundsInRoot?.width)
}

// One press of a key with no frame drawn after it.
internal fun AndroidComposeTestRule<*, MainActivity>.pressUndrawn(key: Int) = runOnUiThread {
    activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
    activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
}

// How far open the menu was in each frame it was drawn in.
internal fun List<ShownFrame>.menuWidths(): List<Float> = mapNotNull { it.menuWidth }

internal fun List<ShownFrame>.assertMenuStaysClosed() {
    val opened = indexOfFirst { !it.menuClosed }
    assertTrue("the menu opened on frame $opened: ${getOrNull(opened)}", opened == -1)
}

internal fun List<ShownFrame>.assertSomethingAlwaysHasFocus() {
    val lost = indexOfFirst { it.focus == null }
    assertTrue("nothing had focus on frame $lost, after ${getOrNull(lost - 1)}", lost == -1)
}

// Focus stands at one place in every frame, whatever holds it there.
internal fun List<ShownFrame>.assertFocusNeverMoves() {
    assertSomethingAlwaysHasFocus()
    val places = map { it.at!!.left to it.at.top }.distinct()
    assertEquals("focus stood at", places.take(1), places)
}

// Where the ring is drawn round what stands at `place`, what has focus unless told, lift and all, in canvas pixels; null
// where none is drawn there.
internal fun AndroidComposeTestRule<*, MainActivity>.drawnRing(place: Rect = focusedBounds()): Rect? {
    val at = place.inflate(RING_ROOM)
    val screen = screen()
    val ring = Color(android.graphics.Color.parseColor(Tokens.sysColorFocusRing)).toArgb()
    val columns = at.left.toInt().coerceAtLeast(0) until at.right.toInt().coerceAtMost(screen.width)
    val lines = at.top.toInt().coerceAtLeast(0) until at.bottom.toInt().coerceAtMost(screen.height)
    val drawn = lines.flatMap { line -> columns.filter { screen.getPixel(it, line) == ring }.map { it to line } }
    if (drawn.isEmpty()) return null
    return Rect(
        drawn.minOf { it.first }.toFloat(),
        drawn.minOf { it.second }.toFloat(),
        drawn.maxOf { it.first }.toFloat(),
        drawn.maxOf { it.second }.toFloat(),
    )
}
