package dev.octave.tv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import dev.octave.tv.grid.Icon
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The band's stack, measured from type: the ground's top to the title's cap line, the title's baseline to the line
// under it, that line to the timeline's track, the track to its times, and the times to the buttons.
private val BAND_TOP = Tokens.sysSpaceL.tvDp
private val STATUS_GAP = Tokens.sysSpaceS.tvDp
private val BUTTONS_GAP = Tokens.sysSpaceM.tvDp
// The outlined button's content sits 32 px inside its edge, as the design's frames draw it (`0 32px`).
private val BUTTON_PADDING_X = 32.tvDp
// An icon to its words is `xs`, foundations §4; the frames draw the worded button's words alone.
private val ICON_GAP = Tokens.sysSpaceXs.tvDp
private val OUTLINE = 2.tvDp

// The band along the foot of the screen, on its solid ground: the title, a line saying what is happening, the
// timeline, then the buttons. It is always composed, so that a key can focus a control in the same step as the band
// appears; hidden, it draws nothing and nothing in it can take focus. With only the timeline asked for, the buttons
// take no room.
@Composable
internal fun BoxScope.Band(title: String, controls: PlayerControls, waiting: Boolean) {
    val shown = controls.shown
    val visible = (shown != Shown.Nothing || waiting) && !controls.failed
    val colors = OctaveColors
    // The foot and the right edge take the transport buttons' lifted ring reach, so a lifted shape and its whole
    // ring stay inside the safe area there.
    val ringRoom = liftedRingReach(if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeControl, BUTTON_LIFT).tvDp
    Column(
        Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .drawWithContent { if (visible) drawContent() }
            .then(if (visible) Modifier else Modifier.clearAndSetSemantics {})
            .background(colors.playerBand)
            .padding(
                start = Tokens.sysSpaceInsetX.tvDp,
                end = Tokens.sysSpaceInsetX.tvDp + ringRoom,
                bottom = Tokens.sysSpaceInsetY.tvDp + ringRoom,
            ),
    ) {
        TitleLines(title, statusLine(controls, waiting))
        Timeline(controls)
        BandButtons(controls, Modifier.collapsed { controls.shown != Shown.Band && controls.shown != Shown.Tracks })
    }
}

// The title, and under it what is happening, if anything: a wait, or where the film resumed. Its cap line is `l`
// under the ground's top, and the line under it `s` under the title's baseline.
@Composable
private fun TitleLines(title: String, status: String?) {
    val style = OctaveType.subheading
    Column {
        OctaveText(
            title,
            style,
            Modifier.capLineBelow(BAND_TOP, style),
            color = OctaveColors.playerTextPrimary,
            maxLines = 1,
        )
        status?.let {
            OctaveText(
                it,
                OctaveType.meta,
                Modifier.capLineBelow(STATUS_GAP, OctaveType.meta),
                color = OctaveColors.playerTextSecondary,
            )
        }
    }
}

@Composable
private fun statusLine(controls: PlayerControls, waiting: Boolean): String? {
    if (waiting) return sharedWords(SharedR.string.state_buffering)
    val resumed = controls.resumedAt ?: return null
    return sharedWords(SharedR.string.player_resumed_at, "time" to clockOf(resumed))
}

// Back and Forward by the skip step, and Pause or Play, at the left; Subtitles and audio at the right.
@Composable
private fun BandButtons(controls: PlayerControls, modifier: Modifier) {
    val step = (controls.skipMs() / 1000).toInt()
    val playing = !controls.paused
    Row(
        modifier.fillMaxWidth().padding(top = BUTTONS_GAP),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The transport's rooms start their lifted ring's reach inside the left safe edge, so the first room's
        // lifted shape and whole ring stay inside it: each room a control wide, so the glyphs are `l` apart with
        // their rooms `xs` apart.
        Row(
            Modifier.offset(x = liftedRingReach(if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeControl, BUTTON_LIFT).tvDp),
            horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceXs.tvDp),
        ) {
            IconButton(
                controls,
                BandControl.SkipBack,
                SharedR.drawable.ic_skip_back,
                sharedWords(SharedR.string.action_skip_back, "count" to step),
            )
            IconButton(
                controls,
                BandControl.PlayPause,
                if (playing) SharedR.drawable.ic_pause else SharedR.drawable.ic_play,
                sharedWords(if (playing) SharedR.string.action_pause else SharedR.string.action_play),
            )
            IconButton(
                controls,
                BandControl.SkipForward,
                SharedR.drawable.ic_skip_forward,
                sharedWords(SharedR.string.action_skip_forward, "count" to step),
            )
        }
        // shortcut: Playback (speed and the sleep timer) and How it plays are not in the band yet; speed waits for
        // Playback, so the player's normal-speed guard for passed-through DTS and TrueHD is never asked to act.
        TextButton(
            controls,
            BandControl.Tracks,
            SharedR.drawable.ic_subtitles_and_audio,
            sharedWords(SharedR.string.action_subtitles_and_audio),
        )
    }
}

// The skip icons carry no number; the step is in each button's name.

// A round disc with a bare glyph in it, drawn round it only with focus: nothing moves as focus moves.
@Composable
private fun IconButton(controls: PlayerControls, control: BandControl, icon: Int, name: String) {
    BandButton(
        controls,
        control,
        name,
        Modifier.size(controlSize()),
        liftScale = BUTTON_LIFT,
        corner = controlSize() / 2,
        look = { focused ->
            if (focused) Modifier.background(OctaveColors.surfaceControl, CircleShape) else Modifier
        },
    ) {
        Icon(icon, iconSize(), OctaveColors.playerTextPrimary)
    }
}

// A worded button: an outlined shape at rest, `s` from the transport, ending on the right safe edge, its content
// 32 px in from each edge.
@Composable
private fun TextButton(controls: PlayerControls, control: BandControl, icon: Int, label: String) {
    BandButton(
        controls,
        control,
        label,
        Modifier.padding(horizontal = BUTTON_PADDING_X),
        corner = controlSize() / 2,
        look = { Modifier.border(OUTLINE, OctaveColors.lineStrong, cornerShape(controlSize() / 2)) },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(ICON_GAP), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, iconSize(), OctaveColors.playerTextPrimary)
            OctaveText(label, OctaveType.label, color = OctaveColors.playerTextPrimary)
        }
    }
}

// A button in the band: `look` draws what it is at rest or with focus, and the ring goes round the same shape.
@Composable
private fun BandButton(
    controls: PlayerControls,
    control: BandControl,
    name: String,
    inner: Modifier = Modifier,
    liftScale: Float = 1f,
    corner: Dp = OctaveCorners.small,
    look: @Composable (focused: Boolean) -> Modifier = { Modifier },
    content: @Composable BoxScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    Box(
        Modifier
            .heightIn(min = controlSize())
            .focusRequester(controls.requesters.getValue(control))
            .focusProperties { canFocus = controls.shown == Shown.Band && !controls.failed }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) controls.focused(control)
            }
            .semantics { contentDescription = name }
            .clickable(interactionSource = null, indication = null, role = Role.Button) { controls.activate(control) }
            .focusLift(focused, liftScale)
            .focusRing(focused, colors.focusRing, corner)
            .then(look(focused))
            .then(inner),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
internal fun controlSize(): Dp = (if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeControl).tvDp

@Composable
private fun iconSize(): Dp = (if (isLargeText()) Tokens.sysLargeTextIcon else Tokens.sysSizeIcon).tvDp

// Laid out and placed, so it can take focus at once, but with no room and nothing drawn while `hidden`.
private fun Modifier.collapsed(hidden: () -> Boolean): Modifier = this
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val height = if (hidden()) 0 else placeable.height
        layout(placeable.width, height) { placeable.place(0, 0) }
    }
    .drawWithContent { if (!hidden()) drawContent() }
