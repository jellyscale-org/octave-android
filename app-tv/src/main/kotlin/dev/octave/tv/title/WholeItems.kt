package dev.octave.tv.title

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.toSize
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.ceil
import kotlin.math.floor
import dev.octave.design.OctaveTokensTvDark as Tokens

// Where a scrolling part of a page shows its items, in the root: an item that lies only partly inside is not drawn,
// so a page scrolled at large text shows whole items, never one cut mid-line.
internal class ShownArea {
    var bounds by mutableStateOf(Rect.Zero)
}

internal val LocalShownArea = compositionLocalOf<ShownArea?> { null }

// Records where the scrolling part is, less `inset` pixels at its top and foot, as the area its items show in.
internal fun Modifier.showsItemsIn(area: ShownArea, inset: Int = 0): Modifier = onGloballyPositioned {
    val bounds = Rect(it.positionInRoot(), it.size.toSize())
    area.bounds = bounds.copy(top = bounds.top + inset, bottom = bounds.bottom - inset)
}

// Drawn only while wholly inside the area its scrolling part shows items in; outside one, always drawn.
@Composable
internal fun Modifier.drawnOnlyWhole(): Modifier {
    val area = LocalShownArea.current ?: return this
    val placed = remember { PlacedBounds() }
    return onGloballyPositioned { placed.bounds = Rect(it.positionInRoot(), it.size.toSize()) }
        .drawWithContent { if (isWhole(placed.bounds, area.bounds)) drawContent() }
}

// Drawn as `drawnOnlyWhole`, or `byLine` with every line that lies wholly inside the area, as a description taller than
// the screen is. While its foot is `moving` nothing shows past it; still, the ring round its last words does.
@Composable
internal fun Modifier.drawnInWholeLines(byLine: Boolean, moving: () -> Boolean, lineHeight: () -> Int): Modifier {
    if (!byLine) return drawnOnlyWhole()
    val area = LocalShownArea.current
    val placed = remember { PlacedBounds() }
    return onGloballyPositioned { placed.bounds = Rect(it.positionInRoot(), it.size.toSize()) }
        .drawWithContent {
            val ring = (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp.toPx()
            val foot = if (moving()) size.height else size.height + ring
            val line = lineHeight()
            val shown = area?.bounds?.translate(0f, -placed.bounds.top)?.takeIf { line > 0 }
            val firstLine = shown?.let { ceil((it.top - 1) / line) * line } ?: 0f
            val lastLine = shown?.takeIf { it.bottom < size.height - 1 }?.let { floor((it.bottom + 1) / line) * line } ?: foot
            clipRect(-ring, if (firstLine > 0f) firstLine else -ring, size.width + ring, lastLine) {
                this@drawWithContent.drawContent()
            }
        }
}

private class PlacedBounds {
    var bounds by mutableStateOf(Rect.Zero)
}

// A pixel's leeway for rounding.
private fun isWhole(item: Rect, area: Rect): Boolean =
    item.top >= area.top - 1 && item.bottom <= area.bottom + 1

// Nothing drawn above or below the safe area, but for the ring of what lies at its edge. The sides aren't cut, so
// a ring reaching into the side margin shows whole.
internal fun Modifier.clippedToTheSafeArea(top: Boolean = true, bottom: Boolean = true): Modifier = drawWithContent {
    val inset = (Tokens.sysSpaceInsetY - Tokens.sysFocusRingOffset - Tokens.sysFocusRingWidth).tvDp.toPx()
    val clipTop = if (top) inset else 0f
    val clipBottom = if (bottom) size.height - inset else size.height
    clipRect(left = -size.width, top = clipTop, right = 2 * size.width, bottom = clipBottom) {
        this@drawWithContent.drawContent()
    }
}
