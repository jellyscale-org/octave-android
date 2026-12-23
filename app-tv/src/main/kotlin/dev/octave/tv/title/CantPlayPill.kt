package dev.octave.tv.title

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.octave.tv.KeyGate
import dev.octave.tv.R
import dev.octave.tv.grid.Icon
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tokenColor
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The quiet pill in Play's place, in canvas pixels: 88 tall, the alert icon at 40 and its words at 30.
private const val PILL_HEIGHT = 88
private const val PILL_ICON = 40
private const val PILL_END = 32
private const val PILL_WORDS = 30

// The menu under the pill: 640 wide, its heading 32 and the reason 26.
private const val REASON_MENU_WIDTH = 640
private const val REASON_HEADING = 32
private const val REASON_WORDS = 26

private const val LINE_ICON = 28
private const val LINE_ICON_GAP = 12

// The pill's menu: why no version plays. Its one place for focus keeps it until Back; Up and Down scroll a reason
// longer than the screen holds.
internal class ReasonMenu(private val gate: KeyGate) {
    var open by mutableStateOf(false)
        private set
    private var moved = false
    val panel = FocusRequester()

    // Where the pill is on screen, so the menu hangs under it.
    var pill by mutableStateOf(Rect.Zero)

    var scroll = ScrollState(0)
        private set

    fun takeMove(): Boolean = moved.also { moved = false }

    fun show() {
        scroll = ScrollState(0)
        moveTo(true)
    }

    // Half of what shows at a press, so each line stays in view for one more.
    fun press(key: Key) {
        val step = scroll.viewportSize / 2f
        if (key == Key.DirectionUp) scroll.dispatchRawDelta(-step)
        if (key == Key.DirectionDown) scroll.dispatchRawDelta(step)
    }

    // Answers whether the menu was open.
    fun back(): Boolean {
        if (!open) return false
        moveTo(false)
        return true
    }

    // What shows takes focus once drawn; presses wait meanwhile.
    private fun moveTo(next: Boolean) {
        open = next
        moved = true
        gate.close()
    }
}

// Why no version plays, in Play's place and focused as Play would be.
@Composable
internal fun CantPlayPill(state: FilmPageState) {
    var focused by remember { mutableStateOf(false) }
    val words = stringResource(R.string.cant_play_here)
    Box(
        Modifier
            .liftRoom()
            .onGloballyPositioned { at -> state.why.pill = Rect(at.positionInRoot(), at.size.toSize()) }
            .focusRequester(state.playButton)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) state.focused(FilmSpot.Play)
            }
            .semantics(mergeDescendants = true) { contentDescription = words }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = state.why::show)
            .focusLift(focused, BUTTON_LIFT)
            .focusRing(focused, OctaveColors.focusRing, corner = PILL_HEIGHT.tvDp)
            .background(OctaveColors.surfaceControl, CircleShape),
    ) {
        PillFace(words, OctaveColors.textPrimary)
    }
}

@Composable
private fun PillFace(words: String, color: Color) {
    Row(
        Modifier
            .heightIn(min = scaled(PILL_HEIGHT))
            .padding(start = Tokens.sysSpaceM.tvDp, end = PILL_END.tvDp),
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(SharedR.drawable.ic_alert, scaled(PILL_ICON), color)
        OctaveText(
            words,
            OctaveType.label.copy(fontSize = (PILL_WORDS / 2f).sp, fontWeight = FontWeight.SemiBold),
            color = color,
        )
    }
}

// The menu over the page, under the pill, with the screen dimmed behind it, as More's opens.
@Composable
internal fun ReasonMenuLayer(menu: ReasonMenu, pill: FocusRequester) {
    val openGate = rememberOpenGate()
    LaunchedEffect(menu.open) {
        if (!menu.takeMove()) return@LaunchedEffect
        withFrameNanos {}
        if (menu.open) menu.panel.requestFocus() else pill.requestFocus()
        openGate()
    }
    if (!menu.open) return
    val density = LocalDensity.current.density
    var origin by remember { mutableStateOf(Offset.Zero) }
    val heading = stringResource(R.string.cant_play_here)
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        Box(
            Modifier
                .fillMaxSize()
                .background(DIM)
                .clearAndSetSemantics {},
        )
        // The pill's open face, filled in the text tone, drawn again above the dim.
        Box(
            Modifier
                .offset(x = ((menu.pill.left - origin.x) / density).dp, y = ((menu.pill.top - origin.y) / density).dp)
                .clearAndSetSemantics {}
                .background(OctaveColors.textPrimary, CircleShape),
        ) {
            PillFace(heading, tokenColor(Tokens.refColorAmbientNeutralGround))
        }
        MenuPanel(
            menu.pill,
            origin,
            REASON_MENU_WIDTH.tvDp,
            heading,
            PaddingValues(horizontal = MENU_PADDING + Tokens.sysSpaceM.tvDp, vertical = MENU_PADDING),
        ) {
            ReasonWords(menu, heading)
        }
    }
}

// The heading stays; the reason under it scrolls where the screen can't hold it all.
@Composable
private fun ColumnScope.ReasonWords(menu: ReasonMenu, heading: String) {
    Column(
        Modifier
            .weight(1f, fill = false)
            .focusRequester(menu.panel)
            .semantics(mergeDescendants = true) {}
            .focusable(),
        verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
    ) {
        OctaveText(
            heading,
            OctaveType.body.copy(fontSize = (REASON_HEADING / 2f).sp, fontWeight = FontWeight.SemiBold),
            Modifier.semantics { heading() },
        )
        Column(
            Modifier
                .weight(1f, fill = false)
                .fadesWhereHidden(menu.scroll, OctaveColors.surfaceRaised)
                .verticalScroll(menu.scroll),
            verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
        ) {
            OctaveText(
                stringResource(R.string.cant_play_here_reason),
                OctaveType.body.copy(fontSize = (REASON_WORDS / 2f).sp),
            )
            OctaveText(
                stringResource(R.string.cant_play_here_note),
                OctaveType.meta,
                color = OctaveColors.textSecondary,
            )
        }
    }
}

// Under a version's facts in Version: the alert icon, that it can't play on this TV, and why.
@Composable
internal fun CantPlayLine(words: String) {
    Row(
        Modifier.padding(top = Tokens.sysSpaceS.tvDp),
        horizontalArrangement = Arrangement.spacedBy(LINE_ICON_GAP.tvDp),
    ) {
        Icon(SharedR.drawable.ic_alert, scaled(LINE_ICON), OctaveColors.textPrimary)
        OctaveText(words, OctaveType.meta)
    }
}

// What Version says of a version that can't play on this TV.
@Composable
internal fun cantPlayWords(): String = stringResource(
    R.string.format_cant_play_version,
    stringResource(R.string.cant_play_here),
    stringResource(R.string.cant_play_here_reason),
)
