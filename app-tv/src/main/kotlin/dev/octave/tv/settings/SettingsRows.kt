package dev.octave.tv.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import dev.octave.tv.R
import dev.octave.tv.WordsBlock
import dev.octave.tv.accounts.ProfileDisc
import dev.octave.tv.grid.Icon
import dev.octave.tv.rememberPatienceElapsed
import dev.octave.tv.sharedWords
import dev.octave.tv.title.LocalShownArea
import dev.octave.tv.title.drawnOnlyWhole
import dev.octave.tv.title.scaled
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR

// The page's sizes, in canvas pixels where no token holds them, as the Settings boards draw them.
internal val ROW_PADDING_X = 24.tvDp
internal val SECTION_PADDING_X = 32.tvDp
private val SECTION_PADDING_Y = 12.tvDp
private val SECTION_MIN = 92.tvDp

// A choice is 96 tall, its whole 48 dp touch target, so the ring is round all that can be pressed.
private val CHOICE_MIN = 96.tvDp
private val MENU_OPTION_MIN = 72.tvDp
private val SWITCH_PADDING_Y = 16.tvDp
private val WORDS_GAP = 4.tvDp
private val TRAILING_GAP = 16.tvDp
private const val ICON = 32
private val ALERT = 28.tvDp
private val ALERT_GAP = 8.tvDp
private val VALUE_BLOCK = 240.tvDp
private const val STRAIGHT_DISC = 56

// The switch: a full-round track with its knob inset, the knob at the right while on.
private const val SWITCH_WIDTH = 80
private const val SWITCH_HEIGHT = 48
private const val KNOB = 36
private const val KNOB_INSET = 6

// The knob on a switch that is on, whose track is filled in the text tone.
private val ON_LIGHT = Color(0xFF101010)

// The current item's tone: the text tone at 12%, over whatever the open section stands on.
private const val CURRENT_ITEM_INK = 0.12f

private val CHOSEN = OctaveType.body.copy(fontWeight = FontWeight.SemiBold)

// A section's name over its value, set closer than body text, as the boards set them, so a section is 88 tall.
private val SECTION_NAME = OctaveType.body.copy(lineHeight = 1.2.em)
private val SECTION_OPEN = CHOSEN.copy(lineHeight = 1.2.em)
private val SECTION_VALUE = OctaveType.meta.copy(lineHeight = 1.2.em)

// Where focus is, as each row reports it, so the row draws its ring.
@Composable
private fun Modifier.settingsRow(
    state: SettingsState,
    key: String,
    spoken: String,
    role: Role,
    chosen: Boolean?,
    corner: Dp,
    onFocus: (Boolean) -> Unit,
    focused: Boolean,
    // Said again as it changes, without being asked: what became of a choice.
    announced: Boolean = false,
    // The remote's Select comes through the page's own key handling; this is for accessibility services.
    onClick: () -> Unit = { state.press(Key.DirectionCenter) },
): Modifier = this
    .fillMaxWidth()
    .drawnOnlyWhole()
    .focusRequester(state.requester(key))
    .onFocusChanged { onFocus(it.isFocused) }
    .clickable(interactionSource = null, indication = null, role = role, onClick = onClick)
    // After the click, so a row keeps its state and actions and is read as one, by its name first.
    .clearAndSetSemantics {
        contentDescription = spoken
        this.role = role
        if (chosen != null) selected = chosen
        if (announced) liveRegion = LiveRegionMode.Assertive
    }
    .focusRing(focused, OctaveColors.focusRing, corner)

// A section at the left: its name over its value, on one line or with `under` on two; the open one on the current
// item's tone. While its value is on its way it has none, and a block stands in for it.
@Composable
internal fun SectionRow(state: SettingsState, section: Section, name: String, value: String?, under: String? = null) {
    var focused by remember { mutableStateOf(false) }
    val open = state.section == section
    val spoken = listOfNotNull(name, value ?: stringResource(SharedR.string.state_loading), under).joinToString(", ")
    val ground = if (open) OctaveColors.textPrimary.copy(alpha = CURRENT_ITEM_INK) else Color.Transparent
    Column(
        Modifier
            .settingsRow(state, sectionKey(section), spoken, Role.Tab, open, CORNER, { focused = it }, focused)
            .background(ground, cornerShape(CORNER))
            .heightIn(min = SECTION_MIN)
            .padding(horizontal = SECTION_PADDING_X, vertical = SECTION_PADDING_Y),
        verticalArrangement = Arrangement.spacedBy(WORDS_GAP, Alignment.CenterVertically),
    ) {
        TightText(name, if (open) SECTION_OPEN else SECTION_NAME, color = OctaveColors.textPrimary)
        if (value == null) return@Column ValueBlock()
        TightText(value, SECTION_VALUE, color = OctaveColors.textSecondary)
        under?.let { TightText(it, SECTION_VALUE, color = OctaveColors.textSecondary) }
    }
}

// Stands in the value's line, in the room the line takes.
@Composable
private fun ValueBlock() {
    Box(contentAlignment = Alignment.CenterStart) {
        TightText("", SECTION_VALUE)
        if (rememberPatienceElapsed()) WordsBlock(SECTION_VALUE, VALUE_BLOCK)
    }
}

// One of several choices: the one in use in SemiBold with a check at the right, and where it has one, what it does
// beneath.
@Composable
internal fun ChoiceRow(state: SettingsState, choice: Choice, name: String, chosen: Boolean, under: String? = null) {
    var focused by remember { mutableStateOf(false) }
    val spoken = listOfNotNull(name, under).joinToString(", ")
    Row(
        Modifier
            .settingsRow(state, choice.key, spoken, Role.RadioButton, chosen, CORNER, { focused = it }, focused)
            .heightIn(min = CHOICE_MIN)
            .padding(horizontal = ROW_PADDING_X, vertical = if (under == null) 0.dp else 8.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WORDS_GAP)) {
            if (under == null) {
                OctaveText(name, if (chosen) CHOSEN else OctaveType.body, color = OctaveColors.textPrimary)
            } else {
                TightText(name, if (chosen) SECTION_OPEN else SECTION_NAME, color = OctaveColors.textPrimary)
                TightText(under, SECTION_VALUE, color = OctaveColors.textSecondary)
            }
        }
        if (!chosen) return@Row
        Icon(SharedR.drawable.ic_check, scaled(ICON), OctaveColors.textPrimary, Modifier.padding(start = TRAILING_GAP))
    }
}

// The profile the whole TV goes straight to, when it isn't the one in use: its disc and "Go straight to" its name,
// checked, or without its name until its account's profiles have been read. Choosing it changes nothing.
@Composable
internal fun StraightToAnotherRow(state: SettingsState) {
    var focused by remember { mutableStateOf(false) }
    val choice = Choice.StraightToAnother
    val another = state.straightProfile
    val name = state.straightName
    val words = name?.let { stringResource(R.string.settings_go_straight_to, it) }
        ?: stringResource(R.string.settings_go_straight_to_another)
    Row(
        Modifier
            .settingsRow(state, choice.key, words, Role.RadioButton, true, CORNER, { focused = it }, focused)
            .heightIn(min = CHOICE_MIN)
            .padding(horizontal = ROW_PADDING_X, vertical = SECTION_PADDING_Y),
        horizontalArrangement = Arrangement.spacedBy(TRAILING_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (another != null && name != null) ProfileDisc(name, another.profile.id, STRAIGHT_DISC)
        TightText(words, SECTION_OPEN, Modifier.weight(1f), OctaveColors.textPrimary, maxLines = 1)
        Icon(SharedR.drawable.ic_check, scaled(ICON), OctaveColors.textPrimary)
    }
}

// A row that opens a step deeper, or a menu beside it: its name, what it holds beneath where it says, and the caret at
// the right. `failed` says why its last choice isn't there, beneath the name.
@Composable
internal fun OpensRow(
    state: SettingsState,
    key: String,
    name: String,
    under: String? = null,
    spoken: String = listOfNotNull(name, under).joinToString(", "),
    failed: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .onGloballyPositioned { state.rowBounds[key] = it.boundsInRoot() }
            .settingsRow(state, key, spoken, Role.Button, null, CORNER, { focused = it }, focused, announced = failed)
            .heightIn(min = CHOICE_MIN)
            .padding(horizontal = ROW_PADDING_X, vertical = if (under == null) 0.dp else SECTION_PADDING_Y),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WORDS_GAP)) {
            OctaveText(name, OctaveType.body, color = OctaveColors.textPrimary)
            when {
                under == null -> Unit
                failed -> FailedLine(under)
                else -> OctaveText(under, OctaveType.meta, color = OctaveColors.textSecondary)
            }
        }
        Icon(SharedR.drawable.ic_next, scaled(ICON), OctaveColors.textSecondary, Modifier.padding(start = TRAILING_GAP))
    }
}

// What went wrong with a row's last action, in place of the words beneath its name.
@Composable
internal fun FailedLine(words: String, modifier: Modifier = Modifier) {
    Row(modifier, Arrangement.spacedBy(ALERT_GAP), Alignment.CenterVertically) {
        Icon(SharedR.drawable.ic_alert, ALERT, OctaveColors.textPrimary)
        OctaveText(words, OctaveType.meta, color = OctaveColors.textPrimary)
    }
}

// One of a menu's choices: the one in use in SemiBold with a check at the right.
@Composable
internal fun MenuOption(state: SettingsState, key: String, name: String, chosen: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier
            .settingsRow(state, key, name, Role.RadioButton, chosen, CORNER, { focused = it }, focused, onClick = onClick)
            .heightIn(min = MENU_OPTION_MIN)
            .padding(horizontal = ROW_PADDING_X, vertical = WORDS_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OctaveText(name, if (chosen) CHOSEN else OctaveType.body, Modifier.weight(1f), OctaveColors.textPrimary)
        if (!chosen) return@Row
        Icon(SharedR.drawable.ic_check, scaled(ICON), OctaveColors.textPrimary, Modifier.padding(start = TRAILING_GAP))
    }
}

// A switch row: the name over what it does at the left, if it says anything, the switch at the right. It says On or Off
// after its name.
@Composable
internal fun SwitchRow(
    state: SettingsState,
    choice: Choice,
    name: String,
    help: String?,
    on: Boolean,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val inView = remember { BringIntoViewRequester() }
    // A line beneath the name makes the row taller where it stands: bring the whole of it into view again.
    LaunchedEffect(help != null) {
        if (!focused) return@LaunchedEffect
        withFrameNanos {}
        inView.bringIntoView()
    }
    val word = sharedWords(if (on) SharedR.string.state_on else SharedR.string.state_off)
    val spoken = listOfNotNull(name, word, help).joinToString(", ")
    Row(
        modifier
            .bringIntoViewRequester(inView)
            .settingsRow(state, choice.key, spoken, Role.Switch, null, CORNER, { focused = it }, focused)
            .heightIn(min = CHOICE_MIN)
            .padding(horizontal = ROW_PADDING_X, vertical = SWITCH_PADDING_Y),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WORDS_GAP)) {
            OctaveText(name, OctaveType.body, color = OctaveColors.textPrimary)
            help?.let { OctaveText(it, OctaveType.meta, color = OctaveColors.textSecondary) }
        }
        Switch(on, Modifier.padding(start = TRAILING_GAP))
    }
}

// On is the text tone, never rose: rose is focus and place.
@Composable
private fun Switch(on: Boolean, modifier: Modifier) {
    val colors = OctaveColors
    val track = if (on) colors.textPrimary else colors.surfaceControl
    val knob = if (on) ON_LIGHT else colors.textPrimary
    Box(
        modifier
            .size(scaled(SWITCH_WIDTH), scaled(SWITCH_HEIGHT))
            .background(track, CircleShape)
            .padding(horizontal = scaled(KNOB_INSET)),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(scaled(KNOB)).background(knob, CircleShape))
    }
}

// The label over a section's choices, 16 above the first row's top, past the room its list keeps for the ring.
@Composable
internal fun GroupLabel(words: String, modifier: Modifier = Modifier) {
    OctaveText(
        words,
        OctaveType.label,
        modifier
            .padding(start = ROW_PADDING_X, end = ROW_PADDING_X, bottom = 8.tvDp)
            .drawnOnlyWhole()
            .semantics { heading() },
        OctaveColors.textSecondary,
    )
}

// Secondary words under the choices.
@Composable
internal fun Note(words: String, modifier: Modifier = Modifier) {
    OctaveText(
        words,
        OctaveType.meta,
        modifier.padding(horizontal = ROW_PADDING_X).drawnOnlyWhole(),
        OctaveColors.textSecondary,
    )
}

// The list's last focusable row and the note beneath it: scrolling draws the note whole or not at all, and brings the
// note fully into view when that row takes focus.
@Composable
internal fun LastRowWithNote(note: String, topGap: Dp = NOTE_ABOVE, row: @Composable () -> Unit) {
    val whole = remember { BringIntoViewRequester() }
    val shown = LocalShownArea.current
    var focused by remember { mutableStateOf(false) }
    var rowTop by remember { mutableFloatStateOf(0f) }
    var noteBottom by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(focused) {
        if (!focused) return@LaunchedEffect
        withFrameNanos {}
        val area = shown?.bounds ?: return@LaunchedEffect
        if (noteBottom == 0f) return@LaunchedEffect
        if (noteBottom > area.bottom + 1f || rowTop < area.top - 1f) whole.bringIntoView()
    }
    Column(
        Modifier
            .bringIntoViewRequester(whole)
            .onFocusChanged { focused = it.hasFocus },
    ) {
        Box(Modifier.onGloballyPositioned { rowTop = it.positionInRoot().y }) { row() }
        Note(
            note,
            Modifier
                .padding(top = topGap)
                .onGloballyPositioned { noteBottom = it.positionInRoot().y + it.size.height },
        )
    }
}

// A fact as text, taking no focus: its label, then its value, on one baseline, set as close as a section's words.
@Composable
internal fun Fact(label: String, value: String) {
    Row(Modifier.padding(horizontal = ROW_PADDING_X).drawnOnlyWhole().semantics(mergeDescendants = true) {}) {
        val labelWidth = Modifier.width(scaled(FACT_LABEL))
        TightText(label, SECTION_VALUE, labelWidth.alignByBaseline(), OctaveColors.textSecondary)
        TightText(value, SECTION_NAME, Modifier.alignByBaseline(), OctaveColors.textPrimary, maxLines = 1)
    }
}

private const val FACT_LABEL = 150

// Why a choice wasn't kept, under the choices.
@Composable
internal fun UnderTheList(words: String) {
    Row(
        Modifier.padding(horizontal = ROW_PADDING_X).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(TRAILING_GAP),
    ) {
        Icon(SharedR.drawable.ic_alert, scaled(ICON), OctaveColors.textAccent)
        OctaveText(words, OctaveType.body, color = OctaveColors.textPrimary)
    }
}

private val CORNER = 12.tvDp
