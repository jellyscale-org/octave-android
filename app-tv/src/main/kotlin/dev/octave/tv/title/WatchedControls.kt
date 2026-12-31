package dev.octave.tv.title

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.octave.tv.R
import dev.octave.tv.grid.Icon
import dev.octave.tv.home.HOLD_SELECT_MS
import dev.octave.tv.home.cardMenuOrigin
import dev.octave.tv.library.Loaded
import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleSeason
import dev.octave.tv.sample.allRegularEpisodesWatched
import dev.octave.tv.sample.allWatched
import dev.octave.tv.sample.episode
import dev.octave.tv.ui.theme.FOCUS_RING_REACH
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Boundary-injected watched action provided by AppShell; null in isolated title/grid tests.
internal val LocalSetTitleWatched = staticCompositionLocalOf<(suspend (titleId: String, watched: Boolean) -> Loaded<Unit>)?>(
    { null },
)

private const val WATCHED_MENU_WIDTH = 560
private const val ONE_ROW_MENU_WIDTH = 480
private const val MENU_GAP = 24
private const val ERROR_AUTO_CLEAR_MS = 10_000L
private const val CONFIRM_FLASH_MS = 500L
private val ALERT_ICON_SIZE = 28.tvDp
private val RING_REACH = FOCUS_RING_REACH.tvDp

// Describes what line a season/show confirmation says will be forgotten, or null when nothing is forgotten.
internal enum class ForgetDetail {
    None,
    PlaceOnly,
    WatchedOnly,
    PlaceAndWatched,
}

internal fun forgetDetail(hasPlace: Boolean, hasWatched: Boolean): ForgetDetail = when {
    hasPlace && hasWatched -> ForgetDetail.PlaceAndWatched
    hasPlace -> ForgetDetail.PlaceOnly
    hasWatched -> ForgetDetail.WatchedOnly
    else -> ForgetDetail.None
}

// Target of the show watched menu confirmation.
internal sealed interface WatchedTarget {
    data class Season(val index: Int, val season: SampleSeason, val markWatched: Boolean) : WatchedTarget
    data class Show(val markWatched: Boolean) : WatchedTarget
}

// Manages the show page's watched menu and confirmation overlay.
internal class ShowWatchedMenu {
    var open by mutableStateOf(false)
        private set
    var confirming by mutableStateOf<WatchedTarget?>(null)
        private set
    var errorRes by mutableStateOf<Int?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var buttonBounds by mutableStateOf(Rect.Zero)

    val episodeRow = FocusRequester()
    val seasonRow = FocusRequester()
    val showRow = FocusRequester()
    val cancelButton = FocusRequester()
    val confirmButton = FocusRequester()

    private var returnRow: FocusRequester? = null
    private var menuRows: List<FocusRequester> = emptyList()
    private var focusedRow: FocusRequester? = null
    private var focusedConfirm = 0

    fun openMenu() {
        open = true
        confirming = null
        errorRes = null
        busy = false
        returnRow = null
        focusedRow = null
        focusedConfirm = 0
    }

    fun askConfirm(target: WatchedTarget, from: FocusRequester) {
        confirming = target
        returnRow = from
        errorRes = null
        busy = false
        focusedConfirm = 0
    }

    fun backFromConfirm(): Boolean {
        val current = confirming ?: return false
        confirming = null
        errorRes = null
        busy = false
        focusedConfirm = 0
        return true
    }

    fun close() {
        open = false
        confirming = null
        errorRes = null
        busy = false
        returnRow = null
        focusedRow = null
        focusedConfirm = 0
    }

    fun setMenuRows(rows: List<FocusRequester>) {
        menuRows = rows
    }

    fun focusedMenuRow(row: FocusRequester) {
        focusedRow = row
    }

    fun focusedConfirmButton(index: Int) {
        focusedConfirm = index
    }

    fun press(key: Key) {
        val step = when (key) {
            Key.DirectionUp -> -1
            Key.DirectionDown -> 1
            else -> return
        }
        if (confirming != null) {
            val next = (focusedConfirm + step).coerceIn(0, 1)
            if (next != focusedConfirm) {
                (if (next == 0) cancelButton else confirmButton).requestFocus()
            }
            return
        }
        val active = focusedRow ?: returnRow ?: menuRows.firstOrNull() ?: return
        val index = menuRows.indexOf(active).takeIf { it >= 0 } ?: 0
        menuRows.getOrNull(index + step)?.requestFocus()
    }

    fun startBusy() {
        busy = true
        errorRes = null
    }

    fun showError(markWatched: Boolean) {
        errorRes = if (markWatched) R.string.error_mark_watched else R.string.error_mark_not_watched
        busy = false
    }

    fun focusBackInMenu() {
        (returnRow ?: episodeRow).requestFocus()
    }
}

// Reusable single-row "Mark as watched" / "Mark as not watched" hold menu for episodes and film posters.
internal data class WatchedMenuItem(
    val id: String,
    val label: String,
    val watched: Boolean,
    val bounds: Rect,
)

internal class SingleWatchedMenuState {
    var item by mutableStateOf<WatchedMenuItem?>(null)
        private set
    var errorRes by mutableStateOf<Int?>(null)
        private set
    var doneLabel by mutableStateOf<Int?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    private var swallowHeldSelect = false
    val row = FocusRequester()

    val isOpen: Boolean get() = item != null

    fun open(target: WatchedMenuItem, openedByHold: Boolean = false) {
        item = target
        errorRes = null
        doneLabel = null
        busy = false
        swallowHeldSelect = openedByHold
    }

    fun close() {
        item = null
        errorRes = null
        doneLabel = null
        busy = false
        swallowHeldSelect = false
    }

    fun startBusy() {
        busy = true
        errorRes = null
    }

    fun showDone(watched: Boolean) {
        doneLabel = if (watched) SharedR.string.state_watched else SharedR.string.state_not_watched
        busy = false
    }

    fun showError(markWatched: Boolean) {
        errorRes = if (markWatched) R.string.error_mark_watched else R.string.error_mark_not_watched
        busy = false
    }

    fun consumeHeldSelect(nativeKey: AndroidKeyEvent): Boolean {
        if (!swallowHeldSelect) return false
        val code = nativeKey.keyCode
        if (code != AndroidKeyEvent.KEYCODE_DPAD_CENTER && code != AndroidKeyEvent.KEYCODE_ENTER) return false
        return when (nativeKey.action) {
            AndroidKeyEvent.ACTION_DOWN -> if (nativeKey.repeatCount > 0) true else { swallowHeldSelect = false; false }
            AndroidKeyEvent.ACTION_UP -> { swallowHeldSelect = false; true }
            else -> false
        }
    }
}

// Attaches a 500 ms hold-Select trigger to any card/tile/poster while preserving ordinary short presses.
@Composable
internal fun Modifier.holdSelectWatchedMenu(
    enabled: Boolean,
    boundsProvider: () -> Rect,
    onShortPress: () -> Unit,
    onHold: (Rect) -> Unit,
): Modifier {
    if (!enabled) return this
    val scope = rememberCoroutineScope()
    var holdJob by remember { mutableStateOf<Job?>(null) }
    var holdOpened by remember { mutableStateOf(false) }
    return this
        .onFocusChanged {
            if (!it.isFocused) {
                holdJob?.cancel()
                holdJob = null
                holdOpened = false
            }
        }
        .onPreviewKeyEvent { event ->
        val code = event.nativeKeyEvent.keyCode
        val action = event.nativeKeyEvent.action
        val isSelect = code == AndroidKeyEvent.KEYCODE_DPAD_CENTER || code == AndroidKeyEvent.KEYCODE_ENTER
        if (!isSelect) return@onPreviewKeyEvent false
        when (action) {
            AndroidKeyEvent.ACTION_DOWN -> {
                if (event.nativeKeyEvent.repeatCount == 0 && holdJob == null) {
                    holdOpened = false
                    holdJob = scope.launch {
                        delay(HOLD_SELECT_MS)
                        holdOpened = true
                        onHold(boundsProvider())
                    }
                }
                true
            }
            AndroidKeyEvent.ACTION_UP -> {
                holdJob?.cancel()
                holdJob = null
                if (holdOpened) {
                    holdOpened = false
                } else {
                    onShortPress()
                }
                true
            }
            else -> false
        }
    }
}

// Film page check button beside Play: toggles watched at once, clears place when marking watched, keeps focus, and
// shows any failure inline below the button (clearing on next press, focus loss, or 10 s).
@Composable
internal fun FilmWatchedButton(state: FilmPageState, onSetWatched: suspend (String, Boolean) -> Loaded<Unit>) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    val watched = state.watched
    val icon = if (watched) SharedR.drawable.ic_mark_watched_fill else SharedR.drawable.ic_mark_watched
    val caption = stringResource(if (watched) SharedR.string.state_watched else SharedR.string.action_mark_watched)

    LaunchedEffect(errorRes) {
        if (errorRes != null) {
            delay(ERROR_AUTO_CLEAR_MS)
            errorRes = null
        }
    }

    Box {
        RoundButton(
            icon = icon,
            caption = if (errorRes == null) caption else "",
            spoken = caption,
            requester = state.watchedButton,
            onFocused = { state.focused(FilmSpot.Watched) },
            on = watched,
            onClick = {
                if (busy) return@RoundButton
                errorRes = null
                val next = !watched
                busy = true
                scope.launch {
                    val result = onSetWatched(state.id, next)
                    busy = false
                    if (result is Loaded.Ready) {
                        state.applyWatched(next)
                    } else {
                        errorRes = if (next) R.string.error_mark_watched else R.string.error_mark_not_watched
                    }
                }
            },
            modifier = Modifier.onFocusChanged { if (!it.isFocused) errorRes = null },
        )
        errorRes?.let { res ->
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .offset(y = 36.tvDp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.tvDp),
            ) {
                Icon(SharedR.drawable.ic_alert, ALERT_ICON_SIZE, OctaveColors.textPrimary)
                OctaveText(stringResource(res), OctaveType.meta, color = OctaveColors.textPrimary)
            }
        }
    }
}

// Show page check button: filled when every regular episode is watched; opens the show watched menu.
@Composable
internal fun ShowWatchedButton(state: ShowPageState, menu: ShowWatchedMenu) {
    val allWatched = state.allRegularWatched()
    val icon = if (allWatched) SharedR.drawable.ic_mark_watched_fill else SharedR.drawable.ic_mark_watched
    val caption = stringResource(if (allWatched) SharedR.string.state_watched else SharedR.string.action_mark_watched)
    RoundButton(
        icon = icon,
        caption = caption,
        spoken = caption,
        requester = state.watchedButton,
        filled = menu.open,
        on = allWatched,
        onFocused = { state.focused(ShowSpot.Watched) },
        onClick = { menu.openMenu() },
        modifier = Modifier.onGloballyPositioned { menu.buttonBounds = it.boundsInRoot() },
    )
}

// Show page watched menu and confirmation overlay.
@Composable
internal fun ShowWatchedOverlay(
    state: ShowPageState,
    menu: ShowWatchedMenu,
    onSetWatched: suspend (String, Boolean) -> Loaded<Unit>,
) {
    val scope = rememberCoroutineScope()
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(menu.open) {
        if (wasOpen && !menu.open) {
            withFrameNanos {}
            state.watchedButton.requestFocus()
        }
        wasOpen = menu.open
    }
    if (!menu.open) return
    val density = LocalDensity.current
    val currentAt = state.resumeAt ?: state.first
    val currentSeason = state.page.seasons.getOrNull(currentAt.season)
    val currentEpisode = currentSeason?.episodes?.getOrNull(currentAt.episode)
    val showingIndex = state.season
    val showingSeason = state.page.seasons.getOrNull(showingIndex)
    val hasSeasonRow = showingSeason != null && showingSeason.number > 0
    SideEffect {
        menu.setMenuRows(
            listOfNotNull(
                menu.episodeRow.takeIf { currentEpisode != null },
                menu.seasonRow.takeIf { hasSeasonRow },
                menu.showRow,
            ),
        )
    }
    val allRegularWatched = state.allRegularWatched()
    val menuWidthPx = with(density) { WATCHED_MENU_WIDTH.tvDp.roundToPx() }
    val gapPx = with(density) { 16.tvDp.roundToPx() }
    val safeX = with(density) { Tokens.sysSpaceInsetX.tvDp.roundToPx() }
    val safeY = with(density) { Tokens.sysSpaceInsetY.tvDp.roundToPx() }
    var origin by remember { mutableStateOf(Offset.Zero) }

    val closeAndFocusButton = { menu.close() }
    BackHandler {
        if (!menu.backFromConfirm()) {
            closeAndFocusButton()
        }
    }
    LaunchedEffect(menu.open, menu.confirming) {
        withFrameNanos {}
        if (menu.confirming != null) menu.cancelButton.requestFocus() else menu.focusBackInMenu()
    }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BACK) {
                    if (!menu.backFromConfirm()) {
                        closeAndFocusButton()
                    }
                    true
                } else {
                    false
                }
            },
    ) {
        Box(Modifier.fillMaxSize().background(DIM).clearAndSetSemantics {})
        val button = menu.buttonBounds
        Column(
            Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = menuWidthPx, maxWidth = menuWidthPx, minHeight = 0))
                    val x = (button.left - origin.x).roundToInt().coerceIn(safeX, (constraints.maxWidth - safeX - placeable.width).coerceAtLeast(safeX))
                    val belowY = (button.bottom - origin.y + gapPx).roundToInt()
                    val aboveY = (button.top - origin.y - gapPx - placeable.height).roundToInt()
                    val y = if (belowY + placeable.height <= constraints.maxHeight - safeY) {
                        belowY
                    } else {
                        aboveY.coerceIn(safeY, (constraints.maxHeight - safeY - placeable.height).coerceAtLeast(safeY))
                    }
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(x, y) }
                }
                .width(WATCHED_MENU_WIDTH.tvDp)
                .clip(cornerShape(MENU_CORNERS))
                .background(OctaveColors.surfaceRaised)
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .padding(horizontal = MENU_PADDING, vertical = MENU_PADDING - RING_REACH),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP_PX.tvDp),
        ) {
            val target = menu.confirming
            if (target == null) {
                OctaveText(
                    stringResource(SharedR.string.action_mark_watched),
                    OctaveType.body.copy(fontSize = HEADING_SIZE.sp, fontWeight = FontWeight.SemiBold),
                    Modifier.padding(bottom = Tokens.sysSpaceS.tvDp).semantics { heading() },
                    OctaveColors.textPrimary,
                )
                menu.errorRes?.let { WatchedMenuError(it) }
                if (currentEpisode != null) {
                    val epWatched = state.isEpisodeWatched(currentAt)
                    WatchedMenuRow(
                        label = tileTitle(currentEpisode),
                        chosen = epWatched,
                        requester = menu.episodeRow,
                        onFocused = { menu.focusedMenuRow(menu.episodeRow) },
                        onClick = {
                            if (menu.busy) return@WatchedMenuRow
                            val id = currentEpisode.id ?: return@WatchedMenuRow
                            val next = !epWatched
                            menu.startBusy()
                            scope.launch {
                                val res = onSetWatched(id, next)
                                if (res is Loaded.Ready) {
                                    state.applyEpisodeWatched(currentAt, next)
                                    if (menu.open) closeAndFocusButton()
                                } else if (menu.open) {
                                    menu.showError(next)
                                }
                            }
                        },
                    )
                }
                if (hasSeasonRow) {
                    val seasonWatched = state.isSeasonWatched(showingIndex)
                    val seasonLabel = seasonDisplayName(showingSeason)
                    WatchedMenuRow(
                        label = seasonLabel,
                        chosen = seasonWatched,
                        requester = menu.seasonRow,
                        onFocused = { menu.focusedMenuRow(menu.seasonRow) },
                        onClick = {
                            menu.askConfirm(
                                WatchedTarget.Season(showingIndex, showingSeason, markWatched = !seasonWatched),
                                menu.seasonRow,
                            )
                        },
                    )
                }
                WatchedMenuRow(
                    label = stringResource(R.string.action_whole_show),
                    chosen = allRegularWatched,
                    requester = menu.showRow,
                    onFocused = { menu.focusedMenuRow(menu.showRow) },
                    onClick = {
                        menu.askConfirm(
                            WatchedTarget.Show(markWatched = !allRegularWatched),
                            menu.showRow,
                        )
                    },
                )
            } else {
                ShowWatchedConfirmation(state, menu, target, scope, onSetWatched, closeAndFocusButton)
            }
        }
    }
}

@Composable
private fun ShowWatchedConfirmation(
    state: ShowPageState,
    menu: ShowWatchedMenu,
    target: WatchedTarget,
    scope: CoroutineScope,
    onSetWatched: suspend (String, Boolean) -> Loaded<Unit>,
    onDone: () -> Unit,
) {
    val markWatched = when (target) {
        is WatchedTarget.Season -> target.markWatched
        is WatchedTarget.Show -> target.markWatched
    }
    val heading = when (target) {
        is WatchedTarget.Season -> {
            val customName = target.season.name?.takeIf { it.isNotBlank() }
            if (customName != null) {
                val res = if (markWatched) R.string.format_confirm_mark_named_season_watched else R.string.format_confirm_mark_named_season_not_watched
                stringResource(res, customName)
            } else {
                val res = if (markWatched) R.string.format_confirm_mark_season_watched else R.string.format_confirm_mark_season_not_watched
                stringResource(res, target.season.number)
            }
        }
        is WatchedTarget.Show -> stringResource(
            if (markWatched) R.string.confirm_mark_show_watched else R.string.confirm_mark_show_not_watched,
        )
    }
    val (hasPlace, hasWatched) = when (target) {
        is WatchedTarget.Season -> state.seasonForgetFlags(target.index)
        is WatchedTarget.Show -> state.showForgetFlags()
    }
    val detail = forgetDetail(hasPlace, hasWatched)
    val body = when (detail) {
        ForgetDetail.None -> null
        ForgetDetail.PlaceOnly -> stringResource(R.string.format_forget_place, state.name)
        ForgetDetail.WatchedOnly -> stringResource(if (markWatched) R.string.forget_already_watched else R.string.forget_watched)
        ForgetDetail.PlaceAndWatched -> stringResource(
            if (markWatched) R.string.format_forget_place_and_watched_mark else R.string.format_forget_place_and_watched_unmark,
            state.name,
        )
    }
    OctaveText(
        heading,
        OctaveType.body.copy(fontSize = HEADING_SIZE.sp, fontWeight = FontWeight.SemiBold),
        Modifier.padding(bottom = Tokens.sysSpaceXs.tvDp).semantics { heading() },
        OctaveColors.textPrimary,
    )
    body?.let {
        OctaveText(it, OctaveType.meta, Modifier.padding(bottom = Tokens.sysSpaceS.tvDp), OctaveColors.textSecondary)
    }
    menu.errorRes?.let { WatchedMenuError(it) }
    PageButton(
        label = stringResource(SharedR.string.action_cancel),
        requester = menu.cancelButton,
        modifier = Modifier.fillMaxWidth(),
        onFocused = { menu.focusedConfirmButton(0) },
        onClick = {
            menu.backFromConfirm()
        },
    )
    PageButton(
        label = stringResource(if (markWatched) SharedR.string.action_mark_watched else SharedR.string.action_mark_not_watched),
        requester = menu.confirmButton,
        modifier = Modifier.fillMaxWidth(),
        primary = true,
        onFocused = { menu.focusedConfirmButton(1) },
        onClick = {
            if (menu.busy) return@PageButton
            val targetId = when (target) {
                is WatchedTarget.Season -> target.season.id
                is WatchedTarget.Show -> state.id
            } ?: return@PageButton
            menu.startBusy()
            scope.launch {
                val result = onSetWatched(targetId, markWatched)
                if (result is Loaded.Ready) {
                    when (target) {
                        is WatchedTarget.Season -> state.applySeasonWatched(target.index, markWatched)
                        is WatchedTarget.Show -> state.applyShowWatched(markWatched)
                    }
                    if (menu.open) onDone()
                } else if (menu.open) {
                    menu.showError(markWatched)
                }
            }
        },
    )
}

@Composable
private fun WatchedMenuRow(
    label: String,
    chosen: Boolean,
    requester: FocusRequester,
    onFocused: () -> Unit = {},
    onClick: () -> Unit,
) {
    MenuRow(
        requester = requester,
        spoken = label,
        onFocused = onFocused,
        onClick = onClick,
        selected = if (chosen) true else null,
    ) {
        OctaveText(
            label,
            OctaveType.body.copy(fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal),
            Modifier.weight(1f),
            OctaveColors.textPrimary,
        )
        if (chosen) {
            Icon(SharedR.drawable.ic_mark_watched_fill, 30.tvDp, OctaveColors.textPrimary)
        }
    }
}

@Composable
private fun seasonDisplayName(season: SampleSeason): String {
    val custom = season.name?.takeIf { it.isNotBlank() }
    return custom ?: stringResource(R.string.format_season_label, season.number)
}

@Composable
private fun WatchedMenuError(res: Int) {
    Row(
        Modifier
            .padding(vertical = Tokens.sysSpaceXs.tvDp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp),
    ) {
        Icon(SharedR.drawable.ic_alert, ALERT_ICON_SIZE, OctaveColors.textPrimary)
        OctaveText(stringResource(res), OctaveType.meta, color = OctaveColors.textPrimary)
    }
}

// Single-row hold menu overlay shared by episodes and film posters on Home, Films, and Search.
@Composable
internal fun SingleWatchedMenuOverlay(
    menu: SingleWatchedMenuState,
    onSetWatched: suspend (String, Boolean) -> Loaded<Unit>,
    onSucceeded: (id: String, watched: Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val item = menu.item ?: return
    val density = LocalDensity.current
    val menuWidthPx = with(density) { ONE_ROW_MENU_WIDTH.tvDp.roundToPx() }
    val gapPx = with(density) { MENU_GAP.tvDp.roundToPx() }
    val safeX = with(density) { Tokens.sysSpaceInsetX.tvDp.roundToPx() }
    val safeY = with(density) { Tokens.sysSpaceInsetY.tvDp.roundToPx() }
    var origin by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(item) {
        withFrameNanos {}
        menu.row.requestFocus()
    }
    BackHandler { onClose() }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .onPreviewKeyEvent {
                if (menu.consumeHeldSelect(it.nativeKeyEvent)) {
                    true
                } else if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BACK) {
                    onClose()
                    true
                } else {
                    false
                }
            },
    ) {
        Box(Modifier.fillMaxSize().background(DIM).clearAndSetSemantics {})
        val bounds = item.bounds
        Column(
            Modifier
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = menuWidthPx, maxWidth = menuWidthPx, minHeight = 0))
                    val (menuX, menuY) = cardMenuOrigin(
                        cardBounds = Rect(
                            left = bounds.left - origin.x,
                            top = bounds.top - origin.y,
                            right = bounds.right - origin.x,
                            bottom = bounds.bottom - origin.y,
                        ),
                        menuWidthPx = placeable.width,
                        menuHeightPx = placeable.height,
                        screenWidthPx = constraints.maxWidth,
                        screenHeightPx = constraints.maxHeight,
                        gapPx = gapPx,
                        safeX = safeX,
                        safeY = safeY,
                    )
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(menuX, menuY) }
                }
                .width(ONE_ROW_MENU_WIDTH.tvDp)
                .semantics { paneTitle = item.label }
                .clip(cornerShape(MENU_CORNERS))
                .background(OctaveColors.surfaceRaised)
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .padding(horizontal = MENU_PADDING, vertical = MENU_PADDING - RING_REACH),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP_PX.tvDp),
        ) {
            menu.errorRes?.let { WatchedMenuError(it) }
            val done = menu.doneLabel
            val next = !item.watched
            WatchedMenuRow(
                label = done?.let { stringResource(it) } ?: item.label,
                chosen = done != null && next,
                requester = menu.row,
                onClick = {
                    if (menu.busy || done != null) return@WatchedMenuRow
                    menu.startBusy()
                    scope.launch {
                        val result = onSetWatched(item.id, next)
                        if (result is Loaded.Ready) {
                            onSucceeded(item.id, next)
                            if (menu.item?.id == item.id && menu.busy) {
                                menu.showDone(next)
                                delay(CONFIRM_FLASH_MS)
                                if (menu.item?.id == item.id) onClose()
                            }
                        } else if (menu.item?.id == item.id && menu.busy) {
                            menu.showError(next)
                        }
                    }
                },
            )
        }
    }
}
