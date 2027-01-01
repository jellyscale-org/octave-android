package dev.octave.tv.title

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.octave.tv.sample.SampleVersion
import dev.octave.tv.settings.LIMIT_CHOICES
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens

// Where a menu goes beside its button, and how the edges of its rows show that more are hidden.
private val MENU_TOP_GAP = Tokens.sysSpaceS.tvDp
private const val CANVAS_HEIGHT = 1080

internal val HIDDEN_FADE = 24.tvDp
private const val HEADING_LINE = 1.25f

// A name in body type over its facts in meta type, in canvas pixels: 28 × 1.5 and 24 × 1.35.
private const val VERSION_ROW = 75

// What the limits' level says under its heading: a line of meta type, and the gap over it.
private const val LIMIT_NOTE = 36

// What a version that can't play adds to its row: the reason, over two lines of meta type, and the row's padding.
private const val REFUSAL_LINES = 120

// In pixels: 16 under the button, or, where its tallest level would pass the safe area's foot there and there is more
// room above, 16 above it, so both levels open on the same side. `room` is the most it may stand there and stay inside
// the safe area.
internal class MenuPlace(private val under: Boolean, private val beside: Float, val room: Float) {
    fun top(height: Int): Float = if (under) beside else beside - height
}

internal fun Density.menuPlace(button: Rect, tallest: Float): MenuPlace {
    val gap = MENU_TOP_GAP.toPx()
    val inset = Tokens.sysSpaceInsetY.tvDp.toPx()
    val canvas = CANVAS_HEIGHT.tvDp.toPx()
    val below = canvas - inset - button.bottom - gap
    val above = button.top - gap - inset
    if (tallest <= below || below > above) return MenuPlace(under = true, button.bottom + gap, below)
    return MenuPlace(under = false, button.top - gap, above)
}

// The taller of the versions' level and the picture limits', in pixels: the menu's padding, a heading and a row for
// each choice, the words growing with the text.
@Composable
internal fun tallest(versions: List<SampleVersion>): Float {
    val density = LocalDensity.current
    val grows = density.fontScale.coerceAtLeast(1f)
    val padding = 2 * Tokens.sysSpaceL
    val heading = (HEADING_SIZE * HEADING_LINE + Tokens.sysSpaceM) * grows
    // A version's row holds its name over what it holds, taller than a control.
    val refused = versions.count { it.playsHere == false }
    val rows = versions.size * (maxOf(Tokens.sysSizeControl, VERSION_ROW) * grows + ROW_GAP_PX) +
        refused * REFUSAL_LINES * grows
    val limits = LIMIT_NOTE * grows + LIMIT_CHOICES.size * (Tokens.sysSizeControl * grows + ROW_GAP_PX)
    return with(density) { (padding + heading + maxOf(rows, limits)).roundToInt().tvDp.toPx() }
}

// Where rows are hidden past an edge, that edge fades into the menu's own tone.
internal fun Modifier.fadesWhereHidden(scroll: ScrollState, tone: Color): Modifier = drawWithContent {
    drawContent()
    val fade = HIDDEN_FADE.toPx()
    val edge = Size(size.width, fade)
    if (scroll.canScrollBackward) {
        drawRect(Brush.verticalGradient(listOf(tone, Color.Transparent), 0f, fade), size = edge)
    }
    if (scroll.canScrollForward) {
        val top = size.height - fade
        drawRect(Brush.verticalGradient(listOf(Color.Transparent, tone), top, size.height), Offset(0f, top), edge)
    }
}
