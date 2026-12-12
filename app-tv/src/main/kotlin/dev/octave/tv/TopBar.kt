package dev.octave.tv

import android.view.KeyEvent as AndroidKeyEvent
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR
import dev.octave.tv.grid.Icon
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp

enum class Tab(@StringRes val label: Int) {
    Home(SharedR.string.nav_home),
    Films(SharedR.string.nav_films),
    Shows(SharedR.string.nav_shows),
    Search(SharedR.string.nav_search),
}

class TopBarState {
    var hasFocus by mutableStateOf(false)
    val tabs = Tab.entries.associateWith { FocusRequester() }
    val account = FocusRequester()

    // Whether focus is being put on a chosen stop, which entering the bar must not move to the current tab.
    var aiming = false
        private set

    // A tab, or with none the account button, which Settings is opened from.
    fun focus(tab: Tab?) {
        val requester = if (tab == null) account else tabs.getValue(tab)
        aiming = true
        requester.requestFocus()
        aiming = false
    }
}

// Android's touch target, which the system reports a smaller control as.
private val MIN_TARGET = 48.dp

// A tab's focus room: a control tall, and `s` wider than its words each side, so the first tab's words start on the
// left safe edge and the words are `l` apart.
private val TAB_PADDING_X = Tokens.sysSpaceS.tvDp
private val TABS_APART = Tokens.sysSpaceL.tvDp - TAB_PADDING_X * 2

// How far the current tab's bar sits above the room's foot, so it sits just under the words as the frames draw it.
private const val INDICATOR_ABOVE_FOOT = 9

// `current` is the tab shown, none in Settings. `onDown` moves focus down from the bar, where the screen has somewhere
// for it. `accountInitial`
// is the account's initial, or none for an account the server doesn't name.
@Composable
fun TopBar(
    state: TopBarState,
    current: Tab?,
    accountInitial: String?,
    onSelect: (Tab) -> Unit,
    onAccount: () -> Unit,
    onDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val large = isLargeText()
    val room = if (large) Tokens.sysLargeTextControl else Tokens.sysSizeControl
    val avatarCanvas = if (large) Tokens.sysLargeTextAvatar else Tokens.sysSizeAvatar
    val avatar = avatarCanvas.tvDp
    Row(
        modifier
            .fillMaxWidth()
            .padding(
                start = Tokens.sysSpaceInsetX.tvDp - TAB_PADDING_X,
                top = accountTopRoom(avatarCanvas),
                end = Tokens.sysSpaceInsetX.tvDp + accountEndRoom(avatarCanvas).tvDp,
            )
            .heightIn(min = room.tvDp)
            .onFocusChanged { state.hasFocus = it.hasFocus }
            .focusProperties {
                // Coming up lands on the current tab (in Settings, the account button), not on whatever is nearest.
                onEnter = { if (!state.aiming) state.focus(current) }
            }
            .focusGroup()
            // Down goes where the screen says, or nowhere: a screen lying under the bar, as Home does, is not below
            // it for a search by position.
            .onPreviewKeyEvent {
                if (it.nativeKeyEvent.keyCode != AndroidKeyEvent.KEYCODE_DPAD_DOWN) return@onPreviewKeyEvent false
                if (it.type == KeyEventType.KeyDown) onDown()
                true
            },
        horizontalArrangement = Arrangement.spacedBy(TABS_APART),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // No wordmark: the bar starts with the Home tab at the left safe edge.
        Tab.entries.forEach { tab ->
            TopBarTab(
                label = stringResource(tab.label),
                current = tab == current,
                modifier = Modifier.focusRequester(state.tabs.getValue(tab)),
                onClick = { onSelect(tab) },
            )
        }
        Spacer(Modifier.weight(1f))
        AccountButton(avatar, accountInitial, Modifier.focusRequester(state.account), onAccount)
    }
}

// A tab: secondary words at rest, primary with a rose bar along its foot when current, and the ring when focused.
@Composable
private fun TopBarTab(label: String, current: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    val color = if (current) colors.tabTextSelected else colors.tabTextRest
    val room = if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeControl
    Box(
        modifier
            .heightIn(min = room.tvDp)
            // Never narrower than a touch target, so its ring is where its reported bounds say.
            .widthIn(min = MIN_TARGET)
            .onFocusChanged { focused = it.isFocused }
            .semantics { selected = current }
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .focusRing(focused, colors.focusRing)
            .drawBehind {
                if (!current) return@drawBehind
                // Just under the words, inside the room, clear of the ring's gap.
                val bar = Tokens.sysFocusRingWidth.tvDp.toPx()
                val inset = TAB_PADDING_X.toPx()
                drawRoundRect(
                    colors.tabIndicator,
                    Offset(inset, size.height - INDICATOR_ABOVE_FOOT.tvDp.toPx() - bar),
                    Size(size.width - 2 * inset, bar),
                    CornerRadius(bar / 2),
                )
            }
            .padding(horizontal = TAB_PADDING_X),
        contentAlignment = Alignment.Center,
    ) {
        OctaveText(label, OctaveType.label, color = color)
    }
}

// The avatar's target is at least the minimum, centred on the avatar's slot, so it overflows that slot by
// half the difference each side. The bar's top takes the lifted ring's reach past the target's top, and its
// end the reach plus that overflow, so the lifted avatar and its whole ring stay inside the safe area.
private fun avatarOverflow(avatarCanvas: Int) = (maxOf(avatarCanvas, Tokens.sysSizeTargetMin) - avatarCanvas) / 2

private fun accountEndRoom(avatarCanvas: Int) =
    liftedRingReach(avatarCanvas, BUTTON_LIFT) + avatarOverflow(avatarCanvas)

@Composable
internal fun accountTopRoom(): Dp {
    val avatarCanvas = if (isLargeText()) Tokens.sysLargeTextAvatar else Tokens.sysSizeAvatar
    return (liftedRingReach(avatarCanvas, BUTTON_LIFT) - avatarOverflow(avatarCanvas)).tvDp
}

private fun accountTopRoom(avatarCanvas: Int): Dp =
    (liftedRingReach(avatarCanvas, BUTTON_LIFT) - avatarOverflow(avatarCanvas)).tvDp

// The avatar is drawn at its own size inside a larger target, which reaches into the margin.
// shortcut: Select opens Settings, the account menu's one entry the TV can offer yet; the menu (profile-menu.md) comes
// with Who's watching?, which needs signing in.
@Composable
private fun AccountButton(avatar: Dp, initial: String?, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val target = max(avatar, Tokens.sysSizeTargetMin.tvDp)
    val label = stringResource(SharedR.string.nav_account)
    Box(
        modifier
            .width(avatar)
            .height(avatar)
            .requiredSize(target)
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = label }
            .clickable(interactionSource = null, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(avatar)
                .focusLift(focused, BUTTON_LIFT)
                .focusRing(focused, OctaveColors.focusRing, corner = avatar / 2)
                .background(OctaveColors.surfaceControl, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            AccountMark(initial)
        }
    }
}

// The account's initial; an account with no name shows the account icon, as Octave Web does.
@Composable
private fun AccountMark(initial: String?) {
    if (initial == null) {
        val size = (if (isLargeText()) Tokens.sysLargeTextIcon else Tokens.sysSizeIcon).tvDp
        Icon(SharedR.drawable.ic_account, size, OctaveColors.textPrimary)
        return
    }
    OctaveText(initial, OctaveType.cardTitle)
}
