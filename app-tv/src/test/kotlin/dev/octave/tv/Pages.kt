package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

// Opening the sample's film and show pages with the remote, as a viewer would from Films and Shows.

// The canvas less the safe area: 96 px at the sides and 54 px at the top and foot.
internal const val PAGE_SAFE_LEFT = 96
internal const val PAGE_SAFE_RIGHT = 1920 - 96
internal const val PAGE_SAFE_TOP = 54

// Nine Winters North, from Films, wherever the grid draws it: five, four or one poster a row, by the text size.
internal fun AndroidComposeTestRule<*, MainActivity>.openNineWintersNorth() {
    openFilms()
    focusInGrid("Films", FILMS_BY_TITLE, "Nine Winters North")
    press(KEYCODE_DPAD_CENTER)
}

// Opens a film from Films, walking its rows and columns until the card is focused.
internal fun AndroidComposeTestRule<*, MainActivity>.openFilmCalled(title: String) {
    openFilms()
    val columns = gridColumns("Films")
    repeat(FILM_ROWS_SEARCHED) {
        repeat(columns) { column ->
            if (focusedName().startsWith(title)) return press(KEYCODE_DPAD_CENTER)
            if (column < columns - 1) press(KEYCODE_DPAD_RIGHT)
        }
        press(KEYCODE_DPAD_DOWN)
        repeat(columns - 1) { press(KEYCODE_DPAD_LEFT) }
    }
    throw AssertionError("$title is not in the first $FILM_ROWS_SEARCHED rows of Films")
}

private const val FILM_ROWS_SEARCHED = 8

// Opens a show from Shows, by the card its title is on.
internal fun AndroidComposeTestRule<*, MainActivity>.openShowCalled(title: String) {
    openShows()
    focusInGrid("Shows", SHOWS_BY_TITLE, title)
    press(KEYCODE_DPAD_CENTER)
}

// Saltmarsh Radio, from Shows, wherever the grid draws it.
internal fun AndroidComposeTestRule<*, MainActivity>.openSaltmarshRadio() {
    openShows()
    goToSaltmarshRadio()
    press(KEYCODE_DPAD_CENTER)
}

// Its card focused in Shows, its page not yet opened.
internal fun AndroidComposeTestRule<*, MainActivity>.goToSaltmarshRadio() =
    focusInGrid("Shows", SHOWS_BY_TITLE, "Saltmarsh Radio")

// Focus the title's card in the grid drawn on this screen: down to its row, then along to its column.
internal fun AndroidComposeTestRule<*, MainActivity>.focusInGrid(label: String, titles: List<String>, title: String) {
    val columns = gridColumns(label)
    val index = titles.indexOf(title)
    require(index >= 0) { "$title is not in $label" }
    repeat(index / columns) { press(KEYCODE_DPAD_DOWN) }
    repeat(index % columns) { press(KEYCODE_DPAD_RIGHT) }
    assertFocused(title)
}

// The columns the grid draws, from the collection it reports to screen readers.
private fun AndroidComposeTestRule<*, MainActivity>.gridColumns(label: String): Int = onNode(
    hasContentDescription(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.CollectionInfo),
).fetchSemanticsNode().config[SemanticsProperties.CollectionInfo].columnCount

// What a screen reader says for what has focus.
internal fun AndroidComposeTestRule<*, *>.focusedName(): String {
    val node = onNode(isFocused()).fetchSemanticsNode()
    // A field is named by its hint, its label, whatever is typed in it.
    val hint = node.config.getOrNull(SemanticsProperties.HintText)
    if (hint != null && SemanticsProperties.EditableText in node.config) return hint
    val described = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().firstOrNull()
    return described ?: node.config.getOrNull(SemanticsProperties.Text).orEmpty().joinToString()
}

private const val ROOM_HANG = 16

// The ring round a control on all four sides, outside what is drawn, its outer edge 8 px out. A lifted control's
// ring lifts with it on focus (1.04 about its center for a standalone button); `lift` says how far. The ring must
// close all the way round the control where the lift puts it. Where it lifts, its drawn pixels stay inside the safe
// area, allowing a room that hangs `roomHangs` into a side margin; a control that takes the ring alone keeps its
// own place inside it (`assertFocusedInsideTheSafeArea`), its ring past that.
internal fun AndroidComposeTestRule<*, *>.assertRingAroundControl(lift: Float = 1f, roomHangs: Boolean = false) {
    if (!mainClock.autoAdvance) mainClock.advanceTimeBy(300)
    val bounds = focusedBounds()
    val screen = screen()
    val hang = if (roomHangs) ROOM_HANG else 0
    val safe = if (lift > 1f) pageSafeArea(hang) else PixelBox(0, 0, screen.width - 1, screen.height - 1)
    val problem = screen.pixels().ringProblem(liftedRing(bounds, lift), ringStroke(lift), safe, ::isRing)
    assertNull("focused control at $bounds", problem)
}

// No focus ring is drawn anywhere on the screen.
internal fun AndroidComposeTestRule<*, *>.assertNoRing() {
    val shown = screen().pixels()
    val rose = (0 until shown.height).sumOf { line -> (0 until shown.width).count { isRing(shown[it, line]) } }
    assertEquals("$rose pixels of a ring round ${focusedName()}", 0, rose)
}

// Down on the cast and details until their foot shows whole, where they are taller than the screen.
internal fun AndroidComposeTestRule<*, MainActivity>.readTheCastToItsFoot() {
    repeat(MOST_CAST_PRESSES) {
        if (sourcesNoteShows()) return
        press(KEYCODE_DPAD_DOWN)
    }
    throw AssertionError("where the facts come from never shows")
}

private fun AndroidComposeTestRule<*, *>.sourcesNoteShows(): Boolean {
    mainClock.advanceTimeBy(1_000)
    val note = onNode(hasText("Facts and pictures come from", substring = true), useUnmergedTree = true).fetchSemanticsNode()
    return note.positionInRoot.y >= PAGE_SAFE_TOP && note.positionInRoot.y + note.size.height <= SAFE_FOOT
}

private const val MOST_CAST_PRESSES = 12

// What has focus lies wholly inside the safe area; a bare control's focus room, as a choice's on the stage, may hang
// `s` (16 px) past its sides.
internal fun AndroidComposeTestRule<*, *>.assertFocusedInsideTheSafeArea(where: String, roomHangs: Boolean = false) {
    val bounds = focusedBounds()
    val hang = if (roomHangs) ROOM_HANG else 0
    assertTrue("$where: $bounds", bounds.left >= PAGE_SAFE_LEFT - hang && bounds.right <= PAGE_SAFE_RIGHT + hang)
    assertTrue("$where: $bounds", bounds.top >= PAGE_SAFE_TOP && bounds.bottom <= SAFE_FOOT)
}

// At 4K: the control named has focus and lies wholly inside the safe area, 96 by 54 canvas pixels at the 4K screen's
// scale.
internal fun AndroidComposeTestRule<*, *>.assertFocusedInsideTheSafeAreaAt4k(name: String) {
    assertTrue("$name, focused ${focusedName()}", focusedName().startsWith(name))
    if (!mainClock.autoAdvance) mainClock.advanceTimeBy(300)
    val bounds = focusedBounds()
    val scale = SCREEN_4K_WIDTH / CANVAS_WIDTH
    val safe = "$name at 4K: $bounds"
    assertTrue(safe, bounds.left >= PAGE_SAFE_LEFT * scale && bounds.right <= PAGE_SAFE_RIGHT * scale)
    assertTrue(safe, bounds.top >= PAGE_SAFE_TOP * scale && bounds.bottom <= SAFE_FOOT * scale)
}

private const val SCREEN_4K_WIDTH = 3840f
private const val CANVAS_WIDTH = 1920f
