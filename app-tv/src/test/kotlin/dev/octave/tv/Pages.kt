package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.roundToInt

// Opening the sample's film and show pages with the remote, as a viewer would from Films and Shows.

// The canvas less the safe area: 96 px at the sides and 54 px at the top and foot.
internal const val PAGE_SAFE_LEFT = 96
internal const val PAGE_SAFE_RIGHT = 1920 - 96
internal const val PAGE_SAFE_TOP = 54

// Nine Winters North is the third row's fourth card in seven columns, the ninth row's second in two.
internal fun AndroidComposeTestRule<*, MainActivity>.openNineWintersNorth(large: Boolean = false) {
    openFilms()
    if (large) {
        repeat(8) { press(KEYCODE_DPAD_DOWN) }
        press(KEYCODE_DPAD_RIGHT)
    } else {
        repeat(2) { press(KEYCODE_DPAD_DOWN) }
        repeat(3) { press(KEYCODE_DPAD_RIGHT) }
    }
    assertFocused("Nine Winters North")
    press(KEYCODE_DPAD_CENTER)
}

// Opens a film from Films, walking its seven columns row by row until the card is focused.
internal fun AndroidComposeTestRule<*, MainActivity>.openFilmCalled(title: String) {
    openFilms()
    repeat(FILM_ROWS_SEARCHED) {
        repeat(FILMS_ACROSS) {
            if (focusedName().startsWith(title)) return press(KEYCODE_DPAD_CENTER)
            press(KEYCODE_DPAD_RIGHT)
        }
        press(KEYCODE_DPAD_DOWN)
        repeat(FILMS_ACROSS) { press(KEYCODE_DPAD_LEFT) }
    }
    throw AssertionError("$title is not in the first $FILM_ROWS_SEARCHED rows of Films")
}

private const val FILMS_ACROSS = 7
private const val FILM_ROWS_SEARCHED = 8

// Saltmarsh Radio is the third row's third card in seven columns, the ninth row's first in two.
internal fun AndroidComposeTestRule<*, MainActivity>.openSaltmarshRadio(large: Boolean = false) {
    openShows()
    if (large) {
        repeat(8) { press(KEYCODE_DPAD_DOWN) }
    } else {
        repeat(2) { press(KEYCODE_DPAD_DOWN) }
        repeat(2) { press(KEYCODE_DPAD_RIGHT) }
    }
    assertFocused("Saltmarsh Radio")
    press(KEYCODE_DPAD_CENTER)
}

// What a screen reader says for what has focus.
internal fun AndroidComposeTestRule<*, *>.focusedName(): String {
    val node = onNode(isFocused()).fetchSemanticsNode()
    // A field is named by its hint, its label, whatever is typed in it.
    val hint = node.config.getOrNull(SemanticsProperties.HintText)
    if (hint != null && SemanticsProperties.EditableText in node.config) return hint
    val described = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().firstOrNull()
    return described ?: node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString()
}

private const val RING_MIDDLE = 6
private const val ROOM_HANG = 16

// The ring round a control on all four sides, outside what is drawn: 6 px out is the middle of the ring. A
// lifted control's ring lifts with it on focus (1.04 about its center for a standalone button), so the rose is
// looked for from the ring's place out to where the lift puts it, and nowhere else; `lift` says whether it
// lifts. Where it lifts, its lifted shape and whole ring (the stroke's outer edge, 2 px past its middle) stay
// inside the safe area, allowing a room that hangs `roomHangs` into a side margin.
internal fun AndroidComposeTestRule<*, *>.assertRingAroundControl(lift: Float = 1f, roomHangs: Boolean = false) {
    if (!mainClock.autoAdvance) mainClock.advanceTimeBy(300)
    val bounds = focusedBounds()
    val screen = screen()
    val middleX = bounds.center.x
    val middleY = bounds.center.y
    val rose = StandardColors.focusRing.toArgb()
    fun assertEdge(x: Float, y: Float, stepX: Int, stepY: Int, halfDist: Float) {
        val reach = ((halfDist + RING_MIDDLE) * (lift - 1f)).roundToInt() + 2
        val found = (0..reach).any { offset ->
            screen.getPixel(x.toInt() + stepX * offset, y.toInt() + stepY * offset) == rose
        }
        assertTrue("ring at $x, $y", found)
    }
    assertEdge(middleX, bounds.top - RING_MIDDLE, 0, -1, middleY - bounds.top)
    assertEdge(middleX, bounds.bottom + RING_MIDDLE, 0, 1, bounds.bottom - middleY)
    assertEdge(bounds.left - RING_MIDDLE, middleY, -1, 0, middleX - bounds.left)
    assertEdge(bounds.right + RING_MIDDLE, middleY, 1, 0, bounds.right - middleX)
    if (lift > 1f) {
        val hang = if (roomHangs) ROOM_HANG.toFloat() else 0f
        val outer = RING_MIDDLE + 2f
        fun liftedEdge(center: Float, edge: Float) = center + lift * (edge - center)
        assertTrue(
            "lifted ring leaves the safe area: $bounds",
            liftedEdge(middleX, bounds.left - outer) >= PAGE_SAFE_LEFT - hang - 1f &&
                liftedEdge(middleX, bounds.right + outer) <= PAGE_SAFE_RIGHT + hang + 1f &&
                liftedEdge(middleY, bounds.top - outer) >= PAGE_SAFE_TOP - 1f &&
                liftedEdge(middleY, bounds.bottom + outer) <= SAFE_FOOT + 1f,
        )
    }
}

// What has focus lies wholly inside the safe area; a bare control's focus room, as a choice's on the stage, may hang
// `s` (16 px) past its sides.
internal fun AndroidComposeTestRule<*, *>.assertFocusedInsideTheSafeArea(where: String, roomHangs: Boolean = false) {
    val bounds = focusedBounds()
    val hang = if (roomHangs) ROOM_HANG else 0
    assertTrue("$where: $bounds", bounds.left >= PAGE_SAFE_LEFT - hang && bounds.right <= PAGE_SAFE_RIGHT + hang)
    assertTrue("$where: $bounds", bounds.top >= PAGE_SAFE_TOP && bounds.bottom <= SAFE_FOOT)
}
