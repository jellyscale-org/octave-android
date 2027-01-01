package dev.octave.tv.home

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.octave.tv.R
import dev.octave.tv.grid.Icon
import dev.octave.tv.library.Loaded
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.title.DIM
import dev.octave.tv.title.DimSideMenu
import dev.octave.tv.title.MENU_CORNERS
import dev.octave.tv.title.MENU_PADDING
import dev.octave.tv.title.MenuRow
import dev.octave.tv.title.ROW_GAP_PX
import dev.octave.tv.ui.theme.FOCUS_RING_REACH
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Hold Select this long to open a Continue watching card's action menu.
internal const val HOLD_SELECT_MS = 500L

// Card hold menu geometry on the 1920 by 1080 canvas.
private const val CARD_MENU_WIDTH = 560
private const val CARD_MENU_GAP = 24
private val ALERT_ICON_SIZE = 28.tvDp
private val RING_REACH = FOCUS_RING_REACH.tvDp

// Actions wired by the app shell for a Continue watching card's hold menu and screen-reader actions.
internal class ContinueCardActions(
    val onMarkWatched: suspend (titleId: String) -> Loaded<Unit>,
    val onRemove: suspend (titleId: String) -> Loaded<Unit>,
)

// Holds which Continue watching card's action menu is open, its screen bounds, and any inline failure message.
internal class ContinueCardMenuState {
    var openCard by mutableStateOf<SampleCard?>(null)
        private set

    var cardBounds by mutableStateOf(Rect.Zero)
        private set

    var errorMessage by mutableStateOf<Int?>(null)
        private set

    var busy by mutableStateOf(false)
        private set

    // True while the Select key held to open the menu is still sending repeats or waiting for its release.
    private var swallowHeldSelect = false

    val detailsRow = FocusRequester()
    val markRow = FocusRequester()
    val removeRow = FocusRequester()

    val isOpen: Boolean get() = openCard != null

    fun open(card: SampleCard, bounds: Rect, openedByHold: Boolean = false) {
        openCard = card
        cardBounds = bounds
        errorMessage = null
        busy = false
        swallowHeldSelect = openedByHold
    }

    fun close() {
        openCard = null
        errorMessage = null
        busy = false
        swallowHeldSelect = false
    }

    // Consumes repeats and the matching release of the held Select key that opened the menu; a fresh press
    // (repeatCount == 0) clears the guard and works normally.
    fun consumeHeldSelect(nativeKey: AndroidKeyEvent): Boolean {
        if (!swallowHeldSelect) return false
        val code = nativeKey.keyCode
        if (code != AndroidKeyEvent.KEYCODE_DPAD_CENTER && code != AndroidKeyEvent.KEYCODE_ENTER) return false
        return when (nativeKey.action) {
            AndroidKeyEvent.ACTION_DOWN -> {
                if (nativeKey.repeatCount > 0) {
                    true
                } else {
                    swallowHeldSelect = false
                    false
                }
            }
            AndroidKeyEvent.ACTION_UP -> {
                swallowHeldSelect = false
                true
            }
            else -> false
        }
    }

    fun showError(messageRes: Int) {
        errorMessage = messageRes
        busy = false
    }

    fun startBusy() {
        busy = true
        errorMessage = null
    }
}

// Target title id for marking watched or removing from Continue watching: the episode id for a show's episode or
// special, otherwise the film/show id.
internal fun continueActionTargetId(card: SampleCard): String = card.firstEpisode?.id ?: card.id

// Localized label for the "Mark as watched" action on a Continue watching card.
@Composable
internal fun markWatchedLabel(card: SampleCard): String {
    val episode = card.firstEpisode
    val kindEpisode = (card.kind as? SampleKind.Episode)?.episode
    val season = episode?.season ?: kindEpisode?.season
    val number = episode?.number ?: kindEpisode?.number
    if (season != null && number != null) {
        val res = if (season == 0) R.string.action_mark_specials_episode_watched else R.string.action_mark_episode_watched
        return stringResource(res, number)
    }
    return stringResource(SharedR.string.action_mark_watched)
}

// Computes where the hold menu panel sits beside the card on screen: prefers the right edge of the card, flips to
// the left edge when there is no room inside the right safe margin, and clamps vertically inside the safe area.
internal fun cardMenuOrigin(
    cardBounds: Rect,
    menuWidthPx: Int,
    menuHeightPx: Int,
    screenWidthPx: Int,
    screenHeightPx: Int,
    gapPx: Int,
    safeX: Int,
    safeY: Int,
): Pair<Int, Int> {
    val rightX = (cardBounds.right + gapPx).roundToInt()
    val leftX = (cardBounds.left - gapPx - menuWidthPx).roundToInt()
    val x = when {
        rightX + menuWidthPx <= screenWidthPx - safeX -> rightX
        leftX >= safeX -> leftX
        else -> (screenWidthPx - safeX - menuWidthPx).coerceAtLeast(safeX)
    }
    val top = cardBounds.top.roundToInt()
    val maxTop = (screenHeightPx - safeY - menuHeightPx).coerceAtLeast(safeY)
    val y = top.coerceIn(safeY, maxTop)
    return x to y
}

// Draws the TV action menu beside a still-bright Continue watching card over a 30% dim.
// First row (Details) takes focus on open; Back closes the menu and restores focus to the card.
@Composable
internal fun ContinueCardMenuOverlay(
    menu: ContinueCardMenuState,
    onDetails: (SampleCard) -> Unit,
    onMarkWatched: (SampleCard) -> Unit,
    onRemove: (SampleCard) -> Unit,
    onClose: (SampleCard) -> Unit,
) {
    val card = menu.openCard ?: return
    DimSideMenu()
    val density = LocalDensity.current
    val detailsLabel = stringResource(SharedR.string.action_details)
    val markLabel = markWatchedLabel(card)
    val removeLabel = stringResource(SharedR.string.action_remove_from_continue)
    val menuWidthPx = with(density) { CARD_MENU_WIDTH.tvDp.roundToPx() }
    val gapPx = with(density) { CARD_MENU_GAP.tvDp.roundToPx() }
    val safeX = with(density) { Tokens.sysSpaceInsetX.tvDp.roundToPx() }
    val safeY = with(density) { Tokens.sysSpaceInsetY.tvDp.roundToPx() }
    var origin by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(card) {
        withFrameNanos {}
        menu.detailsRow.requestFocus()
    }
    BackHandler { onClose(card) }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .onPreviewKeyEvent {
                if (menu.consumeHeldSelect(it.nativeKeyEvent)) {
                    true
                } else if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_BACK) {
                    onClose(card)
                    true
                } else {
                    false
                }
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(DIM)
                .clearAndSetSemantics {},
        )
        // Redraw the card still-bright above the dim.
        val bounds = menu.cardBounds
        if (bounds.width > 0f && bounds.height > 0f) {
            Box(
                Modifier
                    .offset(
                        x = ((bounds.left - origin.x) / density.density).dp,
                        y = ((bounds.top - origin.y) / density.density).dp,
                    )
                    .size(
                        width = (bounds.width / density.density).dp,
                        height = (bounds.height / density.density).dp,
                    )
                    .clearAndSetSemantics {},
            ) {
                HomeCard(card, wide = true, focused = true)
            }
        }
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
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(menuX, menuY)
                    }
                }
                .width(CARD_MENU_WIDTH.tvDp)
                .semantics { paneTitle = card.title }
                .clip(cornerShape(MENU_CORNERS))
                .background(OctaveColors.surfaceRaised)
                .focusProperties { onExit = { cancelFocusChange() } }
                .focusGroup()
                .padding(horizontal = MENU_PADDING, vertical = MENU_PADDING - RING_REACH),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP_PX.tvDp),
        ) {
            menu.errorMessage?.let { res ->
                Row(
                    Modifier
                        .padding(horizontal = Tokens.sysSpaceM.tvDp, vertical = RING_REACH)
                        .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                    horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceXs.tvDp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(SharedR.drawable.ic_alert, ALERT_ICON_SIZE, OctaveColors.textPrimary)
                    OctaveText(stringResource(res), OctaveType.meta, color = OctaveColors.textPrimary)
                }
            }
            Box(Modifier.padding(top = RING_REACH)) {
                MenuRow(
                    requester = menu.detailsRow,
                    spoken = detailsLabel,
                    onFocused = {},
                    onClick = { if (!menu.busy) onDetails(card) },
                ) {
                    OctaveText(detailsLabel, OctaveType.body)
                }
            }
            MenuRow(
                requester = menu.markRow,
                spoken = markLabel,
                onFocused = {},
                onClick = { if (!menu.busy) onMarkWatched(card) },
            ) {
                OctaveText(markLabel, OctaveType.body)
            }
            Box(Modifier.padding(bottom = RING_REACH)) {
                MenuRow(
                    requester = menu.removeRow,
                    spoken = removeLabel,
                    onFocused = {},
                    onClick = { if (!menu.busy) onRemove(card) },
                ) {
                    OctaveText(removeLabel, OctaveType.body)
                }
            }
        }
    }
}
