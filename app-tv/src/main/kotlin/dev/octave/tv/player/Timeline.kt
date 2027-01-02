package dev.octave.tv.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import dev.octave.tv.grid.TonightClock
import dev.octave.tv.home.clockTime
import dev.octave.tv.sharedWords
import dev.octave.tv.title.scaled
import dev.octave.tv.ui.theme.FOCUS_RING_REACH
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR
import kotlin.math.abs
import kotlin.math.roundToInt

internal val TRACK_HEIGHT = 8.tvDp
private val THUMB = 28.tvDp
// The room the thumb needs, the track centered in it, and how far the track's edges sit inside that room.
internal val TRACK_AREA = THUMB
internal val TRACK_INSET = (TRACK_AREA - TRACK_HEIGHT) / 2
// From the line above the timeline to the track's top edge.
private val TIMELINE_GAP = Tokens.sysSpaceL.tvDp - TRACK_INSET
// How far the focus ring round the thumb's room reaches past it. The times' cap line sits a gap under the ring and a held
// key's bubble a gap above it, whether the timeline has focus or not, so neither moves as focus comes.
private val RING_REACH = FOCUS_RING_REACH.tvDp
private val TIMES_CAP_GAP = RING_REACH + Tokens.sysSpaceXs.tvDp
private val BUBBLE_ABOVE = RING_REACH + Tokens.sysSpaceXs.tvDp
private val TIMES_APART = Tokens.sysSpaceM.tvDp
// The playing place's short rose tick while the marker is away from it, as the board draws it.
private val TICK_WIDTH = 14.tvDp
private val TICK_HEIGHT = 24.tvDp
private val TICK_CORNER = 3.tvDp
// The bubble's target is the board's 34 px SemiBold; the distance under it keeps the times' size.
private val BUBBLE_CORNER = 16.tvDp
private val BUBBLE_TARGET_STYLE = OctaveType.time.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
// The chevrons that say how fast a held key moves the marker: their size and how far apart they stand, in canvas pixels
// that grow with the text size as the times do, and how faint an unlit one is.
private const val CHEVRON_ICON = 36
private const val CHEVRONS_APART = 20
private const val UNLIT_ALPHA = 0.25f
// The track between the playing place and the marker: the rose fill, faded.
private const val TOWARD_MARKER_ALPHA = 0.45f

// The timeline: the place line's track, the part loaded ahead, the rose fill to the place and a round thumb, with the
// times either side. While Left or Right is down the thumb is the marker and a rose tick keeps the playing place;
// held, the bubble shows above the marker. The times stay at the playing place. Without the film's length there is no
// thumb, and without its place either, no time: 0 would be a place the film may not be at.
@Composable
internal fun Timeline(controls: PlayerControls, onBubbleTop: (Float?) -> Unit) {
    val duration = controls.lengthMs
    val position = controls.positionMs
    val shownAt = controls.seekingTo ?: position
    val placeKnown = duration != null || position > 0
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    val spoken = spokenTimeOf(shownAt, duration)
    val loaded = share(controls.bufferedMs, duration)
    val name = sharedWords(SharedR.string.player_timeline)
    val trackColors = trackColors()
    Column(Modifier.fillMaxWidth().padding(top = TIMELINE_GAP)) {
        val target = controls.seekingTo
        if (controls.bubbleShows && target != null && duration != null) SeekBubble(controls, target, duration, onBubbleTop)
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(TRACK_AREA)
                .focusRequester(controls.requesters.getValue(BandControl.Timeline))
                .focusProperties { canFocus = controls.shown == Shown.Band && !controls.failed }
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) controls.focused(BandControl.Timeline)
                }
                .semantics {
                    contentDescription = name
                    loadedShare = loaded
                    if (placeKnown) stateDescription = spoken
                    progressBarRangeInfo = if (duration == null) {
                        ProgressBarRangeInfo.Indeterminate
                    } else {
                        ProgressBarRangeInfo(shownAt.toFloat(), 0f..duration.toFloat().coerceAtLeast(1f))
                    }
                }
                .clickable(interactionSource = null, indication = null, role = Role.Button) {
                    controls.activate(BandControl.Timeline)
                }
                .focusRing(focused, colors.focusRing),
        ) {
            val marker = controls.seekingTo?.let { share(it, duration) }
            drawTrack(trackColors, Places(duration?.let { share(position, it) }, loaded, marker))
        }
        Times(position.takeIf { placeKnown }, duration)
    }
}

internal fun share(at: Long, duration: Long?): Float {
    if (duration == null || duration <= 0) return 0f
    return (at.toFloat() / duration).coerceIn(0f, 1f)
}

// How much of the film the timeline shows loaded, for tests: nothing is said aloud of it.
internal val LoadedShare = SemanticsPropertyKey<Float>("LoadedShare")
private var SemanticsPropertyReceiver.loadedShare by LoadedShare

internal class TrackColors(val track: Color, val loaded: Color, val fill: Color, val thumb: Color)

// The part loaded ahead is the secondary text tone, which reads as the primary at 45% over the track.
@Composable
internal fun trackColors(): TrackColors = OctaveColors.run {
    TrackColors(progressTrack, playerTextSecondary, playerFill, scrubberThumb)
}

// Shares of the film: the playing place, none without the film's length; how far it is loaded; and the marker while
// Left or Right is down.
private class Places(val place: Float?, val loaded: Float, val marker: Float?)

private fun DrawScope.drawTrack(colors: TrackColors, places: Places) {
    val trackHeight = TRACK_HEIGHT.toPx()
    val top = (size.height - trackHeight) / 2
    val corner = CornerRadius(trackHeight / 2)
    fun bar(color: Color, from: Float, to: Float) = drawRoundRect(
        color,
        topLeft = Offset(size.width * from, top),
        size = Size(size.width * (to - from), trackHeight),
        cornerRadius = corner,
    )
    bar(colors.track, 0f, 1f)
    val place = places.place ?: return
    val marker = places.marker ?: place
    bar(colors.loaded, 0f, places.loaded)
    bar(colors.fill, 0f, minOf(place, marker))
    bar(colors.fill.copy(alpha = TOWARD_MARKER_ALPHA), minOf(place, marker), maxOf(place, marker))
    if (places.marker != null) drawTick(colors.fill, place)
    drawThumb(colors.thumb, marker)
}

internal fun DrawScope.drawThumb(color: Color, at: Float) {
    val thumb = THUMB.toPx()
    val left = leftInside(size.width * at, thumb, size.width)
    drawCircle(color, radius = thumb / 2, center = Offset(left + thumb / 2, size.height / 2))
}

private fun DrawScope.drawTick(color: Color, place: Float) {
    val width = TICK_WIDTH.toPx()
    val height = TICK_HEIGHT.toPx()
    val left = leftInside(size.width * place, width, size.width)
    drawRoundRect(
        color,
        topLeft = Offset(left, (size.height - height) / 2),
        size = Size(width, height),
        cornerRadius = CornerRadius(TICK_CORNER.toPx()),
    )
}

// The time played at the left; at the right when the film ends and the time left, with a minus. Each starts on its
// cap line, a gap under the focus ring, so the times end on their own baseline.
@Composable
private fun Times(at: Long?, duration: Long?) {
    val colors = OctaveColors
    val style = OctaveType.time
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Empty rather than absent, so the row keeps its height.
        val played = at?.let { clockOf(it) }.orEmpty()
        OctaveText(played, style, Modifier.capLineBelow(TIMES_CAP_GAP, style), color = colors.playerTextPrimary)
        if (duration == null || at == null) return@Row
        val left = (duration - at).coerceAtLeast(0)
        Row(horizontalArrangement = Arrangement.spacedBy(TIMES_APART)) {
            val ends = clockTime(TonightClock.now() + left)
            OctaveText(
                sharedWords(SharedR.string.player_ends_at, "time" to ends),
                style,
                Modifier.capLineBelow(TIMES_CAP_GAP, style),
                color = colors.playerTextSecondary,
            )
            OctaveText(
                sharedWords(SharedR.string.player_remaining, "time" to clockOf(left)),
                style,
                Modifier.capLineBelow(TIMES_CAP_GAP, style),
                color = colors.playerTextPrimary,
            )
        }
    }
}

// Above the marker, the time the film will seek to, and under it how far that is from the playing place. It takes no
// room in the band, so nothing moves as it comes and goes, and it stays between the band's edges. The timeline says the
// target aloud, so a screen reader skips it. Its width is the same whatever the times and the speed, so it never shakes.
// `onTop` is told where its top is, and null once it has gone.
@Composable
private fun SeekBubble(controls: PlayerControls, target: Long, duration: Long, onTop: (Float?) -> Unit) {
    DisposableEffect(Unit) { onDispose { onTop(null) } }
    val colors = OctaveColors
    val playing = controls.positionMs
    val distance = clockOf(abs(target - playing))
    // No distance has no sign.
    val words = when {
        target > playing -> sharedWords(SharedR.string.player_ahead_by, "time" to distance)
        target < playing -> sharedWords(SharedR.string.player_remaining, "time" to distance)
        else -> distance
    }
    val forward = controls.seeksForward
    val speed = controls.seekSpeed
    val share = share(target, duration)
    Row(
        Modifier
            .layout { measurable, constraints ->
                val bubble = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val width = constraints.maxWidth
                val left = bubbleLeft(width, bubble.width, THUMB.toPx(), share)
                layout(width, 0) { bubble.place(left, -bubble.height - BUBBLE_ABOVE.roundToPx()) }
            }
            .onGloballyPositioned { onTop(it.positionInRoot().y) }
            .semantics {
                hideFromAccessibility()
                shownSpeed = if (forward) speed else -speed
            }
            .background(colors.surfaceRaised, RoundedCornerShape(BUBBLE_CORNER))
            .padding(horizontal = Tokens.sysSpaceM.tvDp, vertical = Tokens.sysSpaceS.tvDp),
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Chevrons(lit = if (forward) 0 else speed, Modifier.scale(scaleX = -1f, scaleY = 1f), shows = !forward)
        Column(
            Modifier.width(widestTimes(duration)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceXs.tvDp),
        ) {
            OctaveText(clockOf(target), BUBBLE_TARGET_STYLE, color = colors.playerTextPrimary)
            OctaveText(words, OctaveType.time, color = colors.playerTextSecondary)
        }
        Chevrons(lit = if (forward) speed else 0, Modifier, shows = forward)
    }
}

// The speed a hold's bubble shows, less than 0 toward the start, for tests: nothing is said aloud of it.
internal val ShownSpeed = SemanticsPropertyKey<Int>("ShownSpeed")
private var SemanticsPropertyReceiver.shownSpeed by ShownSpeed

// One chevron for each speed, lit from the time outward, and none lit while the marker stands still. The side away from
// where the key points keeps their room empty.
@Composable
private fun Chevrons(lit: Int, modifier: Modifier, shows: Boolean) {
    val chevron = painterResource(SharedR.drawable.ic_next_bold)
    val color = OctaveColors.playerTextPrimary
    val iconSize = scaled(CHEVRON_ICON)
    val apart = scaled(CHEVRONS_APART)
    Canvas(modifier.size(apart * SEEK_SPEEDS, iconSize)) {
        if (!shows) return@Canvas
        val icon = iconSize.toPx()
        val width = apart.toPx()
        repeat(SEEK_SPEEDS) { place ->
            translate(left = place * width - (icon - width) / 2) {
                with(chevron) {
                    draw(Size(icon, icon), if (place < lit) 1f else UNLIT_ALPHA, ColorFilter.tint(color))
                }
            }
        }
    }
}

// The room the bubble's longest times take: every digit is as wide as any other, and no time is longer than the film's.
@Composable
private fun widestTimes(duration: Long): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val longest = clockOf(duration)
    val distances = listOf(SharedR.string.player_ahead_by, SharedR.string.player_remaining)
        .map { sharedWords(it, "time" to longest) }
    return remember(longest, distances, density) {
        val widths = distances.map { measurer.measure(it, OctaveType.time).size.width } +
            measurer.measure(longest, BUBBLE_TARGET_STYLE).size.width
        with(density) { widths.max().toDp() }
    }
}

// Centered on the thumb, which stays inside the track, and moved inward only as far as the band's edges need.
private fun bubbleLeft(width: Int, bubbleWidth: Int, thumb: Float, share: Float): Int {
    val center = leftInside(width * share, thumb, width.toFloat()) + thumb / 2
    return leftInside(center, bubbleWidth.toFloat(), width.toFloat()).roundToInt()
}

// The left edge of something `span` wide centered on `at`, moved inward to stay between 0 and `size`, and at 0 when it
// is wider than `size`, as in a layout pass that has no width yet.
internal fun leftInside(at: Float, span: Float, size: Float): Float =
    (at - span / 2).coerceAtMost(size - span).coerceAtLeast(0f)
