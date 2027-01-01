package dev.octave.tv.title

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.octave.tv.R
import dev.octave.tv.grid.Icon
import dev.octave.tv.rememberKeptWhole
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sample.SampleVersion
import dev.octave.tv.ui.theme.FOCUS_RING_REACH
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tokenColor
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The TV menu under More: 560 wide, 480 for one row, 640 for versions where one can't play. Corners 28, padding 40,
// rows 72 tall and 4 apart, on the raised tone over a 30% black dim, hanging 16 under the button, or over it where
// there is more room there. A step deeper replaces its content in place.
private const val MENU_WIDTH = 560
private const val ONE_ROW_WIDTH = 480
private const val REFUSED_WIDTH = 640
internal val MENU_CORNERS = 28.tvDp
internal val MENU_PADDING = Tokens.sysSpaceL.tvDp
internal const val ROW_GAP_PX = 4
internal val MENU_ROW_GAP = ROW_GAP_PX.tvDp

// A level's heading: 32 SemiBold.
internal const val HEADING_SIZE = 32
private val ROW_HEIGHT = Tokens.sysSizeControl.tvDp
internal val MENU_HEADING_GAP = Tokens.sysSpaceM.tvDp
// What the focus ring takes past a row, kept inside the rows' scroll so it is never cut.
internal val MENU_RING_REACH = FOCUS_RING_REACH.tvDp
internal val DIM = Color.Black.copy(alpha = 0.3f)
internal const val MENU_ICON_SIZE = 30
private const val CARET_RIGHT = -90f
private const val MORE_ICON = 36

// More's round button: filled in the text tone while its menu is open. It reports where it is for the menu.
@Composable
internal fun MoreButton(menu: MoreMenu, requester: FocusRequester, onFocused: () -> Unit) {
    val words = stringResource(SharedR.string.action_more)
    Box(Modifier.onGloballyPositioned { at -> menu.button = Rect(at.positionInRoot(), at.size.toSize()) }) {
        RoundButton(
            SharedR.drawable.ic_more,
            words,
            words,
            requester,
            onFocused,
            onClick = menu::openMenu,
            filled = menu.open,
        )
    }
}

internal fun androidx.compose.ui.unit.IntSize.toSize() = androidx.compose.ui.geometry.Size(width.toFloat(), height.toFloat())

// The menu over the page, under More, with the screen dimmed behind it. Focus stays inside it while it is open.
@Composable
internal fun MoreMenuLayer(menu: MoreMenu, moreButton: FocusRequester) {
    val openGate = rememberOpenGate()
    // Keyed by the versions too: a row that had focus can go with them.
    LaunchedEffect(menu, menu.level, menu.versions) {
        if (!menu.moving && !menu.open) return@LaunchedEffect
        withFrameNanos {}
        menu.moved()
        menu.focusLevel(moreButton)
        openGate()
    }
    if (!menu.open) return
    val density = LocalDensity.current.density
    var origin by remember { mutableStateOf(Offset.Zero) }
    val title = stringResource(SharedR.string.action_more)
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        Box(
            Modifier
                .fillMaxSize()
                .background(DIM)
                .clearAndSetSemantics {},
        )
        OpenMoreFace(menu, origin, density)
        MenuPanel(
            menu.button,
            origin,
            menuWidth(menu).tvDp,
            title,
            PaddingValues(start = MENU_PADDING, top = MENU_PADDING - MENU_RING_REACH, end = MENU_PADDING),
            tallest(menu.versions),
        ) {
            when (menu.level) {
                MoreMenu.Level.Closed -> Unit
                MoreMenu.Level.Top -> TopRows(menu)
                MoreMenu.Level.Versions -> Versions(menu)
                MoreMenu.Level.Limits -> Limits(menu)
            }
        }
    }
}

private fun menuWidth(menu: MoreMenu): Int {
    if (menu.level == MoreMenu.Level.Top && !menu.offersVersions) return ONE_ROW_WIDTH
    if (menu.level == MoreMenu.Level.Versions && menu.versions.any { it.playsHere == false }) return REFUSED_WIDTH
    return MENU_WIDTH
}

// More's place lies under the dim. Its open face, filled in the text tone, is drawn again above the dim and under the
// menu, so it reaches the eye whole; the button itself keeps focus and its name.
@Composable
private fun OpenMoreFace(menu: MoreMenu, origin: Offset, density: Float) {
    val bounds = menu.button
    Box(
        Modifier
            .offset(x = ((bounds.left - origin.x) / density).dp, y = ((bounds.top - origin.y) / density).dp)
            .size((bounds.width / density).dp, (bounds.height / density).dp)
            .clearAndSetSemantics {}
            .background(OctaveColors.textPrimary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(SharedR.drawable.ic_more, scaled(MORE_ICON), tokenColor(Tokens.refColorAmbientNeutralGround))
    }
}

// Version where there is one to choose; then, under a line and the words that say it is for everything, Picture limit.
@Composable
private fun ColumnScope.TopRows(menu: MoreMenu) {
    MenuRows {
        if (menu.offersVersions) {
            VersionRow(menu)
            LimitDivider()
        }
        LimitRow(menu)
    }
}

// "Version" and the one in use. Where none can play on this TV, none is in use.
@Composable
private fun VersionRow(menu: MoreMenu) {
    val name = stringResource(R.string.heading_version)
    val value = menu.versions[menu.chosen].takeIf { it.playsHere != false }?.name
    val spoken = listOfNotNull(name, value).joinToString(", ")
    OpensRow(menu, menu.versionRow, name, value, spoken, menu::openVersions)
}

// A row that opens a level: its name, the value in use under it, and a caret.
@Composable
internal fun OpensRow(
    menu: MoreMenu,
    requester: FocusRequester,
    name: String,
    value: String?,
    spoken: String,
    onClick: () -> Unit,
) {
    MenuRow(requester, spoken, onFocused = { menu.focused(requester) }, onClick) {
        Column(Modifier.weight(1f)) {
            OctaveText(name, OctaveType.body)
            value?.let { OctaveText(it, OctaveType.meta, color = OctaveColors.textSecondary) }
        }
        Icon(SharedR.drawable.ic_down, MENU_ICON_SIZE.tvDp, OctaveColors.textPrimary, Modifier.rotate(CARET_RIGHT))
    }
}

// A level's rows, which scroll where the screen can't hold them all. They run to the menu's foot, its bottom padding
// within the scroll, so a row cut there shows that more follow.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ColumnScope.MenuRows(content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberKeptWhole(HIDDEN_FADE, MENU_PADDING)) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .fadesWhereHidden(scroll, OctaveColors.surfaceRaised)
                .verticalScroll(scroll)
                .padding(top = MENU_RING_REACH, bottom = MENU_PADDING),
            verticalArrangement = Arrangement.spacedBy(MENU_ROW_GAP),
            content = content,
        )
    }
}

// Headed "Version": each version, its name over what it holds, the one in use checked. The heading stays as they
// scroll.
@Composable
private fun ColumnScope.Versions(menu: MoreMenu) {
    OctaveText(
        stringResource(R.string.heading_version),
        OctaveType.body.copy(fontSize = (HEADING_SIZE / 2f).sp, fontWeight = FontWeight.SemiBold),
        Modifier
            .padding(start = Tokens.sysSpaceM.tvDp, top = MENU_RING_REACH, bottom = MENU_HEADING_GAP - MENU_RING_REACH)
            .semantics { heading() },
    )
    MenuRows {
        menu.versions.forEachIndexed { index, version -> VersionItem(menu, index, version) }
    }
}

// A version's row; one that can't play on this TV is in the secondary tone, says why, and is disabled.
@Composable
private fun VersionItem(menu: MoreMenu, index: Int, version: SampleVersion) {
    val refusal = if (version.playsHere == false) cantPlayWords() else null
    val chosen = index == menu.chosen && refusal == null
    MenuRow(
        menu.items[index],
        listOfNotNull(version.name, version.facts, refusal).joinToString(", "),
        onFocused = { menu.focused(menu.items[index]) },
        onClick = { menu.choose(index) },
        selected = chosen.takeIf { refusal == null },
        enabled = refusal == null,
    ) {
        val style = if (chosen) OctaveType.body.copy(fontWeight = FontWeight.SemiBold) else OctaveType.body
        val name = if (refusal == null) OctaveColors.textPrimary else OctaveColors.textSecondary
        Column(Modifier.weight(1f)) {
            OctaveText(version.name, style, color = name)
            version.facts?.let { OctaveText(it, OctaveType.meta, color = OctaveColors.textSecondary) }
            refusal?.let { CantPlayLine(it) }
        }
        if (chosen) Icon(SharedR.drawable.ic_check, MENU_ICON_SIZE.tvDp, OctaveColors.textPrimary)
    }
}

// A row of the menu, a control tall or more, `m` at its sides, taking the ring alone. A disabled one still takes focus,
// so it can be read.
@Composable
internal fun MenuRow(
    requester: FocusRequester,
    spoken: String,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    selected: Boolean? = null,
    enabled: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = ROW_HEIGHT)
            .focusRequester(requester)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) onFocused()
            }
            .semantics(mergeDescendants = true) {
                contentDescription = spoken
                selected?.let { this.selected = it }
                if (!enabled) disabled()
            }
            .pressedBy(enabled, onClick)
            .focusRing(focused, OctaveColors.focusRing, corner = OctaveCorners.small)
            .padding(horizontal = Tokens.sysSpaceM.tvDp, vertical = if (enabled) 0.dp else Tokens.sysSpaceS.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

// Select presses an enabled row; a disabled one only takes focus, offering a screen reader nothing to press.
private fun Modifier.pressedBy(enabled: Boolean, onClick: () -> Unit): Modifier {
    if (!enabled) return focusable()
    return clickable(interactionSource = null, indication = null, onClick = onClick)
}
