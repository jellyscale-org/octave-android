package dev.octave.tv

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusEnterExitScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR
import dev.octave.tv.grid.Icon
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tokenColor
import dev.octave.tv.ui.theme.tvDp

// The screens the rail opens, top to bottom: the regular icon at rest, the fill icon while current.
enum class Tab(@StringRes val label: Int, @DrawableRes val icon: Int, @DrawableRes val currentIcon: Int) {
    Home(SharedR.string.nav_home, SharedR.drawable.ic_home, SharedR.drawable.ic_home_fill),
    Films(SharedR.string.nav_films, SharedR.drawable.ic_film, SharedR.drawable.ic_film_fill),
    Shows(SharedR.string.nav_shows, SharedR.drawable.ic_show, SharedR.drawable.ic_show_fill),
}

// Where every screen that shows the rail starts its content, in canvas pixels: clear of the rail and its ring.
const val CONTENT_START = 120

// How far right of the content's start a lifted shape stands, in canvas pixels, for a lifted ring reaching
// `liftedReach` past it: none while the ring fits in the margin between the content's start and the safe area's edge,
// else the rest, so the lifted shape and its whole ring stay inside the safe area.
fun startRoom(liftedReach: Int): Int = (liftedReach - (CONTENT_START - Tokens.sysSpaceInsetX)).coerceAtLeast(0)

// The rail's current button, which Left from a screen's leftmost item reaches; none where no rail is shown. Named
// outright, as focus moves faster than a screen is drawn: found by position, Left from a card just brought into view
// can land on whatever the last drawn frame put beside it.
internal val LocalRailEntry = compositionLocalOf<FocusRequester?> { null }

// Left from a screen's leftmost item: to the rail where there is one, else nowhere.
internal fun FocusEnterExitScope.leaveForRail(entry: FocusRequester?) {
    if (entry == null) cancelFocusChange() else entry.requestFocus()
}

// The rail's place and its buttons, in canvas pixels: buttons sit at x 20 to x 92, inside the left safe margin.
private const val RAIL_X = 20
private const val BUTTON = 72
private const val ICON = 32
private const val BUTTONS_APART = 16

// The focused button's name: a pill this far past the lifted ring's outer edge, padded inside like a label.
private const val NAME_GAP = 16
private const val NAME_PADDING_X = 16
private const val NAME_PADDING_Y = 8

// The current button's disc, and the open account button's: the text tone at 12% and 14%.
private const val CURRENT_DISC = 0.12f
private const val OPEN_DISC = 0.14f

// The focused button's name, which the button itself gives screen readers.
internal const val RAIL_NAME_TAG = "rail-name"

class RailState {
    var hasFocus by mutableStateOf(false)
    val tabs = Tab.entries.associateWith { FocusRequester() }
    val account = FocusRequester()
    private val buttons = Tab.entries.map(tabs::getValue) + account

    // The button with focus, by its place down the rail, tabs first; -1 while the rail has none.
    private var focused = -1

    // Whether focus is being put on a chosen button, which entering the rail must not move to the current one.
    var aiming = false
        private set

    // A tab's button, or with none the account button, which Settings is opened from.
    fun focus(tab: Tab?) {
        aimAt(if (tab == null) account else tabs.getValue(tab))
    }

    // Whether focus is on this tab's button.
    fun isOn(tab: Tab): Boolean = focused == tab.ordinal

    internal fun focused(button: Int, isFocused: Boolean) {
        if (isFocused) focused = button
        if (!isFocused && focused == button) focused = -1
    }

    // Up and Down along the rail; at an end the press does nothing.
    internal fun step(by: Int) {
        if (focused < 0) return
        buttons.getOrNull(focused + by)?.let(::aimAt)
    }

    private fun aimAt(requester: FocusRequester) {
        aiming = true
        requester.requestFocus()
        aiming = false
    }
}

// The TV's navigation, down the left edge and vertically centered. `current` is the tab shown, none in Settings.
// Left from a screen's leftmost item enters it on the current button; nothing else enters it by position. Up and Down
// move along it, Right goes back to the screen (`onRight`), and Left stays.
@Composable
fun Rail(
    state: RailState,
    current: Tab?,
    accountOpen: Boolean,
    onSelect: (Tab) -> Unit,
    onAccount: () -> Unit,
    onRight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxHeight()
            .padding(start = RAIL_X.tvDp)
            .onFocusChanged { state.hasFocus = it.hasFocus }
            .focusProperties {
                onEnter = {
                    if (!state.aiming) {
                        // Up or Down from a screen's first or last line lands nowhere, never on the rail beside it.
                        val fromScreen = requestedFocusDirection != FocusDirection.Left &&
                            requestedFocusDirection != FocusDirection.Enter
                        if (fromScreen) cancelFocusChange() else state.focus(current)
                    }
                }
            }
            .focusGroup()
            .onPreviewKeyEvent { railKey(state, it, onRight) },
        verticalArrangement = Arrangement.spacedBy(BUTTONS_APART.tvDp, Alignment.CenterVertically),
    ) {
        Tab.entries.forEachIndexed { index, tab ->
            RailButton(
                name = stringResource(tab.label),
                icon = if (tab == current) tab.currentIcon else tab.icon,
                current = tab == current,
                requester = state.tabs.getValue(tab),
                onFocus = { state.focused(index, it) },
                onClick = { onSelect(tab) },
            )
        }
        RailButton(
            name = stringResource(SharedR.string.nav_account),
            icon = SharedR.drawable.ic_account,
            current = false,
            open = accountOpen,
            requester = state.account,
            onFocus = { state.focused(Tab.entries.size, it) },
            onClick = onAccount,
        )
    }
}

// The rail keeps every direction pressed on it, so focus never leaves it for whatever lies nearest.
private fun railKey(state: RailState, event: KeyEvent, onRight: () -> Unit): Boolean {
    val step = when (event.key) {
        Key.DirectionUp -> -1
        Key.DirectionDown -> 1
        Key.DirectionLeft, Key.DirectionRight -> 0
        else -> return false
    }
    if (event.type != KeyEventType.KeyDown) return true
    if (event.key == Key.DirectionRight) {
        onRight()
        return true
    }
    if (step != 0) state.step(step)
    return true
}

// A round icon button: the regular icon in secondary text at rest; current, the fill icon in primary text on a disc;
// focused, the ring and the lift, with its name in a pill to its right.
@Composable
private fun RailButton(
    name: String,
    @DrawableRes icon: Int,
    current: Boolean,
    requester: FocusRequester,
    onFocus: (Boolean) -> Unit,
    onClick: () -> Unit,
    open: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    val size = BUTTON.tvDp
    val disc = when {
        open -> colors.textPrimary.copy(alpha = OPEN_DISC)
        current -> colors.textPrimary.copy(alpha = CURRENT_DISC)
        else -> Color.Transparent
    }
    Box(Modifier.size(size), contentAlignment = Alignment.CenterStart) {
        Box(
            Modifier
                .size(size)
                .focusRequester(requester)
                .onFocusChanged {
                    focused = it.isFocused
                    onFocus(it.isFocused)
                }
                .semantics {
                    contentDescription = name
                    selected = current
                }
                .clickable(interactionSource = null, indication = null, onClick = onClick)
                .focusLift(focused, BUTTON_LIFT)
                .focusRing(focused, colors.focusRing, corner = size / 2)
                .background(disc, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            val iconColor = when {
                open || current -> colors.textPrimary
                else -> colors.textSecondary
            }
            Icon(icon, ICON.tvDp, iconColor)
        }
        // The account menu opens beside its button, which takes no name while the menu is open.
        NamePill(name, focused && !open)
    }
}

// Lies over the screen's left edge while it shows; it moves nothing, and nothing moves for it. It fades in with the
// focus duration, which reduced motion makes instant.
@Composable
private fun NamePill(name: String, shown: Boolean) {
    val opacity by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = tween(OctaveTokens.sysMotionDurationFocus),
        label = "rail name",
    )
    if (opacity == 0f) return
    val start = BUTTON + liftedRingReach(BUTTON, BUTTON_LIFT) + NAME_GAP
    Box(
        Modifier
            .wrapContentSize(Alignment.CenterStart, unbounded = true)
            .offset(x = start.tvDp)
            .alpha(opacity)
            .clearAndSetSemantics { testTag = RAIL_NAME_TAG }
            .background(tokenColor(Tokens.sysColorSurfaceRaised), CircleShape)
            .padding(horizontal = NAME_PADDING_X.tvDp, vertical = NAME_PADDING_Y.tvDp),
    ) {
        OctaveText(name, OctaveType.label, color = OctaveColors.textPrimary)
    }
}
