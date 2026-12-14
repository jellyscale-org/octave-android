package dev.octave.tv.title

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import dev.octave.tv.grid.Icon
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val DIRECTIONS = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)

private val BUTTON_PADDING_X = 28.tvDp
private val OUTLINE = 2.tvDp
private val ICON_GAP = 14.tvDp
private const val ICON_SIZE = 32

// The rail as a title page shows it: drawn over the page and under what opens on it, keeping its own presses, and
// entered by Left from the page's leftmost item.
internal class PageRail(val hasFocus: () -> Boolean, val enter: () -> Unit, val draw: @Composable () -> Unit)

// A film's or show's page, over the whole screen. Directions move focus only as the page's rules say, never to
// whatever lies nearest. Presses wait until focus is taken: the opening focus, or where it was when the page shows
// again after the player. `onRetry` and `onBack` serve a page's message.
@Composable
internal fun TitlePage(state: TitlePageState, onRetry: () -> Unit, onBack: () -> Unit, rail: PageRail) {
    val openGate = rememberOpenGate()
    LaunchedEffect(state) {
        state.focusLast()
        withFrameNanos {}
        openGate()
    }
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { !rail.hasFocus() && (state.key(it) || pageDirection(state, it, rail)) },
    ) {
        when (state) {
            is FilmPageState -> TitleColored(TitleSubject(state.page.film.title, state.page.art)) {
                FilmPage(state, rail.draw)
            }
            // An episode's page opens inside its show's, in its show's color.
            is ShowPageState -> TitleColored(TitleSubject(state.page.show.title, state.page.art)) {
                ShowPage(state, rail.draw)
            }
            is LoadingPage -> {
                LoadingTitle(state)
                rail.draw()
            }
            // A page that couldn't load is a whole-screen error: the rail is hidden, and Back does what OK does.
            is MessagePage -> MessageTitle(state, onRetry, onBack)
        }
    }
}

// A direction stays on the page, but Left from its leftmost item, which goes to the rail.
private fun pageDirection(state: TitlePageState, event: KeyEvent, rail: PageRail): Boolean {
    if (!event.isDirectionPress()) return false
    if (!state.press(event.key)) rail.enter()
    return true
}

private fun KeyEvent.isDirectionPress(): Boolean = type == KeyEventType.KeyDown && key in DIRECTIONS

// A button on a title's page: the primary is tinted, rose words and border on the rose tint; `filled` ones sit on the
// control tone; the others are outlined in the strong line colour. Focus is the ring, outside the button.
@Composable
internal fun PageButton(
    label: String,
    requester: FocusRequester,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    filled: Boolean = false,
    spoken: String = label,
    // An icon before the words, such as Play's.
    leadingIcon: Int? = null,
    // An icon after the words, such as the chevron of a button that opens a list.
    trailingIcon: Int? = null,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val height = if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeControl
    val colors = OctaveColors
    val shape = cornerShape(OctaveCorners.small)
    val words = if (primary) colors.textAccent else colors.textPrimary
    val look = buttonLook(primary, filled)
    Box(
        modifier
            .heightIn(min = height.tvDp)
            .widthIn(min = height.tvDp)
            .focusRequester(requester)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .semantics { contentDescription = spoken }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .focusRing(focused, colors.focusRing)
            .background(look.fill, shape)
            .border(OUTLINE, look.outline, shape)
            .padding(horizontal = BUTTON_PADDING_X),
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(ICON_GAP), verticalAlignment = Alignment.CenterVertically) {
            leadingIcon?.let { Icon(it, scaled(ICON_SIZE), words) }
            OctaveText(label, OctaveType.label.copy(fontFeatureSettings = "ss05, tnum"), color = words)
            trailingIcon?.let { Icon(it, scaled(ICON_SIZE), words) }
        }
    }
}

private class ButtonLook(val fill: Color, val outline: Color)

@Composable
private fun buttonLook(primary: Boolean, filled: Boolean): ButtonLook {
    val colors = OctaveColors
    if (primary) return ButtonLook(colors.accentTint, colors.accentMark)
    if (filled) return ButtonLook(colors.surfaceControl, Color.Transparent)
    return ButtonLook(Color.Transparent, colors.lineStrong)
}

// The size, in canvas pixels, that grows with the device's text size.
@Composable
internal fun scaled(pixels: Int): Dp = (pixels * LocalDensity.current.fontScale).toInt().tvDp
