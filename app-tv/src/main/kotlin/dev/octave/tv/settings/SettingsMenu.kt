package dev.octave.tv.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens

// A menu opened from a row: 560 wide, corners 28, padding 40, on the raised tone over a 30% black dim.
private val MENU_WIDTH = 560.tvDp
private val MENU_PADDING = Tokens.sysSpaceL.tvDp
private val MENU_CORNERS = 28.tvDp
private val MENU_ABOVE_ROW = 16.tvDp
private val MENU_SIDE = 24.dp
private val DIM = Color.Black.copy(alpha = 0.3f)

private const val MENU_HEADING_SIZE = 32
internal val MENU_HEADING =
    OctaveType.label.copy(fontSize = (MENU_HEADING_SIZE / 2f).sp, fontWeight = FontWeight.SemiBold)

// How far in from a clipped edge its rows fade.
internal val EDGE_FADE = 24.tvDp

// The menu at `row`, which is where that row is drawn in the root; `origin` is the page's own place there. It stays
// inside the safe area, no taller than it, and focus stays inside the menu.
@Composable
internal fun SettingsMenu(row: Rect?, origin: Offset, title: String, content: @Composable ColumnScope.() -> Unit) {
    val at = row?.translate(-origin)?.topLeft ?: Offset.Zero
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(DIM).clearAndSetSemantics {})
        Column(
            Modifier
                .menuAt(at)
                .width(MENU_WIDTH)
                .semantics { paneTitle = title }
                .clip(cornerShape(MENU_CORNERS))
                .background(OctaveColors.surfaceRaised)
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .padding(MENU_PADDING),
            content = content,
        )
    }
}

private fun Modifier.menuAt(row: Offset): Modifier = layout { measurable, constraints ->
    val inset = Tokens.sysSpaceInsetY.tvDp.roundToPx()
    val side = MENU_SIDE.roundToPx()
    val tallest = (constraints.maxHeight - 2 * inset).coerceAtLeast(0)
    val menu = measurable.measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = tallest))
    val farthest = (constraints.maxWidth - side - menu.width).coerceAtLeast(side)
    val lowest = (constraints.maxHeight - inset - menu.height).coerceAtLeast(inset)
    layout(constraints.maxWidth, constraints.maxHeight) {
        val left = row.x.roundToInt().coerceIn(side, farthest)
        val top = (row.y.roundToInt() - MENU_ABOVE_ROW.roundToPx()).coerceIn(inset, lowest)
        menu.place(left, top)
    }
}

// A list's rows fade into the `ground` they stand on at an edge that hides more of them. Drawn over them, not cut out
// of them: a layer of its own would cut the focus ring at the list's sides.
internal fun Modifier.edgeFade(ground: Color, above: () -> Boolean, below: () -> Boolean): Modifier =
    drawWithContent {
        drawContent()
        val fade = EDGE_FADE.toPx()
        val clear = ground.copy(alpha = 0f)
        val band = Size(size.width, fade)
        if (above()) drawRect(Brush.verticalGradient(listOf(ground, clear), 0f, fade), size = band)
        if (below()) {
            val foot = size.height - fade
            drawRect(Brush.verticalGradient(listOf(clear, ground), foot, size.height), Offset(0f, foot), band)
        }
    }
