package dev.octave.tv.title

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import dev.octave.tv.grid.Icon
import dev.octave.tv.grid.MINUTE_MILLIS
import dev.octave.tv.home.clockTime
import dev.octave.tv.home.spokenTimeLeft
import dev.octave.tv.home.timeLeft
import dev.octave.tv.sharedWords
import dev.octave.tv.startRoom
import dev.octave.tv.title.stage.OnFill
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR

// The play button's figures at the default text size, in canvas pixels.
private const val HEIGHT = 96
private const val LEAST_WIDTH = 300
private const val CORNER = 48
private const val INSET = 10
private const val RING = 76
private const val RING_STROKE = 6
private const val DISC = 56
private const val ICON = 26
private const val WORDS_GAP = 20
private const val END_CLEAR = 36
private const val HAIRLINE = 2

// The clear space between the rose and the track at each end, past their round ends.
private const val RING_GAP = 4

// Where the place starts: the top of the ring, turning clockwise.
private const val RING_START = -90f

// The least of either part drawn, so just started and nearly done still show a dot of rose and a dot of track.
private const val DOT_DEGREES = 0.5f

// From 130% text every part grows with the words, by 1.1 at 130% and 1.7 at 200%, so two lines of words never
// outgrow the ring; below 130% only the words grow.
private const val GROWS_FROM = 1.3f
private const val GROWTH_AT_130 = 1.1f
private const val GROWTH_PER_STEP = (1.7f - GROWTH_AT_130) / (2f - GROWS_FROM)

internal fun playButtonGrowth(fontScale: Float): Float {
    if (fontScale < GROWS_FROM) return 1f
    return GROWTH_AT_130 + (fontScale - GROWS_FROM) * GROWTH_PER_STEP
}

// How tall the button is with one block of words, in canvas pixels.
internal fun playButtonHeight(fontScale: Float): Int = (HEIGHT * playButtonGrowth(fontScale)).toInt()

// How tall the button is with its action and a line under it, as it lays them out: at large text the two lines can
// outgrow its least height.
@Composable
internal fun playButtonHeightWithLine(): Dp {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    return remember(density, measurer) {
        val growth = playButtonGrowth(density.fontScale)
        val part = { pixels: Int -> (pixels * growth).toInt().tvDp }
        val words = measurer.measure("A", OctaveType.resume).size.height + measurer.measure("A", OctaveType.time).size.height
        val inside = maxOf(part(RING), with(density) { words.toDp() })
        maxOf(part(HEIGHT), inside + part(INSET) * 2)
    }
}

// A title's Resume or Play: a capsule of the control tone with a hairline edge, leading with a rose disc ringed by
// the place, then the action and the place's words under it. Without a place there is no ring. Longer words grow it
// downwards, the ring staying at the top. Focus is the ring outside it; its fill never changes. Right to left the
// ring leads at the right, still turning clockwise, and the play icon still points right.
@Composable
internal fun PlayButton(
    action: String,
    line: String?,
    spoken: String,
    watched: Float?,
    requester: FocusRequester,
    modifier: Modifier = Modifier,
    // Whether the button draws its ring and lift, from whether it has focus: Home keeps them on the control focus
    // left while its page glides.
    drawsFocus: (focused: Boolean) -> Boolean = { it },
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shown = drawsFocus(focused)
    val colors = OctaveColors
    val growth = playButtonGrowth(LocalDensity.current.fontScale)
    val part = { pixels: Int -> (pixels * growth).toInt().tvDp }
    val corner = part(CORNER)
    val shape = cornerShape(corner)
    Row(
        modifier
            // Room at the start for the lifted ring past the margin, by the measured width: the button stands at the
            // content's start on the stage, and its lifted shape and whole ring stay inside the safe area.
            .liftRoom()
            .widthIn(min = LEAST_WIDTH.tvDp)
            .heightIn(min = part(HEIGHT))
            .focusRequester(requester)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .semantics { contentDescription = spoken }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .focusLift(shown, BUTTON_LIFT)
            .focusRing(shown, colors.focusRing, corner)
            .background(colors.surfaceControl, shape)
            .border(HAIRLINE.tvDp, colors.lineHairline, shape)
            .padding(start = part(INSET), top = part(INSET), bottom = part(INSET), end = part(END_CLEAR)),
        horizontalArrangement = Arrangement.spacedBy(part(WORDS_GAP)),
    ) {
        // Inside its own opaque fill, nothing here needs anything of a picture behind it.
        OnFill(colors.surfaceControl) {
            PlaceRing(watched, part(RING), part(RING_STROKE), part(DISC), part(ICON))
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .heightIn(min = part(RING)),
                verticalArrangement = Arrangement.Center,
            ) {
                OctaveText(action, OctaveType.resume)
                line?.let { OctaveText(keepDayPeriod(it), OctaveType.time, color = colors.textSecondary) }
            }
        }
    }
}

// Gives the button room at its start, by its measured width, for what of its lifted ring's reach the margin before
// the content's start can't hold, so its lifted ring stays inside the safe area.
internal fun Modifier.liftRoom(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val room = startRoom(liftedRingReach(placeable.width.toDp(), BUTTON_LIFT)).tvDp.roundToPx()
    layout(placeable.width + room, placeable.height) { placeable.place(room, 0) }
}

@Composable
private fun PlaceRing(watched: Float?, ring: Dp, stroke: Dp, disc: Dp, icon: Dp) {
    val colors = OctaveColors
    val rose = colors.progressFill
    val track = colors.progressTrack
    Box(Modifier.size(ring), contentAlignment = Alignment.Center) {
        if (watched != null) {
            // To assistive technology the ring is a progress bar with how far the viewer got.
            Canvas(
                Modifier
                    .fillMaxSize()
                    .semantics { progressBarRangeInfo = ProgressBarRangeInfo(watched.coerceIn(0f, 1f), 0f..1f) },
            ) { drawPlace(watched, stroke.toPx(), rose, track) }
        }
        Box(Modifier.size(disc).background(colors.accentFill, CircleShape), contentAlignment = Alignment.Center) {
            Icon(SharedR.drawable.ic_play, icon, colors.textOnAccent)
        }
    }
}

// Rose from the top to the place, clockwise, then the track for the rest, with a gap at each end.
private fun DrawScope.drawPlace(watched: Float, stroke: Float, rose: Color, track: Color) {
    val radius = (size.minDimension - stroke) / 2
    val gap = Math.toDegrees(((RING_GAP.tvDp.toPx() + stroke) / radius).toDouble()).toFloat()
    val around = 360f - 2 * gap
    val roseSweep = (watched * around).coerceIn(DOT_DEGREES, around - DOT_DEGREES)
    val topLeft = Offset(stroke / 2, stroke / 2)
    val arcSize = Size(radius * 2, radius * 2)
    val style = Stroke(stroke, cap = StrokeCap.Round)
    drawArc(rose, RING_START, roseSweep, useCenter = false, topLeft = topLeft, size = arcSize, style = style)
    val trackStart = RING_START + roseSweep + gap
    drawArc(track, trackStart, around - roseSweep, useCenter = false, topLeft = topLeft, size = arcSize, style = style)
}

// The place's words: "1 h 12 min left, ends at 22:52" from a place; "Ends at 23:14" from the start; nothing where the
// running time isn't known.
@Composable
internal fun playLine(minutesLeft: Int?, minutes: Int?, now: Long): String? {
    if (minutesLeft != null) return endsAt(timeLeft(minutesLeft), now, minutesLeft)
    val length = minutes ?: return null
    return sharedWords(SharedR.string.player_ends_at, "time" to clockTime(now + length * MINUTE_MILLIS))
}

// The same words in full for a screen reader: "1 hour 12 minutes left, ends at 22:52".
@Composable
internal fun spokenPlayLine(minutesLeft: Int?, minutes: Int?, now: Long): String? {
    if (minutesLeft != null) return endsAt(spokenTimeLeft(minutesLeft), now, minutesLeft)
    return playLine(null, minutes, now)
}

// The button's name is both its lines.
@Composable
internal fun spokenPlay(action: String, line: String?): String = line?.let { twoFacts(action, it) } ?: action

// A clock time never breaks from its AM or PM: the space between the last digit and a closing word holds,
// including when a picture mark follows after " · ".
private val DAY_PERIOD_SPACE = Regex("(?<=\\d) (?=[^\\s\\d]+(?=\\s·|$))")

internal fun keepDayPeriod(line: String): String = line.replace(DAY_PERIOD_SPACE, " ")
