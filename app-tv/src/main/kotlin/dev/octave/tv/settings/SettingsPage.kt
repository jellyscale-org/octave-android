package dev.octave.tv.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.octave.tv.Account
import dev.octave.tv.CONTENT_START
import dev.octave.tv.R
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.GroundWordmark
import dev.octave.tv.signin.shownAddress
import dev.octave.tv.title.LocalShownArea
import dev.octave.tv.title.MoreBelow
import dev.octave.tv.title.ShownArea
import dev.octave.tv.title.showsItemsIn
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.flow.first
import kotlin.math.floor
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The page's places, in canvas pixels, as the Settings boards draw them.
private val TOP = 150.tvDp
private val SECTIONS_WIDTH = 520.tvDp
private val PANES_APART = 120.tvDp
private val CHOICES_WIDTH = 720.tvDp
private val UNDER_HEADING = 56.tvDp
private val SECTIONS_GAP = 8.tvDp
private val SWITCH_ABOVE = 40.tvDp
internal val NOTE_ABOVE = 32.tvDp
private val FACTS_GAP = 20.tvDp

// The boards' gap: a choice is its whole 48 dp touch target, so targets never meet.
internal val ROW_GAP = Tokens.sysSpaceXs.tvDp

// Room inside a list's edges for the ring round its first and last rows.
internal val RING_ROOM = (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp

private val HEADING = OctaveType.heading.copy(fontWeight = FontWeight.SemiBold)

// The contract version Octave speaks to the server.
private const val CONTRACT_VERSION = "v1"

// The jellyscale release the server says it runs: asked once About is first visited.
private sealed interface ServerRelease {
    data object Asking : ServerRelease

    data class Known(val release: String) : ServerRelease

    data object Unknown : ServerRelease
}

// Settings: its own page on the neutral ground with the faint wordmark, beside the rail with no button current. The
// sections at the left, the open one's choices at the right; directions and Select move only as SettingsState says.
// Presses wait until a new pane is focused. `account` is the account in use, whose server About names.
@Composable
internal fun SettingsPage(state: SettingsState, kept: () -> KeptChoices, account: Account?) {
    val choices = kept()
    val openGate = rememberOpenGate()
    val activeAccount = account?.active?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(state.panesOpened) {
        state.focusHere()
        withFrameNanos {}
        openGate()
    }
    LaunchedEffect(activeAccount) { state.bindAccount(activeAccount) }
    DisposableEffect(state) { onDispose { state.dispose() } }
    var pageOrigin by remember { mutableStateOf(Offset.Zero) }
    var pageSize by remember { mutableStateOf(IntSize.Zero) }
    // Leaving Settings before the server answers cancels the request.
    val release by produceState<ServerRelease>(ServerRelease.Asking, account) {
        snapshotFlow { state.section }.first { it == Section.About }
        value = account?.serverRelease()?.let(ServerRelease::Known) ?: ServerRelease.Unknown
    }
    // What the TV reports of its sound, asked as Settings opens and again each time Octave comes back to the front, as
    // the viewer may have changed the TV's sound settings meanwhile.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(state, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { state.readReport() }
    }
    val version = versionName()
    // Opaque, over the tab's screen, which keeps its place underneath.
    Box(
        Modifier
            .fillMaxSize()
            .background(OctaveColors.ground)
            .onGloballyPositioned {
                pageOrigin = it.positionInRoot()
                pageSize = it.size
            }
            .onPreviewKeyEvent { event ->
                // Settings acts as a key goes down; its release goes nowhere else.
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent event.key in KEYS
                event.key in KEYS && state.press(event.key)
            },
    ) {
        GroundWordmark()
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = CONTENT_START.tvDp, top = TOP, bottom = Tokens.sysSpaceInsetY.tvDp),
        ) {
            // Its line box is the heading role's own, as the boards set it, so the sections start where they draw.
            TightText(
                stringResource(SharedR.string.heading_settings),
                HEADING,
                Modifier.semantics { heading() },
                OctaveColors.textDisplay,
            )
            Row(Modifier.weight(1f, fill = false).padding(top = UNDER_HEADING - RING_ROOM)) {
                Column(Modifier.width(SECTIONS_WIDTH)) {
                    Rows(SECTIONS_GAP) { state.sections.forEach { Section(state, it, choices, version) } }
                }
                Column(Modifier.padding(start = PANES_APART).width(CHOICES_WIDTH)) {
                    Spacer(Modifier.height(RING_ROOM))
                    Pane(state, choices, release, version)
                }
            }
        }
        state.confirmingDevice?.let { device ->
            DeviceSignOutLayer(state, device, pageOrigin, pageSize)
        }
    }
}

private val KEYS = setOf(
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
    Key.DirectionCenter, Key.Enter, Key.NumPadEnter,
)

@Composable
private fun Section(state: SettingsState, section: Section, choices: KeptChoices, version: String) {
    val name = when (section) {
        Section.Playback -> stringResource(SharedR.string.heading_playback)
        Section.Sound -> stringResource(R.string.settings_sound)
        Section.SharedScreen -> stringResource(R.string.settings_shared_screen)
        Section.SignedInDevices -> stringResource(R.string.settings_signed_in_devices)
        Section.About -> stringResource(R.string.settings_about)
    }
    val value = when (section) {
        Section.Playback -> sharedWords(R.string.settings_skip_by, "count" to choices.skipStep)
        Section.Sound -> stringResource(soundValue(choices))
        Section.SharedScreen -> sharedScreenWords(state)
        Section.SignedInDevices -> signedInDevicesWords(state)
        Section.About -> sharedWords(R.string.settings_octave_version, "version" to version)
    }
    SectionRow(state, section, name, value)
}

@Composable
private fun signedInDevicesWords(state: SettingsState): String = when {
    state.devicesFailed -> stringResource(SharedR.string.info_unknown)
    !state.devicesLoaded || (state.devicesLoading && state.deviceRows.isEmpty()) -> stringResource(SharedR.string.state_loading)
    else -> sharedWords(R.string.settings_devices_count, "count" to state.deviceRows.size)
}

@Composable
private fun sharedScreenWords(state: SettingsState): String = stringResource(
    when {
        state.goesStraight -> R.string.settings_straight_this_account
        state.straightToAnother != null -> R.string.settings_straight_another_account
        else -> SharedR.string.settings_ask_each_time
    },
)

// The right of the page: the open section's choices, or a step deeper in About.
@Composable
private fun ColumnScope.Pane(state: SettingsState, choices: KeptChoices, release: ServerRelease, version: String) {
    when (state.pane) {
        Pane.Choices -> when (state.section) {
            Section.Playback -> PlaybackChoices(state, choices)
            Section.Sound -> SoundChoices(state, choices)
            Section.SharedScreen -> SharedScreenChoices(state)
            Section.SignedInDevices -> SignedInDevicesChoices(state)
            Section.About -> AboutChoices(state, release, version)
        }
        Pane.Licences -> {
            GroupLabel(stringResource(SharedR.string.settings_licences))
            Rows(ROW_GAP) {
                LICENCES.forEach { OpensRow(state, it.name, it.name, under = it.licence) }
            }
        }
        Pane.Text -> {
            val licence = LICENCES[state.licence]
            val context = LocalContext.current
            val text = remember(licence) { licenceText(context.assets, licence) }
            GroupLabel(licence.name)
            ReadingBlock(state, text, "${licence.name}, ${licence.licence}. $text")
        }
        Pane.Credits -> {
            val notice = stringResource(SharedR.string.credits_tmdb_notice)
            GroupLabel(stringResource(SharedR.string.settings_credits))
            ReadingBlock(state, notice, notice)
        }
    }
    if (state.saveFailed && state.pane == Pane.Choices) {
        val reason = sharedWords(SharedR.string.reason_octave_octave_failed_title)
        Spacer(Modifier.height(NOTE_ABOVE))
        UnderTheList("$reason ${sharedWords(SharedR.string.reason_octave_octave_failed_body)}")
    }
}

// The skip step, one choice of three, and before Android 12 the Match frame rate switch, set apart below.
@Composable
private fun ColumnScope.PlaybackChoices(state: SettingsState, choices: KeptChoices) {
    GroupLabel(stringResource(SharedR.string.settings_skip_step))
    Rows(ROW_GAP) {
        playbackChoices.forEach { choice ->
            when (choice) {
                is Choice.Step -> {
                    val words = sharedWords(SharedR.string.format_wait_seconds, "count" to choice.seconds)
                    ChoiceRow(state, choice, words, chosen = choice.seconds == choices.skipStep)
                }
                Choice.MatchFrameRate -> SwitchRow(
                    state,
                    choice,
                    stringResource(R.string.settings_match_frame_rate),
                    stringResource(R.string.settings_match_frame_rate_help),
                    choices.matchFrameRate,
                    Modifier.padding(top = SWITCH_ABOVE - ROW_GAP),
                )
                else -> Unit
            }
        }
    }
}

// Whether Octave opens on Choose an account or straight to this one, and what going straight shows. One choice for the
// whole TV: on an account the TV doesn't go straight to, the one it does shows checked below.
@Composable
private fun ColumnScope.SharedScreenChoices(state: SettingsState) {
    val straight = state.goesStraight
    val another = state.straightToAnother
    GroupLabel(stringResource(R.string.settings_when_octave_opens))
    Rows(ROW_GAP) {
        val ask = another == null && !straight
        ChoiceRow(state, Choice.AskEachTime, stringResource(SharedR.string.settings_ask_each_time), ask)
        ChoiceRow(state, Choice.GoStraight, stringResource(R.string.settings_go_straight_this_account), straight)
        another?.let { StraightToAnotherRow(state, shownAddress(it.server), it.signedInOnMillis) }
    }
    Note(stringResource(R.string.settings_shared_screen_help), Modifier.padding(top = NOTE_ABOVE - RING_ROOM))
}

// The versions as text, then Licenses and Credits, then who to give them to.
@Composable
private fun ColumnScope.AboutChoices(state: SettingsState, release: ServerRelease, version: String) {
    val server = when (release) {
        ServerRelease.Asking -> stringResource(SharedR.string.state_loading)
        is ServerRelease.Known -> sharedWords(R.string.about_server_release, "release" to release.release)
        ServerRelease.Unknown -> stringResource(SharedR.string.info_unknown)
    }
    Column(verticalArrangement = Arrangement.spacedBy(FACTS_GAP)) {
        Fact(stringResource(R.string.about_octave), version)
        Fact(stringResource(R.string.about_server), server)
        Fact(stringResource(R.string.about_contract), CONTRACT_VERSION)
    }
    Spacer(Modifier.height(SWITCH_ABOVE - RING_ROOM))
    Rows(ROW_GAP) {
        OpensRow(state, Choice.Licences.key, stringResource(SharedR.string.settings_licences))
        OpensRow(state, Choice.Credits.key, stringResource(SharedR.string.settings_credits))
    }
    Note(stringResource(R.string.about_help), Modifier.padding(top = NOTE_ABOVE - RING_ROOM))
}

@Composable
private fun versionName(): String {
    val context = LocalContext.current
    return remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
}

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

// A list of rows, scrolled to keep the focused one whole, with its ring, showing only whole rows, with a chevron
// while more follow.
@Composable
internal fun ColumnScope.Rows(gap: Dp, content: @Composable ColumnScope.() -> Unit) {
    val shown = remember { ShownArea() }
    val scroll = rememberScrollState()
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberNextInView(), LocalShownArea provides shown) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .showsItemsIn(shown, inset = with(LocalDensity.current) { RING_ROOM.roundToPx() })
                .verticalScroll(scroll, enabled = false)
                .padding(vertical = RING_ROOM),
            verticalArrangement = Arrangement.spacedBy(gap),
            content = content,
        )
    }
    if (scroll.maxValue > 0) MoreBelow(scroll.canScrollForward, Modifier.padding(start = ROW_PADDING_X))
}

// A text taking focus as one reading block with the ring. Up and Down scroll it by whole lines, a screenful less one
// line at a time, with a chevron while more follows.
@Composable
private fun ColumnScope.ReadingBlock(state: SettingsState, text: String, spoken: String) {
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
            .semantics { contentDescription = spoken }
            .focusable()
            .focusRing(focused, OctaveColors.focusRing)
            .padding(horizontal = ROW_PADDING_X, vertical = TEXT_PADDING_Y)
            .onSizeChanged { state.textStep = (floor(it.height / lineHeight) - 1f).coerceAtLeast(1f) * lineHeight }
            .verticalScroll(state.text, enabled = false),
        OctaveColors.textPrimary,
    )
    MoreBelow(state.text.canScrollForward, Modifier.padding(start = ROW_PADDING_X))
}

private val TEXT_PADDING_Y = 14.tvDp
