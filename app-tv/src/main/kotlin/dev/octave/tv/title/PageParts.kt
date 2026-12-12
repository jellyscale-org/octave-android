package dev.octave.tv.title

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import dev.octave.tv.grid.Icon
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.endsOnBaseline
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// A title past three lines at title size is set at subheading size; at large text, one past this many characters.
private const val TITLE_LINES = 3
private const val LARGE_TEXT_TITLE_CHARACTERS = 45

private val CHEVRON = 44.tvDp
private val SHEET_START_PADDING = 48.tvDp
private val EDGE = 2.tvDp

// The room a sheet's content keeps above its first control for that control's ring.
internal val SHEET_RING_ROOM = (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp

// The page's heading: the title in Geist Serif, whole, wrapping as it needs. A long one is set smaller, in the
// display weight, so the actions stay in view; it is never cut. `width` is the column's, or none for the whole width.
@Composable
internal fun PageTitle(title: String, width: Dp?) {
    TightText(
        title,
        pageTitleStyle(title, width),
        Modifier
            .drawnOnlyWhole()
            .semantics { heading() },
        OctaveColors.textDisplay,
    )
}

@Composable
private fun pageTitleStyle(title: String, width: Dp?): TextStyle {
    if (isLongTitle(title, width)) return OctaveType.subheading.copy(fontWeight = FontWeight.Bold)
    return OctaveType.title
}

@Composable
private fun isLongTitle(title: String, width: Dp?): Boolean {
    if (isLargeText()) return title.length > LARGE_TEXT_TITLE_CHARACTERS
    val measurer = rememberTextMeasurer()
    val pixels = with(LocalDensity.current) { width?.roundToPx() } ?: return false
    return remember(title, pixels, measurer) {
        measurer.measure(title, OctaveType.title, constraints = Constraints(maxWidth = pixels)).lineCount > TITLE_LINES
    }
}

// Scrolls what has focus into view with its ring: by as little as it takes, its ring whole. `inset` keeps it that far
// inside the scrolling part's top and foot, as the safe area is inside a part that fills the screen.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberRingInView(inset: Dp = 0.tvDp): BringIntoViewSpec {
    val ring = (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp
    val reach = with(LocalDensity.current) { (inset + ring).toPx() }
    return remember(reach) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val above = offset - reach
                val below = offset + size + reach - containerSize
                if (above < 0f) return above
                if (below > 0f) return below.coerceAtMost(above)
                return 0f
            }
        }
    }
}

// The down chevron in secondary text, where more follows below. It takes its room either way, so nothing moves as
// it comes and goes; it takes no focus.
@Composable
internal fun MoreBelow(shown: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .alpha(if (shown) 1f else 0f)
            .clearAndSetSemantics {},
    ) {
        Icon(SharedR.drawable.ic_down, CHEVRON, OctaveColors.textSecondary)
    }
}

// A sheet from the right over a scrim, fading in and out. It is always there, unseen and unfocusable while closed,
// so that focus can move into it in the same step as it opens; focus stays inside it while it is open.
@Composable
internal fun PageSheet(
    open: Boolean,
    heading: String,
    isOpen: () -> Boolean,
    // Above the heading, in secondary words: where the sheet belongs, such as "Season 2, episode 6".
    kicker: String? = null,
    headingStyle: TextStyle = OctaveType.heading,
    // In canvas pixels at the default text size; at large text every sheet takes half the screen.
    width: Int = Tokens.sysSizeSheetWidth,
    // Close under the heading, in secondary words, such as an episode's running time.
    underHeading: String? = null,
    // The heading's gaps measured as seen, for content that keeps room for its first control's ring.
    measured: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = OctaveTokens
    val duration = if (open) tokens.sysMotionDurationEnter else tokens.sysMotionDurationExit
    val easing = if (open) tokens.sysMotionEasingEnter else tokens.sysMotionEasingExit
    val shown by animateFloatAsState(
        if (open) 1f else 0f,
        tween(duration, easing = CubicBezierEasing(easing[0], easing[1], easing[2], easing[3])),
        label = "sheet",
    )
    val sheetWidth = if (isLargeText()) Tokens.sysLargeTextSheetWidth else width
    val colors = OctaveColors
    val hidden = if (open) Modifier.semantics { paneTitle = heading } else Modifier.clearAndSetSemantics {}
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = shown }
            .then(hidden)
            .background(colors.scrim),
        contentAlignment = Alignment.TopEnd,
    ) {
        Column(
            Modifier
                .fillMaxHeight()
                .width(sheetWidth.tvDp)
                .background(colors.sheetFill)
                .drawBehind {
                    val line = EDGE.toPx()
                    drawLine(colors.lineSubtle, Offset(line / 2, 0f), Offset(line / 2, size.height), line)
                }
                .focusProperties { onExit = { if (isOpen()) cancelFocusChange() } }
                .focusGroup()
                // The end takes the ring's reach past the safe edge, so a row filling the sheet keeps its whole
                // ring inside the safe area.
                .padding(
                    start = SHEET_START_PADDING,
                    end = Tokens.sysSpaceInsetX.tvDp + SHEET_RING_ROOM,
                    top = Tokens.sysSpaceInsetY.tvDp,
                    bottom = Tokens.sysSpaceInsetY.tvDp,
                ),
        ) {
            if (measured) {
                MeasuredHeading(kicker, heading, headingStyle, underHeading)
            } else {
                BoxedHeading(kicker, heading, headingStyle, underHeading)
            }
            content()
        }
    }
}

// The heading's words placed as seen: `s` from one baseline to the next cap line, then `l` to the first control,
// whose ring the content keeps room for inside that gap. The first line keeps its line box's place.
@Composable
private fun MeasuredHeading(kicker: String?, heading: String, style: TextStyle, underHeading: String?) {
    val meta = OctaveType.meta
    val small = Tokens.sysSpaceS.tvDp
    val secondary = OctaveColors.textSecondary
    kicker?.let { OctaveText(it, meta, Modifier.endsOnBaseline(), secondary) }
    val placed = if (kicker == null) Modifier.endsOnBaseline() else Modifier.capLineBelow(small, style)
    TightText(heading, style, placed.semantics { heading() })
    underHeading?.let { OctaveText(it, meta, Modifier.capLineBelow(small, meta), secondary) }
    Spacer(Modifier.height(Tokens.sysSpaceL.tvDp - SHEET_RING_ROOM))
}

// The heading's words spaced by their line boxes, for content that keeps no room for a ring above it.
@Composable
private fun BoxedHeading(kicker: String?, heading: String, style: TextStyle, underHeading: String?) {
    val tiny = Tokens.sysSpaceXs.tvDp
    Column(Modifier.padding(bottom = Tokens.sysSpaceL.tvDp), verticalArrangement = Arrangement.spacedBy(tiny)) {
        kicker?.let { OctaveText(it, OctaveType.meta, color = OctaveColors.textSecondary) }
        TightText(heading, style, Modifier.semantics { heading() })
        underHeading?.let { OctaveText(it, OctaveType.meta, color = OctaveColors.textSecondary) }
    }
}
