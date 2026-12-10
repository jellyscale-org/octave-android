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
