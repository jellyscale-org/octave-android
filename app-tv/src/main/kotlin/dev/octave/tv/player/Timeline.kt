package dev.octave.tv.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.octave.tv.grid.TonightClock
import dev.octave.tv.home.clockTime
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val TRACK_HEIGHT = 8.tvDp
private val THUMB = 28.tvDp
// The room the thumb needs, the track centered in it, and how far the track's edges sit inside that room.
private val TRACK_AREA = THUMB
private val TRACK_INSET = (TRACK_AREA - TRACK_HEIGHT) / 2
// From the line above the timeline to the track's top edge, and from the thumb's room to the times' cap line. The
// times' cap line sits the focus ring's whole reach under the room, so the ring round it always ends above the
// digits' ink, and the times keep their place whether the timeline has focus or not.
private val TIMELINE_GAP = Tokens.sysSpaceL.tvDp - TRACK_INSET
private val TIMES_CAP_GAP = (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp
private val TIMES_APART = Tokens.sysSpaceM.tvDp
private val MARK_WIDTH = 4.tvDp
// The old place's mark is the thumb's height, the room the timeline draws in, so the band's steps above and below
// hold as the track's do.
private val MARK_HEIGHT = THUMB

// The timeline: the place line's track, the part loaded ahead, the rose fill to the place and a round thumb, with the
// times either side. On it Left and Right choose a place, marked by the thumb, the old place marked until Select.
@Composable
internal fun Timeline(controls: PlayerControls) {
    val duration = controls.state.durationMs
    val position = controls.positionMs
    val shownAt = controls.seekingTo ?: position
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    val spoken = spokenTimeOf(shownAt, duration)
    val loaded = share(controls.bufferedMs, duration)
    val name = sharedWords(SharedR.string.player_timeline)
    // The part loaded ahead is the secondary text tone, which reads as the primary at 45% over the track.
    val trackColors = TrackColors(colors.progressTrack, colors.playerTextSecondary, colors.playerFill, colors.scrubberThumb)
    Column(Modifier.fillMaxWidth().padding(top = TIMELINE_GAP)) {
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
                    stateDescription = spoken
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = shownAt.toFloat(),
                        range = 0f..(duration ?: 0L).toFloat().coerceAtLeast(1f),
                    )
                }
                .clickable(interactionSource = null, indication = null, role = Role.Button) {
                    controls.activate(BandControl.Timeline)
                }
                .focusRing(focused, colors.focusRing),
        ) {
            val oldPlace = controls.seekingTo?.let { share(position, duration) }
            drawTrack(trackColors, Places(share(shownAt, duration), loaded, oldPlace))
        }
        Times(shownAt, duration)
    }
}

private fun share(at: Long, duration: Long?): Float {
    if (duration == null || duration <= 0) return 0f
    return (at.toFloat() / duration).coerceIn(0f, 1f)
}

// How much of the film the timeline shows loaded, for tests: nothing is said aloud of it.
internal val LoadedShare = SemanticsPropertyKey<Float>("LoadedShare")
private var SemanticsPropertyReceiver.loadedShare by LoadedShare

private class TrackColors(val track: Color, val loaded: Color, val fill: Color, val thumb: Color)

// Shares of the film: the place shown, how far it is loaded, and the old place while a new one waits for Select.
private class Places(val place: Float, val loaded: Float, val oldPlace: Float?)

private fun DrawScope.drawTrack(colors: TrackColors, places: Places) {
    val trackHeight = TRACK_HEIGHT.toPx()
    val top = (size.height - trackHeight) / 2
    val corner = CornerRadius(trackHeight / 2)
    fun bar(color: Color, share: Float) =
        drawRoundRect(color, topLeft = Offset(0f, top), size = Size(size.width * share, trackHeight), cornerRadius = corner)
    bar(colors.track, 1f)
    bar(colors.loaded, places.loaded)
    bar(colors.fill, places.place)
    places.oldPlace?.let { old ->
        val mark = MARK_WIDTH.toPx()
        drawRect(colors.loaded, topLeft = Offset(size.width * old - mark / 2, 0f), size = Size(mark, MARK_HEIGHT.toPx()))
    }
    val thumb = THUMB.toPx()
    val thumbX = (size.width * places.place - thumb / 2).coerceIn(0f, size.width - thumb)
    drawCircle(colors.thumb, radius = thumb / 2, center = Offset(thumbX + thumb / 2, size.height / 2))
}

// The time played at the left; at the right when the film ends and the time left, with a minus. Each starts on its
// cap line `s` under the track's foot, so the times end on their own baseline.
@Composable
private fun Times(at: Long, duration: Long?) {
    val colors = OctaveColors
    val style = OctaveType.time
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OctaveText(clockOf(at), style, Modifier.capLineBelow(TIMES_CAP_GAP, style), color = colors.playerTextPrimary)
        if (duration == null) return@Row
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
