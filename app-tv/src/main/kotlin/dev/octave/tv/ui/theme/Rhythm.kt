package dev.octave.tv.ui.theme

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.offset
import kotlin.math.roundToInt

// Geist's and Geist Serif's cap height, as a share of their size.
private const val CAP_HEIGHT = 0.71f

// Places words as they are seen: their cap line `gap` under the top of their box, which is the baseline or the
// control's edge above, and their box ending on their last baseline. A gap in code is then the gap on screen, not
// the gap between line boxes with their leading.
fun Modifier.capLineBelow(gap: Dp, style: TextStyle): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val first = placeable[FirstBaseline]
    if (first == AlignmentLine.Unspecified) {
        return@layout layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }
    val top = capTopBelow(gap, style, first)
    layout(placeable.width, top + placeable[LastBaseline]) { placeable.placeRelative(0, top) }
}

// Where a line of words is placed so its cap line is `gap` under the line above, in pixels: the same arithmetic
// `capLineBelow` does, for a box a layout measures and places by hand.
fun Density.capTopBelow(gap: Dp, style: TextStyle, firstBaseline: Int): Int =
    gap.roundToPx() + (style.fontSize.toPx() * CAP_HEIGHT).roundToInt() - firstBaseline

// How far a line of words in this role sits from its cap line to its baseline, in canvas pixels: two roles on one
// baseline differ by the difference of these. A canvas pixel is half a dp at every density, so this does not read
// the device's own pixels.
fun Density.capHeightCanvas(style: TextStyle): Int = (style.fontSize.value * 2f * fontScale * CAP_HEIGHT).roundToInt()

// Keeps words where their line box puts them, their box ending on their last baseline, so the gap under them is
// measured as seen.
fun Modifier.endsOnBaseline(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val last = placeable[LastBaseline]
    val height = if (last == AlignmentLine.Unspecified) placeable.height else last
    layout(placeable.width, height) { placeable.placeRelative(0, 0) }
}

// Reaches `padding` past the parent's start edge, so rows whose words sit `padding` inside their ring put those words
// on that edge, with the heading above them, and the rings hang outward. Give it to the list, outside any scrolling:
// a scrolling parent clips a row's bounds, and a screen reader would mark the row short of its ring.
fun Modifier.hangsOut(padding: Dp): Modifier = layout { measurable, constraints ->
    val reach = padding.roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = reach))
    layout(placeable.width - reach, placeable.height) { placeable.placeRelative(-reach, 0) }
}
