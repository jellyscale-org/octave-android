package dev.octave.tv.player

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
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
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.isScreenReaderOn
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The band's stack, measured from type: the scrim's solid top to the title's cap line, the title's baseline to the
// line under it, that line to the timeline's track, the track to its times, and the times to the buttons.
internal val BAND_TOP = Tokens.sysSpaceL.tvDp
private val STATUS_GAP = Tokens.sysSpaceS.tvDp
private val BUTTONS_GAP = Tokens.sysSpaceM.tvDp

// Above the words the scrim fades to clear over this height, about where the frames draw it clear.
private val SCRIM_FADE = 240.tvDp

// Subtitles and audio stands apart from the transport by `l`.
private val TRANSPORT_APART = Tokens.sysSpaceL.tvDp

// The focused button's name sits this far under it, as the frames draw it.
private val NAME_GAP = 20.tvDp

// The bar's buttons and icons keep their size at every text size, as the large-text boards draw them; only the names
// under them grow.
private val BUTTON = Tokens.sysSizeControl.tvDp
private val ICON = Tokens.sysSizeIcon.tvDp

// The title is Geist SemiBold at 48 on the TV; the tokens carry no role that size.
private val TITLE_STYLE = OctaveType.subheading.copy(fontSize = 24.sp, fontWeight = FontWeight.SemiBold)

// The bar is drawn, with its buttons or without, or the chapters in its place.
internal val PlayerControls.barShows: Boolean
    get() = (shown == Shown.Timeline || shown == Shown.Band || shown == Shown.Chapters) && !failed

// The bar's scrim, of the title's ground: solid under the bar's words, and fading to clear above them. It is drawn under
// the loader, which it would dim.
@Composable
internal fun BoxScope.BandScrim(controls: PlayerControls, lift: SubtitleLift) {
    val ground = OctaveColors.playerBand
    Spacer(
        Modifier.matchParentSize().drawBehind {
            if (!controls.barShows) return@drawBehind
            val top = lift.groundTop ?: return@drawBehind
            translate(top = top) { drawFadeAbove(ground) }
            drawRect(ground, topLeft = Offset(0f, top))
        },
    )
}

// The bar along the foot of the screen, on its scrim: the title, a line saying what is happening, the timeline, then
// the icon buttons. It is always composed, so that a key can focus a control in the same step as the bar appears;
// hidden, it draws nothing and nothing in it can take focus. With only the timeline asked for, the buttons take no
// room. A wait never shows it: the O does. Under Subtitles and audio it keeps its place, to take focus back on Back,
// but draws nothing, and nor does its scrim; under the chapters its scrim stays.
@Composable
internal fun BoxScope.Band(title: String, controls: PlayerControls, lift: SubtitleLift) {
    val visible = controls.barShows && !controls.chaptersOpen
    // The right edge takes the lifted ring's reach, so the timeline's ring stays inside the safe area there. At the
    // foot, the focused button's name and its gap reach further than any ring.
    val ringRoom = liftedRingReach(Tokens.sysSizeControl, BUTTON_LIFT).tvDp
    Column(
        Modifier
            .align(Alignment.BottomStart)
            .fillMaxWidth()
            .onGloballyPositioned { lift.barTop = it.positionInRoot().y }
            .drawWithContent { if (visible) drawContent() }
            .then(if (visible) Modifier else Modifier.clearAndSetSemantics {})
            .padding(
                start = Tokens.sysSpaceInsetX.tvDp,
                end = Tokens.sysSpaceInsetX.tvDp + ringRoom,
                bottom = Tokens.sysSpaceInsetY.tvDp,
            ),
    ) {
        TitleLines(title, statusLine(controls), Modifier.alpha(titleAlpha(controls.bubbleShows)))
        Timeline(controls, onBubbleTop = { lift.bubbleTop = it })
        BandButtons(
            controls,
            endRoom = ringRoom,
            Modifier.collapsed { controls.shown == Shown.Nothing || controls.shown == Shown.Timeline },
        )
    }
}

// The title fades out while a held key's bubble shows, so the bubble never covers it, and back in once it goes.
private const val TITLE_FADE_MS = 150

// The scrim's fade, from the solid ground at the top edge to clear `SCRIM_FADE` above it.
internal fun Modifier.fadeAbove(ground: Color): Modifier = drawBehind { drawFadeAbove(ground) }

private fun DrawScope.drawFadeAbove(ground: Color) {
    val fade = SCRIM_FADE.toPx()
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, ground), startY = -fade, endY = 0f),
        topLeft = Offset(0f, -fade),
        size = Size(size.width, fade),
    )
}

// The title, and under it where the film resumed, until the bar hides. Its cap line is `l` under the scrim's solid top,
// and the line under it `s` under the title's baseline.
@Composable
private fun TitleLines(title: String, status: String?, modifier: Modifier) {
    Column(modifier) {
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
private fun titleAlpha(bubbleShows: Boolean): Float {
    val fade = if (isReducedMotion()) 0 else TITLE_FADE_MS
    val alpha by animateFloatAsState(if (bubbleShows) 0f else 1f, tween(fade), label = "title under the bubble")
    return alpha
}

@Composable
private fun statusLine(controls: PlayerControls): String? {
    val resumed = controls.resumedAt ?: return null
    return sharedWords(SharedR.string.player_resumed_at, "time" to clockOf(resumed))
}

// Back and Forward by the skip step, and Pause or Play; then, set apart, Subtitles and audio. Icons only: each
// button's name is its accessible name, and shows under it while it has focus. `endRoom` is how far the right safe
// edge sits past the bar's own end.
@Composable
private fun BandButtons(controls: PlayerControls, endRoom: Dp, modifier: Modifier) {
    val reader = isScreenReaderOn()
    val step = (controls.skipMs() / 1000).toInt()
    val playing = !controls.showsPlay
    // Quality joins the row once the server offers qualities; speed and the sleep timer are left out by design, so the
    // player's normal-speed guard for passed-through DTS and TrueHD is never asked to act.
    val buttons = buildList {
        add(BarButton(BandControl.StartOver, SharedR.drawable.ic_start_over, sharedWords(SharedR.string.action_start_over)))
        if (reader) {
            add(BarButton(BandControl.SkipBack, SharedR.drawable.ic_skip_back, sharedWords(SharedR.string.action_skip_back, "count" to step)))
        }
        add(
            BarButton(
                BandControl.PlayPause,
                if (playing) SharedR.drawable.ic_pause else SharedR.drawable.ic_play,
                sharedWords(if (playing) SharedR.string.action_pause else SharedR.string.action_play),
            ),
        )
        if (reader) {
            add(
                BarButton(
                    BandControl.SkipForward,
                    SharedR.drawable.ic_skip_forward,
                    sharedWords(SharedR.string.action_skip_forward, "count" to step),
                ),
            )
        }
        add(BarButton(BandControl.Tracks, SharedR.drawable.ic_subtitles_and_audio, sharedWords(SharedR.string.action_subtitles_and_audio)))
        if (controls.hasChapters) {
            add(BarButton(BandControl.Chapters, SharedR.drawable.ic_chapters, sharedWords(SharedR.string.heading_chapters)))
        }
        if (controls.next.hasNext) {
            add(BarButton(BandControl.NextEpisode, SharedR.drawable.ic_next_episode, sharedWords(SharedR.string.action_next_episode)))
        }
        add(BarButton(BandControl.Info, SharedR.drawable.ic_info, sharedWords(SharedR.string.action_how_it_plays)))
    }
    val transportCount = if (reader) READER_TRANSPORT_COUNT else COMPACT_TRANSPORT_COUNT
    var focused by remember { mutableStateOf<BandControl?>(null) }
    val named = buttons.firstOrNull { it.control == focused }?.name
    Layout(
        content = {
            buttons.forEach { button ->
                key(button.control) {
                    IconButton(controls, button) { isFocused ->
                        if (isFocused) focused = button.control
                        if (!isFocused && focused == button.control) focused = null
                    }
                }
            }
            // With no button focused the first name is measured, though never placed, so the room holds.
            ButtonName(named ?: buttons.first().name, shown = named != null)
        },
        modifier = modifier.padding(top = BUTTONS_GAP),
    ) { measurables, constraints ->
        val placeables = measurables.dropLast(1).map { it.measure(Constraints()) }
        val name = measurables.last().measure(Constraints())
        val lefts = buttonLefts(placeables.map { it.width }, liftedRingReach(BUTTON, BUTTON_LIFT).tvDp.roundToPx(), transportCount)
        val gap = NAME_GAP.roundToPx()
        val height = BUTTON.roundToPx() + gap + name.height
        layout(constraints.maxWidth, height) {
            placeables.zip(lefts).forEach { (placeable, left) -> placeable.place(left, 0) }
            val at = buttons.indexOfFirst { it.control == focused }.takeIf { it >= 0 } ?: return@layout
            val center = lefts[at] + placeables[at].width / 2
            val rightEdge = constraints.maxWidth + endRoom.roundToPx()
            name.place(nameLeft(center, name.width, rightEdge), BUTTON.roundToPx() + gap)
        }
    }
}

private class BarButton(val control: BandControl, val icon: Int, val name: String)

// Transport buttons before the secondary group set apart by `l`: Start over + skips + Pause/Play with a screen reader,
// Start over + Pause/Play without.
private const val READER_TRANSPORT_COUNT = 4
private const val COMPACT_TRANSPORT_COUNT = 2

// Each button's left edge: the first its lifted ring's reach inside the left safe edge, so its lifted shape and
// whole ring stay inside it; then `xs` apart, with the secondary buttons `l` from the transport.
private fun Density.buttonLefts(widths: List<Int>, start: Int, transportCount: Int): List<Int> {
    val apart = Tokens.sysSpaceXs.tvDp.roundToPx()
    val setApart = TRANSPORT_APART.roundToPx()
    return widths.runningFold(start) { left, width -> left + width + apart }
        .dropLast(1)
        .mapIndexed { index, left -> if (index >= transportCount) left + setApart - apart else left }
}

// A name centered on `center`, moved inward only as far as it must to stay between the safe edges, 0 and `rightEdge`.
private fun nameLeft(center: Int, width: Int, rightEdge: Int): Int =
    (center - width / 2).coerceAtMost(rightEdge - width).coerceAtLeast(0)

// The skip icons carry no number; the step is in each button's name.

// A round button with a bare glyph. Focus brings a disc of the control tone, the ring and the lift; nothing else
// moves.
@Composable
private fun IconButton(controls: PlayerControls, button: BarButton, onFocus: (Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    Box(
        Modifier
            .size(BUTTON)
            .focusRequester(controls.requesters.getValue(button.control))
            .focusProperties { canFocus = controls.shown == Shown.Band && !controls.failed }
            .onFocusChanged {
                focused = it.isFocused
                onFocus(it.isFocused)
                if (it.isFocused) controls.focused(button.control)
            }
            .semantics { contentDescription = button.name }
            .clickable(interactionSource = null, indication = null, role = Role.Button) { controls.activate(button.control) }
            .focusLift(focused, BUTTON_LIFT)
            .focusRing(focused, colors.focusRing, BUTTON / 2)
            .then(if (focused) Modifier.background(colors.surfaceControl, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Icon(button.icon, ICON, colors.playerTextPrimary)
    }
}

// The focused button's name, in a room the row always keeps, so nothing moves as focus arrives. The button already
// carries the name, so a screen reader skips this.
@Composable
private fun ButtonName(name: String, shown: Boolean) {
    OctaveText(
        name,
        OctaveType.label,
        if (shown) Modifier.semantics { hideFromAccessibility() } else Modifier.clearAndSetSemantics {},
        color = OctaveColors.playerTextPrimary,
        maxLines = 1,
    )
}

@Composable
internal fun controlSize(): Dp = (if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeControl).tvDp


// Laid out and placed, so it can take focus at once, but with no room and nothing drawn while `hidden`.
private fun Modifier.collapsed(hidden: () -> Boolean): Modifier = this
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val height = if (hidden()) 0 else placeable.height
        layout(placeable.width, height) { placeable.place(0, 0) }
    }
    .drawWithContent { if (!hidden()) drawContent() }
