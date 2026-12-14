package dev.octave.tv.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.R
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sharedWords
import dev.octave.tv.title.LocalShownArea
import dev.octave.tv.title.MoreBelow
import dev.octave.tv.title.PageSheet
import dev.octave.tv.title.ShownArea
import dev.octave.tv.title.showsItemsIn
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.hangsOut
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.floor
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Settings: a side sheet at the right, a third of the screen (half from 130%), over the screen it was opened from,
// with no top bar. It shows one level at a time; directions and Select move only as
// SettingsState says. Presses wait until a new level is focused.
@Composable
internal fun SettingsPanel(state: SettingsState, choices: PlaybackChoices) {
    val openGate = rememberOpenGate()
    LaunchedEffect(state.levelsOpened) {
        state.focusHere()
        withFrameNanos {}
        openGate()
    }
    val (kicker, heading) = headings(state)
    // Focus stays in the panel, except into Sign out's question over it.
    PageSheet(true, heading, { !state.confirmingSignOut }, kicker, OctaveType.subheading, measured = true) {
        // The rows' words, the licence's and the chevron's sit on the heading's edge, their rings hanging out.
        Column(
            Modifier
                .weight(1f, fill = false)
                .hangsOut(ROW_PADDING_X)
                .onPreviewKeyEvent { event ->
                    // Settings acts as a key goes down; its release goes nowhere else.
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent event.key in KEYS
                    event.key in KEYS && state.press(event.key)
                },
        ) {
            Level(state, choices)
        }
    }
    if (state.confirmingSignOut) SignOutQuestion(state)
}

private val KEYS = setOf(
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
    Key.DirectionCenter, Key.Enter, Key.NumPadEnter,
)

// The heading names the level; above it, where the viewer came from: "Settings, About Octave".
@Composable
private fun headings(state: SettingsState): Pair<String?, String> {
    val settings = stringResource(SharedR.string.heading_settings)
    val group = stringResource(state.group.heading)
    val licences = stringResource(SharedR.string.settings_licences)
    return when (state.level) {
        Level.Groups -> null to settings
        Level.Settings -> settings to group
        Level.Choices -> twoFacts(settings, group) to settingName(state.focusedSetting)
        Level.Licences -> twoFacts(settings, group) to licences
        Level.Text -> twoFacts(twoFacts(settings, group), licences) to LICENCES[state.licence].name
    }
}

@Composable
private fun twoFacts(first: String, second: String): String = stringResource(R.string.format_two_facts, first, second)

@Composable
private fun ColumnScope.Level(state: SettingsState, choices: PlaybackChoices) {
    when (state.level) {
        Level.Groups -> Rows { state.groups.forEach { GroupRow(state, it) } }
        Level.Settings -> Rows { GroupSettings(state, choices) }
        Level.Choices -> Rows { SkipChoices(state, choices) }
        Level.Licences -> Rows { LicenceRows(state) }
        Level.Text -> LicenceText(state, LICENCES[state.licence])
    }
}

// Wide enough that no row's 48 dp touch target, which Android reports a 36 dp row at, reaches its neighbour's.
private val ROW_GAP = Tokens.sysSpaceM.tvDp

// Inside the ring, as a row's words are.
private val TEXT_PADDING_X = ROW_PADDING_X
private val TEXT_PADDING_Y = 14.tvDp

// Room inside the list's edges for the ring round its first and last rows.
private val RING_ROOM = (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp

// Scrolls the focused row into view with room past it, so the row next to it always shows a little: a row that lies
// wholly outside the list as it takes focus is missing from what accessibility services can see until the list has
// scrolled. The first and last rows stop at the list's ends.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberNextInView(): BringIntoViewSpec {
    val room = with(LocalDensity.current) { NEXT_ROOM.toPx() }
    return remember(room) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val above = offset - room
                val below = offset + size + room - containerSize
                if (above < 0f) return above
                if (below > 0f) return below.coerceAtMost(above)
                return 0f
            }
        }
    }
}

// Past the gap between rows, into the next row.
private val NEXT_ROOM = (Tokens.sysSpaceM + Tokens.sysSpaceL).tvDp

// The level's rows scroll to keep the focused one whole, with its ring, and show only whole rows, with a chevron
// while more follow.
@Composable
private fun ColumnScope.Rows(content: @Composable ColumnScope.() -> Unit) {
    val shown = remember { ShownArea() }
    val scroll = rememberScrollState()
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberNextInView(), LocalShownArea provides shown) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .showsItemsIn(shown, inset = with(LocalDensity.current) { RING_ROOM.roundToPx() })
                .verticalScroll(scroll, enabled = false)
                .padding(vertical = RING_ROOM),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
            content = content,
        )
    }
    if (scroll.maxValue > 0) MoreBelow(scroll.canScrollForward, Modifier.padding(start = TEXT_PADDING_X))
}

// A group, with what it holds under its name where the shared words say it.
@Composable
private fun GroupRow(state: SettingsState, group: Group) {
    val name = stringResource(group.heading)
    val help = if (group == Group.Playback) stringResource(SharedR.string.settings_playback_help) else null
    val spoken = listOfNotNull(name, help).joinToString(", ")
    SettingRow(state, group.name, name, Trailing.Opens, spoken, focusable = true, under = help)
}

@Composable
private fun GroupSettings(state: SettingsState, choices: PlaybackChoices) {
    state.group.settings.forEach { setting ->
        val name = rowName(state, setting)
        val trailing = trailingOf(setting, choices)
        val under = if (setting == Setting.MatchFrameRate) stringResource(R.string.settings_match_frame_rate_help) else null
        val spoken = listOfNotNull(spoken(name, trailing), under).joinToString(", ")
        // The skip step's name wraps to two lines in a third of the screen, a row of more than one line.
        SettingRow(state, setting.name, name, trailing, spoken, focusable = true, under = under, wholeTarget = setting == Setting.SkipStep)
    }
    if (!state.saveFailed) return
    val reason = sharedWords(SharedR.string.reason_octave_octave_failed_title)
    UnderTheList("$reason ${sharedWords(SharedR.string.reason_octave_octave_failed_body)}")
}

// The step in use is checked and focused; Select keeps a step and goes back, Back changes nothing.
@Composable
private fun SkipChoices(state: SettingsState, choices: PlaybackChoices) {
    SKIP_STEPS.forEach { seconds ->
        val words = sharedWords(SharedR.string.format_wait_seconds, "count" to seconds)
        val chosen = seconds == choices.skipStep
        SettingRow(
            state,
            "step-$seconds",
            words,
            Trailing.Choice(chosen),
            words,
            focusable = true,
            role = Role.RadioButton,
        )
    }
}

@Composable
private fun LicenceRows(state: SettingsState) {
    LICENCES.forEach { licence ->
        val spoken = "${licence.name}, ${licence.licence}"
        SettingRow(state, licence.name, licence.name, Trailing.Opens, spoken, true, under = licence.licence)
    }
}

// The account's row is the server's address.
// shortcut: jellyscale gives neither the server's nor the account's name, so "Signed in to {serverName} as
// {accountName}" waits for them; until then the row is the address alone.
@Composable
private fun rowName(state: SettingsState, setting: Setting): String {
    if (setting != Setting.Server) return settingName(setting)
    return state.account?.account?.address.orEmpty()
}

@Composable
internal fun settingName(setting: Setting): String = stringResource(
    when (setting) {
        Setting.Autoplay -> SharedR.string.settings_autoplay
        Setting.SkipStep -> SharedR.string.settings_skip_step
        Setting.MatchFrameRate -> R.string.settings_match_frame_rate
        Setting.Server -> SharedR.string.heading_account
        Setting.SignOut -> SharedR.string.action_sign_out
        Setting.ChangeServer -> SharedR.string.action_change_server
        Setting.Version -> SharedR.string.settings_version
        Setting.Licences -> SharedR.string.settings_licences
    },
)

@Composable
private fun trailingOf(setting: Setting, choices: PlaybackChoices): Trailing = when (setting) {
    Setting.Autoplay -> Trailing.Switch(choices.autoplay)
    Setting.MatchFrameRate -> Trailing.Switch(choices.matchFrameRate)
    Setting.SkipStep -> Trailing.Value(sharedWords(SharedR.string.format_wait_seconds, "count" to choices.skipStep), true)
    Setting.Server, Setting.SignOut, Setting.ChangeServer -> Trailing.None
    Setting.Version -> Trailing.Value(versionName(), false)
    Setting.Licences -> Trailing.Opens
}

// A switch says On or Off after its name; a value is read after it.
@Composable
private fun spoken(name: String, trailing: Trailing): String {
    val value = when (trailing) {
        is Trailing.Switch -> sharedWords(if (trailing.on) SharedR.string.state_on else SharedR.string.state_off)
        is Trailing.Value -> trailing.words
        Trailing.None, Trailing.Opens, is Trailing.Choice -> null
    }
    return listOfNotNull(name, value).joinToString(", ")
}

@Composable
private fun versionName(): String {
    val context = LocalContext.current
    return remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
}

// A licence's whole text, taking focus as one reading block with the ring. Up and Down scroll it by whole lines, a
// screenful less one line at a time, with a chevron while more follows.
@Composable
private fun ColumnScope.LicenceText(state: SettingsState, licence: Licence) {
    val context = LocalContext.current
    val text = remember(licence) { licenceText(context.assets, licence) }
    var focused by remember { mutableStateOf(false) }
    val lineHeight = with(LocalDensity.current) { OctaveType.body.fontSize.toPx() * OctaveType.body.lineHeight.value }
    OctaveText(
        text,
        OctaveType.body,
        Modifier
            .weight(1f, fill = false)
            .fillMaxWidth()
            .padding(vertical = RING_ROOM)
            .focusRequester(state.requester("text"))
            .onFocusChanged { focused = it.isFocused }
            .semantics { contentDescription = "${licence.name}, ${licence.licence}. $text" }
            .focusable()
            .focusRing(focused, OctaveColors.focusRing)
            .padding(horizontal = TEXT_PADDING_X, vertical = TEXT_PADDING_Y)
            .onSizeChanged { state.textStep = (floor(it.height / lineHeight) - 1f).coerceAtLeast(1f) * lineHeight }
            .verticalScroll(state.text, enabled = false),
        OctaveColors.textPrimary,
    )
    MoreBelow(state.text.canScrollForward, Modifier.padding(start = TEXT_PADDING_X))
}
