package dev.octave.tv.title

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import dev.octave.tv.KeyGate
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// About and the episode menu are wider than Settings' third of the screen (the TV supplement, FP8 and SP12).
internal const val WIDE_SHEET = 704

private val ACTION_PADDING_X = 20.tvDp

// What a title's menus offer, each in its shared words.
// shortcut: Remove from Continue watching and Clear your place are left out until the server has place actions; add
// them in the title menu's order then.
internal enum class SheetAction(@StringRes val words: Int) {
    Play(SharedR.string.action_play),
    Resume(SharedR.string.action_resume),
    MarkWatched(SharedR.string.action_mark_watched),
    MarkNotWatched(SharedR.string.action_mark_not_watched),
    StartOver(SharedR.string.action_start_over),
    EpisodePage(SharedR.string.action_episode_page),
}

// A second line under an action, such as Start over's "2 h 28 min, ends at 00:08", with its words in full for a
// screen reader.
internal class SheetDetail(val words: String, val spoken: String)

// A side sheet of actions: closed while it offers none. It is drawn once opened, and presses wait until the action
// it opens on has focus. Up and Down move along it and stop at its ends.
internal class ActionSheet(private val gate: KeyGate) {
    var actions: List<SheetAction> by mutableStateOf(emptyList())
        private set

    // Counts the openings, so each one focuses its first action once drawn.
    var opened by mutableIntStateOf(0)
        private set

    val open: Boolean get() = actions.isNotEmpty()

    private val requesters = mutableMapOf<SheetAction, FocusRequester>()
    private var at = 0
    private var focusOn: SheetAction? = null

    fun requester(action: SheetAction): FocusRequester = requesters.getOrPut(action) { FocusRequester() }

    // Opens, or offers another set of actions, on its first action or on `focus`.
    fun show(offered: List<SheetAction>, focus: SheetAction? = null) {
        if (offered.isEmpty()) return
        actions = offered
        focusOn = focus?.takeIf { it in offered } ?: offered.first()
        at = offered.indexOf(focusOn)
        opened++
        gate.close()
    }

    fun focusOpening() {
        focusOn?.let { requester(it).requestFocus() }
    }

    fun focused(action: SheetAction) {
        at = actions.indexOf(action)
    }

    fun press(key: Key) {
        val step = when (key) {
            Key.DirectionUp -> -1
            Key.DirectionDown -> 1
            else -> return
        }
        actions.getOrNull(at + step)?.let { requester(it).requestFocus() }
    }

    fun close() {
        actions = emptyList()
    }
}

// The sheet over the page: its heading, what `header` shows above the actions, then the actions. `onAction` acts on
// the one chosen.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ActionSheetLayer(
    sheet: ActionSheet,
    heading: String,
    kicker: String? = null,
    headingStyle: TextStyle = OctaveType.subheading,
    width: Int = Tokens.sysSizeSheetWidth,
    underHeading: String? = null,
    header: @Composable ColumnScope.() -> Unit = {},
    detail: @Composable (SheetAction) -> SheetDetail? = { null },
    onAction: (SheetAction) -> Unit,
) {
    val openGate = rememberOpenGate()
    LaunchedEffect(sheet.opened) {
        if (!sheet.open) return@LaunchedEffect
        sheet.focusOpening()
        withFrameNanos {}
        openGate()
    }
    if (!sheet.open) return
    PageSheet(true, heading, { sheet.open }, kicker, headingStyle, width, underHeading, measured = true) {
        // Where it is taller than the screen, as at large text, it scrolls to keep the focused action whole, and
        // shows only whole items.
        val shown = remember { ShownArea() }
        CompositionLocalProvider(
            LocalBringIntoViewSpec provides rememberRingInView(),
            LocalShownArea provides shown,
        ) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .showsItemsIn(shown)
                    .verticalScroll(rememberScrollState(), enabled = false)
                    .padding(vertical = SHEET_RING_ROOM),
            ) {
                header()
                // Wide enough apart that no action's 48 dp touch target reaches its neighbour's.
                Column(verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceM.tvDp)) {
                    sheet.actions.forEach { action -> SheetActionRow(sheet, action, detail(action)) { onAction(action) } }
                }
            }
        }
    }
}

// The action's words, and under them its detail where it has one; a screen reader hears both.
@Composable
private fun SheetActionRow(sheet: ActionSheet, action: SheetAction, detail: SheetDetail?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val height = if (isLargeText()) Tokens.sysLargeTextControl else Tokens.sysSizeTargetMin
    val words = stringResource(action.words)
    val spoken = detail?.let { twoFacts(words, it.spoken) }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = height.tvDp)
            .drawnOnlyWhole()
            .focusRequester(sheet.requester(action))
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) sheet.focused(action)
            }
            .semantics { spoken?.let { contentDescription = it } }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .focusRing(focused, OctaveColors.focusRing)
            .wrapContentHeight()
            .padding(horizontal = ACTION_PADDING_X),
    ) {
        OctaveText(words, OctaveType.label)
        detail?.let { OctaveText(it.words, OctaveType.time, color = OctaveColors.textSecondary) }
    }
}
