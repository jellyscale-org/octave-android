package dev.octave.tv

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusEnterExitScope
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR
import dev.octave.tv.accounts.ProfileDisc
import dev.octave.tv.grid.Icon
import dev.octave.tv.title.DIM
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tokenColor
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt

// The screens the side menu opens that hold titles, top to bottom: the regular icon at rest, the fill icon while
// current.
enum class Tab(@StringRes val label: Int, @DrawableRes val icon: Int, @DrawableRes val currentIcon: Int) {
    Home(SharedR.string.nav_home, SharedR.drawable.ic_home, SharedR.drawable.ic_home_fill),
    Films(SharedR.string.nav_films, SharedR.drawable.ic_film, SharedR.drawable.ic_film_fill),
    Shows(SharedR.string.nav_shows, SharedR.drawable.ic_show, SharedR.drawable.ic_show_fill),
}

// The profile in use as the menu's top row shows it; with no `id` where it has no name of its own, so its account's
// label stands beside the plain icon instead of a disc.
internal data class RailProfile(val name: String, val id: String?)

// The side menu's rows, top to bottom: the profile in the top slot, Search above the screens, Settings at the foot.
enum class MenuRow { Account, Search, Home, Films, Shows, Settings }

val Tab.row: MenuRow
    get() = when (this) {
        Tab.Home -> MenuRow.Home
        Tab.Films -> MenuRow.Films
        Tab.Shows -> MenuRow.Shows
    }

// Where every screen that shows the menu starts its content, in canvas pixels: clear of the closed menu and its ring.
const val CONTENT_START = 120

// How far right of the content's start a lifted shape stands, in canvas pixels, for a lifted ring reaching
// `liftedReach` past it: none while the ring fits in the margin between the content's start and the safe area's edge,
// else the rest, so the lifted shape and its whole ring stay inside the safe area.
fun startRoom(liftedReach: Int): Int = (liftedReach - (CONTENT_START - Tokens.sysSpaceInsetX)).coerceAtLeast(0)

// The menu's current row, which Left from a screen's leftmost item reaches; none where no menu is shown. Named
// outright, as focus moves faster than a screen is drawn: found by position, Left from a card just brought into view
// can land on whatever the last drawn frame put beside it.
internal val LocalRailEntry = compositionLocalOf<FocusRequester?> { null }

// Left from a screen's leftmost item: to the menu where there is one, else nowhere.
internal fun FocusEnterExitScope.leaveForRail(entry: FocusRequester?) {
    if (entry == null) cancelFocusChange() else entry.requestFocus()
}

// The menu's place and its rows, in canvas pixels: closed, round buttons at x 20 to x 92, inside the left safe margin;
// open, rows as wide as the open menu leaves them.
private const val RAIL_X = 20
private const val BUTTON = 72
private const val ROW_WIDTH = 296
private const val ICON = 32
private const val ICON_PADDING = 20
private const val NAME_GAP = 20
// The least room after a name, which large text may take of the row's 24 at its end.
private const val NAME_END = 12
private const val OPEN_WIDTH = 360

// How far the screen moves aside while the menu is open.
private const val PUSH = 248

// Where each row starts down the screen: the account at the top, the screens' group keeping its place from Home, and
// Settings alone at the foot. Rows are 72 tall and 16 apart.
private const val ACCOUNT_TOP = 60
private const val HOME_TOP = 412
private const val SETTINGS_TOP = 948
private const val ROW_STEP = BUTTON + 16

// The profile's disc in its slot.
private const val DISC = 48

// A row's name: 28 SemiBold.
private val ROW_NAME = OctaveType.label.copy(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)

// The current row's fill: the text tone at 12%.
private const val CURRENT_FILL = 0.12f

class RailState(withAccount: Boolean) {
    var hasFocus by mutableStateOf(false)
    private val requesters = MenuRow.entries.associateWith { FocusRequester() }
    private val shown = MenuRow.entries.filter { withAccount || it != MenuRow.Account }

    // The row with focus; none while the menu has none.
    private var focused: MenuRow? = null

    // Whether focus is being put on a chosen row, which entering the menu must not move to the current one.
    var aiming = false
        private set

    // The current row, which focus entering the menu by Left or Back lands on.
    var current by mutableStateOf(MenuRow.Home)

    fun requester(row: MenuRow): FocusRequester = requesters.getValue(row)

    fun focus(row: MenuRow) {
        aiming = true
        requester(row).requestFocus()
        aiming = false
    }

    fun focus(tab: Tab) = focus(tab.row)

    fun focusCurrent() = focus(current)

    // Whether focus is on this row.
    fun isOn(row: MenuRow): Boolean = focused == row

    fun isOn(tab: Tab): Boolean = isOn(tab.row)

    internal fun focused(row: MenuRow, isFocused: Boolean) {
        if (isFocused) focused = row
        if (!isFocused && focused == row) focused = null
    }

    // Up and Down along the menu; at an end the press does nothing.
    internal fun step(by: Int) {
        val at = shown.indexOf(focused ?: return)
        shown.getOrNull(at + by)?.let(::focus)
    }

    internal fun shows(row: MenuRow): Boolean = row in shown
}

// How far open the menu is, from 0 closed to 1 open: it opens while it has focus, over the enter duration, which
// reduced motion makes instant.
@Composable
internal fun menuOpening(state: RailState): State<Float> {
    val tokens = OctaveTokens
    val easing = remember(tokens.sysMotionEasingEnter) {
        tokens.sysMotionEasingEnter.let { CubicBezierEasing(it[0], it[1], it[2], it[3]) }
    }
    return animateFloatAsState(
        targetValue = if (state.hasFocus) 1f else 0f,
        animationSpec = tween(tokens.sysMotionDurationEnter, easing = easing),
        label = "side menu",
    )
}

// The screen moves aside while the menu is open, keeping its size, its right edge cropped by the screen's.
internal fun Modifier.pushedBy(opening: () -> Float): Modifier = graphicsLayer {
    translationX = opening() * PUSH.tvDp.toPx()
}

// The TV's navigation, down the left edge. Closed, a column of icons; with focus, it opens to every row's name on the
// ground. `current` is the row of the screen shown. `profile` is the one in use, in the top slot, where the build has
// accounts. Left from a screen's leftmost item enters it on the current row; nothing else enters it by
// position. Up and Down move along it, Right goes back to the screen (`onRight`), and Left stays. The menu is drawn
// inside the screen it lies on, so it is moved back by what moves the screen aside (`opening`).
@Composable
internal fun Rail(
    state: RailState,
    current: MenuRow,
    accountOpen: Boolean,
    profile: RailProfile?,
    opening: () -> Float,
    onSelect: (MenuRow) -> Unit,
    onRight: () -> Unit,
    modifier: Modifier = Modifier,
    drawnWhenClosed: Boolean = true,
    overPicture: Boolean = false,
    dimmed: () -> Boolean = { false },
) {
    state.current = current
    val iconsInPrimary = overPicture && !state.hasFocus
    Box(
        modifier
            .fillMaxHeight()
            .graphicsLayer { translationX = -opening() * PUSH.tvDp.toPx() }
            .drawWithContent {
                if (drawnWhenClosed) {
                    drawContent()
                    return@drawWithContent
                }
                val right = opening() * OPEN_WIDTH.tvDp.toPx()
                if (right > 0f) clipRect(left = 0f, top = 0f, right = right, bottom = size.height) {
                    this@drawWithContent.drawContent()
                }
            }
            .onFocusChanged { state.hasFocus = it.hasFocus }
            .focusProperties {
                onEnter = {
                    if (!state.aiming) {
                        // Up or Down from a screen's first or last line lands nowhere, never on the menu beside it.
                        val fromScreen = requestedFocusDirection != FocusDirection.Left &&
                            requestedFocusDirection != FocusDirection.Enter
                        if (fromScreen) cancelFocusChange() else state.focusCurrent()
                    }
                }
            }
            .focusGroup()
            .onPreviewKeyEvent { railKey(state, it, onRight) },
    ) {
        OpenGround(opening)
        MenuRow.entries.filter(state::shows).forEach { row ->
            val icon = rowIcon(row, row == current)
            val named = profile?.takeIf { row == MenuRow.Account }
            MenuButton(
                row = row,
                name = named?.name ?: stringResource(rowName(row)),
                top = rowTop(row),
                current = row == current || row == MenuRow.Account && accountOpen,
                state = state,
                opening = opening,
                onClick = { onSelect(row) },
                dimmed = dimmed,
            ) {
                if (named?.id != null) ProfileSlot(named.name, named.id) else RowIcon(icon, row == current, iconsInPrimary)
            }
        }
    }
}

// The open menu's ground, the screen's own, widening with the menu.
@Composable
private fun OpenGround(opening: () -> Float) {
    Box(
        Modifier
            .fillMaxHeight()
            .widthAt(0, OPEN_WIDTH, opening)
            .background(tokenColor(Tokens.sysColorGround)),
    )
}

private fun rowTop(row: MenuRow): Int = when (row) {
    MenuRow.Account -> ACCOUNT_TOP
    MenuRow.Search -> HOME_TOP - ROW_STEP
    MenuRow.Home -> HOME_TOP
    MenuRow.Films -> HOME_TOP + ROW_STEP
    MenuRow.Shows -> HOME_TOP + 2 * ROW_STEP
    MenuRow.Settings -> SETTINGS_TOP
}

@StringRes
private fun rowName(row: MenuRow): Int = when (row) {
    MenuRow.Account -> SharedR.string.nav_account
    MenuRow.Search -> SharedR.string.nav_search
    MenuRow.Home -> Tab.Home.label
    MenuRow.Films -> Tab.Films.label
    MenuRow.Shows -> Tab.Shows.label
    MenuRow.Settings -> SharedR.string.nav_settings
}

@DrawableRes
private fun rowIcon(row: MenuRow, current: Boolean): Int = when (row) {
    MenuRow.Account -> SharedR.drawable.ic_account
    MenuRow.Search -> if (current) SharedR.drawable.ic_search_fill else SharedR.drawable.ic_search
    MenuRow.Home -> if (current) Tab.Home.currentIcon else Tab.Home.icon
    MenuRow.Films -> if (current) Tab.Films.currentIcon else Tab.Films.icon
    MenuRow.Shows -> if (current) Tab.Shows.currentIcon else Tab.Shows.icon
    MenuRow.Settings -> if (current) SharedR.drawable.ic_settings_fill else SharedR.drawable.ic_settings
}

// The menu keeps every direction pressed on it, so focus never leaves it for whatever lies nearest.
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

// A row of the menu: closed, a round button showing its icon alone; open, a full round row with its name. Current,
// it sits on the 12% fill; focused, the ring and the lift. The row is named by its name, which it reads alone.
@Composable
internal fun MenuButton(
    row: MenuRow,
    name: String,
    top: Int,
    current: Boolean,
    state: RailState,
    opening: () -> Float,
    onClick: () -> Unit,
    dimmed: () -> Boolean = { false },
    leading: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    val fill = if (current) colors.textPrimary.copy(alpha = CURRENT_FILL) else Color.Transparent
    val corner = (BUTTON / 2).tvDp
    Box(
        Modifier
            .offset(x = RAIL_X.tvDp, y = top.tvDp)
            .widthAt(BUTTON, ROW_WIDTH, opening)
            .height(BUTTON.tvDp)
            .focusRequester(state.requester(row))
            .onFocusChanged {
                focused = it.isFocused
                state.focused(row, it.isFocused)
            }
            .semantics {
                contentDescription = name
                selected = current
            }
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .focusLift(focused, BUTTON_LIFT)
            .focusRing(focused, colors.focusRing, corner = corner)
            .graphicsLayer {
                if (dimmed()) compositingStrategy = CompositingStrategy.Offscreen
            }
            .drawWithContent {
                drawContent()
                if (dimmed()) drawRect(DIM, blendMode = BlendMode.SrcAtop)
            }
            .background(fill, CircleShape)
            .clipToBounds(),
        contentAlignment = Alignment.CenterStart,
    ) {
        // The row's content keeps the open row's width, cut by the row's edge while the menu opens; a name too long for
        // it ends in an ellipsis, clear of the ring.
        Row(
            Modifier
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .requiredWidth(ROW_WIDTH.tvDp)
                .padding(end = NAME_END.tvDp)
                .clearAndSetSemantics {},
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading()
            Spacer(Modifier.width(NAME_GAP.tvDp))
            OctaveText(name, ROW_NAME, color = colors.textPrimary, maxLines = 1)
        }
    }
}

// An icon where the round button centers it: the fill icon in primary text while current, or all icons in primary
// text when the closed menu sits over a picture; otherwise secondary text.
@Composable
private fun RowIcon(@DrawableRes icon: Int, current: Boolean, overPicture: Boolean = false) {
    val color = if (current || overPicture) OctaveColors.textPrimary else OctaveColors.textSecondary
    Box(Modifier.padding(start = ICON_PADDING.tvDp)) { Icon(icon, ICON.tvDp, color) }
}

// The profile's disc, centered in the round button as an icon is.
@Composable
private fun ProfileSlot(name: String, id: String) {
    Box(Modifier.padding(start = ((BUTTON - DISC) / 2).tvDp)) { ProfileDisc(name, id, DISC) }
}

// As wide as the menu is open: `closed` canvas pixels closed, `open` open, measured afresh as it opens without
// recomposing.
private fun Modifier.widthAt(closed: Int, open: Int, opening: () -> Float): Modifier = layout { measurable, constraints ->
    val closedPx = closed.tvDp.roundToPx()
    val width = closedPx + ((open.tvDp.roundToPx() - closedPx) * opening()).roundToInt()
    val placeable = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
    layout(width, placeable.height) { placeable.place(0, 0) }
}
