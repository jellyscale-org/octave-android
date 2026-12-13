package dev.octave.tv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import dev.octave.tv.grid.Icon
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The band's stack, measured from type: the scrim's solid top to the title's cap line, the title's baseline to the
// line under it, that line to the timeline's track, the track to its times, and the times to the buttons.
private val BAND_TOP = Tokens.sysSpaceL.tvDp
private val STATUS_GAP = Tokens.sysSpaceS.tvDp
private val BUTTONS_GAP = Tokens.sysSpaceM.tvDp

// Above the words the scrim fades to clear over this height, about where the frames draw it clear.
private val SCRIM_FADE = 240.tvDp

// Subtitles and audio stands apart from the transport by `l`.
private val TRANSPORT_APART = Tokens.sysSpaceL.tvDp

// The focused button's name sits this far under it, as the frames draw it.
private val NAME_GAP = 20.tvDp

// The title is Geist SemiBold at 48 on the TV; the tokens carry no role that size.
private val TITLE_STYLE = OctaveType.subheading.copy(fontSize = 24.sp, fontWeight = FontWeight.SemiBold)

// The bar along the foot of the screen, on a scrim of the title's ground that is solid under the words and fades to
// clear above them: the title, a line saying what is happening, the timeline, then the icon buttons. It is always
// composed, so that a key can focus a control in the same step as the bar appears; hidden, it draws nothing and
// nothing in it can take focus. With only the timeline asked for, the buttons take no room.
@Composable
internal fun BoxScope.Band(title: String, controls: PlayerControls, waiting: Boolean) {
    val shown = controls.shown
    val visible = (shown != Shown.Nothing || waiting) && !controls.failed
    val colors = OctaveColors
    // The right edge takes the lifted ring's reach, so the timeline's ring stays inside the safe area there. At the
    // foot, the focused button's name and its gap reach further than any ring.
    val ringRoom = liftedRingReach(if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeControl, BUTTON_LIFT).tvDp
    Column(
        Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .drawWithContent { if (visible) drawContent() }
            .then(if (visible) Modifier else Modifier.clearAndSetSemantics {})
            .fadeAbove(colors.playerBand)
            .background(colors.playerBand)
            .padding(
                start = Tokens.sysSpaceInsetX.tvDp,
                end = Tokens.sysSpaceInsetX.tvDp + ringRoom,
                bottom = Tokens.sysSpaceInsetY.tvDp,
            ),
    ) {
        TitleLines(title, statusLine(controls, waiting))
        Timeline(controls)
        BandButtons(controls, Modifier.collapsed { controls.shown != Shown.Band && controls.shown != Shown.Tracks })
    }
}

// The scrim's fade, from the solid ground at the top edge to clear `SCRIM_FADE` above it.
private fun Modifier.fadeAbove(ground: Color): Modifier = drawBehind {
    val fade = SCRIM_FADE.toPx()
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, ground), startY = -fade, endY = 0f),
        topLeft = Offset(0f, -fade),
        size = Size(size.width, fade),
    )
}

// The title, and under it what is happening, if anything: a wait, or where the film resumed. Its cap line is `l`
// under the scrim's solid top, and the line under it `s` under the title's baseline.
@Composable
private fun TitleLines(title: String, status: String?) {
    Column {
        OctaveText(
            title,
            TITLE_STYLE,
            Modifier.capLineBelow(BAND_TOP, TITLE_STYLE),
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

// Back and Forward by the skip step, and Pause or Play; then, set apart, Subtitles and audio. Icons only: each
// button's name is its accessible name, and shows under it while it has focus.
@Composable
private fun BandButtons(controls: PlayerControls, modifier: Modifier) {
    val step = (controls.skipMs() / 1000).toInt()
    val playing = !controls.paused
    // The rooms start their lifted ring's reach inside the left safe edge, so the first room's lifted shape and whole
    // ring stay inside it: each room a control wide, `xs` apart.
    Row(
        modifier
            .padding(top = BUTTONS_GAP)
            .offset(x = liftedRingReach(controlSize(), BUTTON_LIFT).tvDp),
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceXs.tvDp),
    ) {
        IconButton(
            controls,
            BandControl.SkipBack,
            SharedR.drawable.ic_skip_back,
            sharedWords(SharedR.string.action_skip_back, "count" to step),
            nameFromStart = true,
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
        // shortcut: Next episode, Quality and How it plays join the row once Octave can do them; speed and the
        // sleep timer are left out by design, so the player's normal-speed guard for passed-through DTS and TrueHD
        // is never asked to act.
        Spacer(Modifier.width(TRANSPORT_APART - Tokens.sysSpaceXs.tvDp))
        IconButton(
            controls,
            BandControl.Tracks,
            SharedR.drawable.ic_subtitles_and_audio,
            sharedWords(SharedR.string.action_subtitles_and_audio),
        )
    }
}

// The skip icons carry no number; the step is in each button's name.

// A round button with a bare glyph, and its name under it while it has focus. Focus brings a disc of the control
// tone, the ring and the lift; nothing else moves. `nameFromStart` starts the name at the button's left edge rather
// than centering it, so the first button's name stays inside the safe area.
@Composable
private fun IconButton(
    controls: PlayerControls,
    control: BandControl,
    icon: Int,
    name: String,
    nameFromStart: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    val size = controlSize()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(size)
                .focusRequester(controls.requesters.getValue(control))
                .focusProperties { canFocus = controls.shown == Shown.Band && !controls.failed }
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) controls.focused(control)
                }
                .semantics { contentDescription = name }
                .clickable(interactionSource = null, indication = null, role = Role.Button) { controls.activate(control) }
                .focusLift(focused, BUTTON_LIFT)
                .focusRing(focused, colors.focusRing, size / 2)
                .then(if (focused) Modifier.background(colors.surfaceControl, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, iconSize(), colors.playerTextPrimary)
        }
        ButtonName(name, focused, if (nameFromStart) size / 2 else null)
    }
}

// A button's name under it, in a room every button keeps so nothing moves as focus moves; drawn only with focus.
// It takes no width, so a long name never pushes the buttons apart. Centered under the button, or starting
// `fromCenter` left of the button's center. The button already carries the name, so a screen reader skips this.
@Composable
private fun ButtonName(name: String, focused: Boolean, fromCenter: Dp?) {
    OctaveText(
        name,
        OctaveType.label,
        Modifier
            .layout { measurable, _ ->
                val placeable = measurable.measure(Constraints())
                val gap = NAME_GAP.roundToPx()
                val left = fromCenter?.roundToPx() ?: (placeable.width / 2)
                layout(0, gap + placeable.height) { placeable.place(-left, gap) }
            }
            .then(if (focused) Modifier.semantics { hideFromAccessibility() } else Modifier.clearAndSetSemantics {})
            .drawWithContent { if (focused) drawContent() },
        color = OctaveColors.playerTextPrimary,
        maxLines = 1,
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
