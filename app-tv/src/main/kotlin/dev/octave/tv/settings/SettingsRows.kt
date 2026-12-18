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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import dev.octave.tv.R
import dev.octave.tv.accounts.AccountDisc
import dev.octave.tv.accounts.signedInOn
import dev.octave.tv.grid.Icon
import dev.octave.tv.sharedWords
import dev.octave.tv.title.drawnOnlyWhole
import dev.octave.tv.title.scaled
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR

// The page's sizes, in canvas pixels where no token holds them, as the Settings boards draw them.
internal val ROW_PADDING_X = 24.tvDp
private val SECTION_PADDING_X = 32.tvDp
private val SECTION_PADDING_Y = 10.tvDp
private val SECTION_MIN = 88.tvDp

// A choice is 96 tall, its whole 48 dp touch target, so the ring is round all that can be pressed.
private val CHOICE_MIN = 96.tvDp
private val SWITCH_PADDING_Y = 16.tvDp
private val WORDS_GAP = 4.tvDp
private val TRAILING_GAP = 16.tvDp
private const val ICON = 32

// The switch: a full-round track with its knob inset, the knob at the right while on.
private const val SWITCH_WIDTH = 80
private const val SWITCH_HEIGHT = 48
private const val KNOB = 36
private const val KNOB_INSET = 6

// On the open section's pill, filled in the text tone, its words are dark.
private val ON_LIGHT = Color(0xFF101010)
private val ON_LIGHT_SECONDARY = Color(0xFF45433F)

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
): Modifier = this
    .fillMaxWidth()
    .drawnOnlyWhole()
    .focusRequester(state.requester(key))
    .onFocusChanged { onFocus(it.isFocused) }
    // The remote's Select comes through the page's own key handling; this is for accessibility services.
    .clickable(interactionSource = null, indication = null, role = role) { state.press(Key.DirectionCenter) }
    // After the click, so a row keeps its state and actions and is read as one, by its name first.
    .clearAndSetSemantics {
        contentDescription = spoken
        this.role = role
        if (chosen != null) selected = chosen
    }
    .focusRing(focused, OctaveColors.focusRing, corner)

// A section at the left: its name over its value; the open one a pill filled in the text tone.
@Composable
internal fun SectionRow(state: SettingsState, section: Section, name: String, value: String) {
    var focused by remember { mutableStateOf(false) }
    val open = state.section == section
    val nameColor = if (open) ON_LIGHT else OctaveColors.textPrimary
    val valueColor = if (open) ON_LIGHT_SECONDARY else OctaveColors.textSecondary
    val pill = if (open) OctaveColors.textPrimary else Color.Transparent
    Column(
        Modifier
            .settingsRow(state, sectionKey(section), "$name, $value", Role.Tab, open, PILL, { focused = it }, focused)
            .background(pill, CircleShape)
            .heightIn(min = SECTION_MIN)
            .padding(horizontal = SECTION_PADDING_X, vertical = SECTION_PADDING_Y),
        verticalArrangement = Arrangement.spacedBy(WORDS_GAP, Alignment.CenterVertically),
    ) {
        TightText(name, if (open) SECTION_OPEN else SECTION_NAME, color = nameColor)
        TightText(value, SECTION_VALUE, color = valueColor)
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
            .padding(horizontal = ROW_PADDING_X, vertical = if (under == null) 0.dp else SECTION_PADDING_Y),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WORDS_GAP)) {
            OctaveText(name, if (chosen) CHOSEN else OctaveType.body, color = OctaveColors.textPrimary)
            under?.let { OctaveText(it, OctaveType.meta, color = OctaveColors.textSecondary) }
        }
        if (!chosen) return@Row
        Icon(SharedR.drawable.ic_check, scaled(ICON), OctaveColors.textPrimary, Modifier.padding(start = TRAILING_GAP))
    }
}

// The account the whole TV goes straight to, when it isn't the one in use: its disc, "Go straight to" its address, and
// the day it was signed in beneath, checked. Choosing it changes nothing.
@Composable
internal fun StraightToAnotherRow(state: SettingsState, address: String, signedInOnMillis: Long) {
    var focused by remember { mutableStateOf(false) }
    val choice = Choice.StraightToAnother
    val name = stringResource(R.string.settings_go_straight_to, address)
    val signedIn = stringResource(R.string.account_signed_in_on, signedInOn(signedInOnMillis))
    Row(
        Modifier
            .settingsRow(state, choice.key, "$name, $signedIn", Role.RadioButton, true, CORNER, { focused = it }, focused)
            .heightIn(min = CHOICE_MIN)
            .padding(horizontal = ROW_PADDING_X, vertical = SECTION_PADDING_Y),
        horizontalArrangement = Arrangement.spacedBy(TRAILING_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccountDisc(address, signedInOnMillis)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WORDS_GAP)) {
            TightText(name, SECTION_OPEN, color = OctaveColors.textPrimary, maxLines = 1)
            TightText(signedIn, SECTION_VALUE, color = OctaveColors.textSecondary, maxLines = 1)
        }
        Icon(SharedR.drawable.ic_check, scaled(ICON), OctaveColors.textPrimary)
    }
}

// A row that opens a step deeper: its name, what it holds beneath where it says, and the caret at the right.
@Composable
internal fun OpensRow(state: SettingsState, key: String, name: String, under: String? = null) {
    var focused by remember { mutableStateOf(false) }
    val spoken = listOfNotNull(name, under).joinToString(", ")
    Row(
        Modifier
            .settingsRow(state, key, spoken, Role.Button, null, CORNER, { focused = it }, focused)
            .heightIn(min = CHOICE_MIN)
            .padding(horizontal = ROW_PADDING_X, vertical = if (under == null) 0.dp else SECTION_PADDING_Y),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(WORDS_GAP)) {
            OctaveText(name, OctaveType.body, color = OctaveColors.textPrimary)
            under?.let { OctaveText(it, OctaveType.meta, color = OctaveColors.textSecondary) }
        }
        Icon(SharedR.drawable.ic_next, scaled(ICON), OctaveColors.textSecondary, Modifier.padding(start = TRAILING_GAP))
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
internal fun GroupLabel(words: String) {
    OctaveText(
        words,
        OctaveType.label,
        Modifier.padding(start = ROW_PADDING_X, end = ROW_PADDING_X, bottom = 8.tvDp).semantics { heading() },
        OctaveColors.textSecondary,
    )
}

// Secondary words under the choices.
@Composable
internal fun Note(words: String, modifier: Modifier = Modifier) {
    OctaveText(words, OctaveType.meta, modifier.padding(horizontal = ROW_PADDING_X), OctaveColors.textSecondary)
}

// A fact as text, taking no focus: its label, then its value, on one baseline, set as close as a section's words.
@Composable
internal fun Fact(label: String, value: String) {
    Row(Modifier.padding(horizontal = ROW_PADDING_X).semantics(mergeDescendants = true) {}) {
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

// Wider than any row is tall, so the ring is as round as the pill.
private val PILL = 999.dp
