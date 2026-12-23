package dev.octave.tv.title

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.octave.tv.KeyGate
import dev.octave.tv.R
import dev.octave.tv.grid.Icon
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sample.SampleVersion
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tokenColor
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The TV menu under More: 560 wide (480 for one row, 640 where a version can't play), corners 28, padding 40, rows 72 tall and 4 apart, on the raised
// tone over a 30% black dim, hanging 16 under the button, or over it where there is no room under it. A step deeper
// replaces its content in place.
private const val MENU_WIDTH = 560
private const val ONE_ROW_WIDTH = 480
private const val REFUSED_WIDTH = 640
internal val MENU_CORNERS = 28.tvDp
internal val MENU_PADDING = Tokens.sysSpaceL.tvDp
private val MENU_TOP_GAP = Tokens.sysSpaceS.tvDp
private const val ROW_GAP_PX = 4
private val ROW_GAP = ROW_GAP_PX.tvDp

// The versions' heading: 32 SemiBold.
private const val HEADING_SIZE = 32
private const val HEADING_LINE = 1.25f
private val ROW_HEIGHT = Tokens.sysSizeControl.tvDp
private val HEADING_GAP = Tokens.sysSpaceM.tvDp
internal val DIM = Color.Black.copy(alpha = 0.3f)
private const val ICON_SIZE = 30
private const val CARET_RIGHT = -90f
private const val MORE_ICON = 36
private const val CANVAS_HEIGHT = 1080

// A name in body type over its facts in meta type, in canvas pixels: 28 × 1.5 and 24 × 1.35.
private const val VERSION_ROW = 75

// What a version that can't play adds to its row: the reason, over two lines of meta type.
private const val REFUSAL_LINES = 80

// More's menu: closed, at its Version row, or at the versions. Choosing a version applies at once and closes it.
// `initialChosen`, `initialPicked` and `openAt` let Choose another version open the page with Version already open
// on the version this play hasn't tried.
internal class MoreMenu(
    val versions: List<SampleVersion>,
    private val gate: KeyGate,
    initialChosen: Int = 0,
    initialPicked: SampleVersion? = null,
    openAt: Int? = null,
) {
    enum class Level { Closed, Top, Versions }

    var level by mutableStateOf(if (openAt != null) Level.Versions else Level.Closed)
        private set
    var chosen by mutableIntStateOf(initialChosen.coerceIn(0, maxOf(versions.lastIndex, 0)))
        private set

    // The version the viewer chose, for Play to ask for; none until they choose, so the server picks what plays.
    var picked by mutableStateOf(initialPicked)
        private set

    val open: Boolean get() = level != Level.Closed

    val versionRow = FocusRequester()
    val items = List(versions.size) { FocusRequester() }
    private var focusedItem = 0
    private var focusStart = openAt ?: chosen

    // Whether the menu moved since its layer last gave focus to what it shows.
    private var moved = openAt != null

    fun takeMove(): Boolean = moved.also { moved = false }

    // Where More's button is on screen, so the menu hangs under it.
    var button by mutableStateOf(Rect.Zero)

    // Each level takes focus once drawn; presses wait meanwhile.
    fun openMenu() = moveTo(Level.Top)

    private fun moveTo(next: Level) {
        level = next
        moved = true
        gate.close()
    }

    fun focusLevel(moreButton: FocusRequester) {
        when (level) {
            Level.Closed -> moreButton.requestFocus()
            Level.Top -> versionRow.requestFocus()
            Level.Versions -> items.getOrNull(focusStart)?.requestFocus() ?: items.firstOrNull()?.requestFocus()
        }
    }

    fun openVersions() {
        focusStart = chosen
        moveTo(Level.Versions)
    }

    fun openVersionsAt(index: Int) {
        if (index !in versions.indices) return
        focusStart = index
        focusedItem = index
        moveTo(Level.Versions)
    }

    fun focused(index: Int) {
        focusedItem = index
    }

    // Up and Down move along the versions and stop at their ends; nothing else moves out of the menu.
    fun press(key: Key) {
        if (level != Level.Versions) return
        val step = when (key) {
            Key.DirectionUp -> -1
            Key.DirectionDown -> 1
            else -> return
        }
        items.getOrNull(focusedItem + step)?.requestFocus()
    }

    // A version that can't play on this TV is read, never chosen.
    fun choose(index: Int) {
        if (versions[index].playsHere == false) return
        chosen = index
        picked = versions[index]
        moveTo(Level.Closed)
    }

    // Back steps out a level: from the versions to the Version row, then closed. Answers whether the menu was open.
    fun back(): Boolean {
        when (level) {
            Level.Closed -> return false
            Level.Top -> moveTo(Level.Closed)
            Level.Versions -> moveTo(Level.Top)
        }
        return true
    }
}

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
    LaunchedEffect(menu.level) {
        if (!menu.takeMove()) return@LaunchedEffect
        withFrameNanos {}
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
        val width = menuWidth(menu)
        var height by remember { mutableIntStateOf(0) }
        val top = menuTop(menu.button, height, tallest(menu.versions)) - origin.y
        Column(
            Modifier
                .offset(x = ((menu.button.left - origin.x) / density).dp, y = (top / density).dp)
                .width(width.tvDp)
                .onSizeChanged { height = it.height }
                .semantics { paneTitle = title }
                .clip(cornerShape(MENU_CORNERS))
                .background(OctaveColors.surfaceRaised)
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .padding(MENU_PADDING),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
        ) {
            if (menu.level == MoreMenu.Level.Top) VersionRow(menu) else Versions(menu)
        }
    }
}

private fun menuWidth(menu: MoreMenu): Int {
    if (menu.level == MoreMenu.Level.Top) return ONE_ROW_WIDTH
    if (menu.versions.any { it.playsHere == false }) return REFUSED_WIDTH
    return MENU_WIDTH
}

// Where a menu's top goes on the screen, in pixels: 16 under the button, or, where its tallest level would pass the
// safe area's foot there, 16 above it, so both levels open on the same side.
@Composable
internal fun menuTop(button: Rect, height: Int, tallest: Float): Float {
    val density = LocalDensity.current
    val gap = with(density) { MENU_TOP_GAP.toPx() }
    val safeFoot = with(density) { (CANVAS_HEIGHT - Tokens.sysSpaceInsetY).tvDp.toPx() }
    val below = button.bottom + gap
    if (below + tallest <= safeFoot) return below
    return button.top - gap - height
}

// The versions' level, the menu's tallest, in pixels: its padding, its heading and a row for each version, the words
// growing with the text.
@Composable
private fun tallest(versions: List<SampleVersion>): Float {
    val density = LocalDensity.current
    val grows = density.fontScale.coerceAtLeast(1f)
    val padding = 2 * Tokens.sysSpaceL
    val heading = (HEADING_SIZE * HEADING_LINE + Tokens.sysSpaceM) * grows
    // A version's row holds its name over what it holds, taller than a control.
    val refused = versions.count { it.playsHere == false }
    val rows = versions.size * (maxOf(Tokens.sysSizeControl, VERSION_ROW) * grows + ROW_GAP_PX) +
        refused * REFUSAL_LINES * grows
    return with(density) { (padding + heading + rows).roundToInt().tvDp.toPx() }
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

// "Version", the one in use under it, and a caret: Select steps into the versions.
@Composable
private fun VersionRow(menu: MoreMenu) {
    val name = stringResource(R.string.heading_version)
    val value = menu.versions[menu.chosen].name
    MenuRow(menu.versionRow, "$name, $value", onFocused = {}, onClick = menu::openVersions) {
        Column(Modifier.weight(1f)) {
            OctaveText(name, OctaveType.body)
            OctaveText(value, OctaveType.meta, color = OctaveColors.textSecondary)
        }
        Icon(SharedR.drawable.ic_down, ICON_SIZE.tvDp, OctaveColors.textPrimary, Modifier.rotate(CARET_RIGHT))
    }
}

// Headed "Version": each version, its name over what it holds, the one in use checked.
@Composable
private fun Versions(menu: MoreMenu) {
    OctaveText(
        stringResource(R.string.heading_version),
        OctaveType.body.copy(fontSize = (HEADING_SIZE / 2f).sp, fontWeight = FontWeight.SemiBold),
        Modifier
            .padding(start = Tokens.sysSpaceM.tvDp, bottom = HEADING_GAP)
            .semantics { heading() },
    )
    menu.versions.forEachIndexed { index, version ->
        VersionItem(menu, index, version)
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
        onFocused = { menu.focused(index) },
        onClick = { menu.choose(index) },
        selected = chosen,
        enabled = refusal == null,
    ) {
        val style = if (chosen) OctaveType.body.copy(fontWeight = FontWeight.SemiBold) else OctaveType.body
        val name = if (refusal == null) OctaveColors.textPrimary else OctaveColors.textSecondary
        Column(Modifier.weight(1f)) {
            OctaveText(version.name, style, color = name)
            version.facts?.let { OctaveText(it, OctaveType.meta, color = OctaveColors.textSecondary) }
            refusal?.let { CantPlayLine(it) }
        }
        if (chosen) Icon(SharedR.drawable.ic_check, ICON_SIZE.tvDp, OctaveColors.textPrimary)
    }
}

// A row of the menu, a control tall or more, `m` at its sides, taking the ring alone. A disabled one still takes focus,
// so it can be read.
@Composable
private fun MenuRow(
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
            .semantics {
                contentDescription = spoken
                selected?.let { this.selected = it }
                if (!enabled) disabled()
            }
            .clickable(interactionSource = null, indication = null, onClick = onClick)
            .focusRing(focused, OctaveColors.focusRing, corner = OctaveCorners.small)
            .padding(horizontal = Tokens.sysSpaceM.tvDp, vertical = if (enabled) 0.dp else Tokens.sysSpaceS.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}
