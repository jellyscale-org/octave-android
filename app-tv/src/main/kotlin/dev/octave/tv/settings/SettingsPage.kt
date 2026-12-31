package dev.octave.tv.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.octave.tv.AccountChoices
import dev.octave.tv.CONTENT_START
import dev.octave.tv.R
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sharedWords
import dev.octave.tv.signin.GroundWordmark
import dev.octave.tv.title.LocalShownArea
import dev.octave.tv.title.MoreBelow
import dev.octave.tv.title.ShownArea
import dev.octave.tv.title.showsItemsIn
import dev.octave.tv.ui.theme.FOCUS_RING_REACH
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
private val TOP = 97.tvDp
private val SECTIONS_WIDTH = 520.tvDp
private val PANES_APART = 120.tvDp
private val CHOICES_WIDTH = 720.tvDp
private val UNDER_HEADING = 43.tvDp
private val SWITCH_ABOVE = 40.tvDp
internal val NOTE_ABOVE = 32.tvDp
private val FACTS_GAP = 20.tvDp

// The boards' gap: a choice is its whole 48 dp touch target, so targets never meet.
internal val ROW_GAP = Tokens.sysSpaceXs.tvDp

// Room inside a list's edges for the ring round its first and last rows.
internal val RING_ROOM = FOCUS_RING_REACH.tvDp

private val HEADING = OctaveType.heading.copy(fontWeight = FontWeight.SemiBold)

// The contract version Octave speaks to the server.
private const val CONTRACT_VERSION = "v1"

// The jellyscale release the server says it runs: asked once About is first visited.
private sealed interface ServerRelease {
    data object Asking : ServerRelease

    data class Known(val release: String) : ServerRelease

    data object Unknown : ServerRelease
}

// Settings: its own page on the neutral ground with the faint wordmark, beside the menu with Settings current. The
// sections at the left, the open one's choices at the right; directions and Select move only as SettingsState says.
// Presses wait until a new pane is focused. `account` holds the account in use, whose server About names.
@Composable
internal fun SettingsPage(state: SettingsState, kept: () -> KeptChoices, account: AccountChoices?) {
    val choices = kept()
    val openGate = rememberOpenGate()
    val activeAccount = account?.account?.active?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(state.panesOpened) {
        state.focusHere()
        withFrameNanos {}
        openGate()
    }
    LaunchedEffect(activeAccount) { state.bindAccount(activeAccount) }
    DisposableEffect(state) { onDispose { state.dispose() } }
    var pageOrigin by remember { mutableStateOf(Offset.Zero) }
    // Leaving Settings before the server answers cancels the request.
    val release by produceState<ServerRelease>(ServerRelease.Asking, account?.account) {
        snapshotFlow { state.section }.first { it == Section.About }
        value = account?.account?.serverRelease()?.let(ServerRelease::Known) ?: ServerRelease.Unknown
    }
    ReadsTvSound(state)
    val version = versionName()
    // Opaque, over the tab's screen, which keeps its place underneath.
    Box(
        Modifier
            .fillMaxSize()
            .background(OctaveColors.ground)
            .onGloballyPositioned { pageOrigin = it.positionInRoot() }
            .onFocusChanged { state.hasFocus = it.hasFocus }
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
                Box(Modifier.width(SECTIONS_WIDTH)) { Sections(state, choices, version) }
                Column(Modifier.padding(start = PANES_APART).width(CHOICES_WIDTH)) {
                    // Panes whose first item scrolls inside Rows already leave room above it for the ring.
                    val scrollsTop = (state.pane == Pane.Choices && state.section != Section.Sound &&
                        state.section != Section.SharedScreen && state.section != Section.SignedInDevices &&
                        state.section != Section.Account) ||
                        state.pane == Pane.SkipStep || state.pane == Pane.PictureLimit || state.pane == Pane.Licences
                    if (!scrollsTop) Spacer(Modifier.height(RING_ROOM))
                    Pane(state, choices, release, version)
                }
            }
        }
        state.confirmingDevice?.let { device -> DeviceSignOutLayer(state, device, pageOrigin) }
        state.languageMenu?.let { menu -> LanguageMenuLayer(state, menu, pageOrigin) }
    }
}

private val KEYS = setOf(
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
    Key.DirectionCenter, Key.Enter, Key.NumPadEnter,
)

// The right of the page: the open section's choices, or a step deeper in About.
@Composable
private fun ColumnScope.Pane(state: SettingsState, choices: KeptChoices, release: ServerRelease, version: String) {
    when (state.pane) {
        Pane.Choices -> when (state.section) {
            Section.Languages -> LanguagesChoices(state)
            Section.Playback -> PlaybackChoices(state, choices)
            Section.Sound -> SoundChoices(state, choices)
            Section.SharedScreen -> SharedScreenChoices(state)
            Section.SignedInDevices -> SignedInDevicesChoices(state)
            Section.Account -> AccountSectionChoices(state)
            Section.About -> AboutChoices(state, release, version)
        }
        Pane.SkipStep -> SkipStepChoices(state, choices)
        Pane.PictureLimit -> PictureLimitChoices(state, choices)
        Pane.Licences -> {
            Rows(ROW_GAP) {
                GroupLabel(stringResource(SharedR.string.settings_licences))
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

// A short list of Playback's settings, one row each; before Android 12 Match frame rate sits between the two.
@Composable
private fun ColumnScope.PlaybackChoices(state: SettingsState, choices: KeptChoices) {
    Rows(ROW_GAP) {
        playbackChoices.forEach { choice ->
            when (choice) {
                Choice.SkipStep -> OpensRow(
                    state,
                    choice.key,
                    stringResource(SharedR.string.settings_skip_step),
                    under = sharedWords(SharedR.string.format_wait_seconds, "count" to choices.skipStep),
                )
                Choice.MatchFrameRate -> SwitchRow(
                    state,
                    choice,
                    stringResource(R.string.settings_match_frame_rate),
                    stringResource(R.string.settings_match_frame_rate_help),
                    choices.matchFrameRate,
                )
                Choice.PictureLimit -> OpensRow(
                    state,
                    choice.key,
                    stringResource(SharedR.string.settings_picture_limit),
                    under = limitName(choices.pictureLimit),
                )
                else -> Unit
            }
        }
    }
}

// The skip step's choices, one choice of three.
@Composable
private fun ColumnScope.SkipStepChoices(state: SettingsState, choices: KeptChoices) {
    Rows(ROW_GAP) {
        GroupLabel(stringResource(SharedR.string.settings_skip_step))
        skipStepChoices.forEach { choice ->
            val words = sharedWords(SharedR.string.format_wait_seconds, "count" to choice.seconds)
            ChoiceRow(state, choice, words, chosen = choice.seconds == choices.skipStep)
        }
    }
}

// The picture limit's choices, with what the limit does scrolling beneath the last row.
@Composable
private fun ColumnScope.PictureLimitChoices(state: SettingsState, choices: KeptChoices) {
    Rows(ROW_GAP) {
        GroupLabel(stringResource(SharedR.string.settings_picture_limit))
        limitChoices.forEach { choice ->
            ChoiceRow(state, choice, limitName(choice.limit), choice.limit == choices.pictureLimit, under = limitNeeds(choice.limit))
        }
        val lastFocused = state.inChoices && state.pane == Pane.PictureLimit && state.focusedKey() == limitChoices.last().key
        NoteAfterLastRow(stringResource(SharedR.string.picture_limit_help), lastFocused)
    }
}

// The versions as text, then Licenses and Credits, then who to give them to.
@Composable
private fun ColumnScope.AboutChoices(state: SettingsState, release: ServerRelease, version: String) {
    val server = when (release) {
        ServerRelease.Asking -> stringResource(SharedR.string.state_loading)
        is ServerRelease.Known -> sharedWords(R.string.about_server_release, "release" to release.release)
        ServerRelease.Unknown -> stringResource(SharedR.string.info_unknown)
    }
    Rows(ROW_GAP) {
        Column(verticalArrangement = Arrangement.spacedBy(FACTS_GAP)) {
            Fact(stringResource(R.string.about_octave), version)
            Fact(stringResource(R.string.about_server), server)
            Fact(stringResource(R.string.about_contract), CONTRACT_VERSION)
        }
        Spacer(Modifier.height(SWITCH_ABOVE - ROW_GAP * 2))
        OpensRow(state, Choice.Licences.key, stringResource(SharedR.string.settings_licences))
        OpensRow(state, Choice.Credits.key, stringResource(SharedR.string.settings_credits))
        val lastFocused = state.inChoices && state.pane == Pane.Choices && state.focusedKey() == Choice.Credits.key
        NoteAfterLastRow(stringResource(R.string.about_help), lastFocused)
    }
}

@Composable
private fun versionName(): String {
    val context = LocalContext.current
    return remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
}

// Scrolls the focused row into view with room `past` it, so the row next to it always shows a little: a row that lies
// wholly outside the list as it takes focus is missing from what accessibility services can see until the list has
// scrolled. The first and last rows stop at the list's ends.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberNextInView(past: Dp = NEXT_ROOM): BringIntoViewSpec {
    val room = with(LocalDensity.current) { past.toPx() }
    return remember(room) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val above = offset - room
                val below = offset + size + room - containerSize
                // Where both rooms don't fit, the room above gives way to the room below, never the start itself.
                if (above < 0f) return above.coerceAtLeast(below.coerceAtMost(offset))
                if (below > 0f) return below.coerceAtMost(above)
                return 0f
            }
        }
    }
}

// Past the gap between rows, into the next row.
private val NEXT_ROOM = (Tokens.sysSpaceM + Tokens.sysSpaceL).tvDp

// A list of rows, scrolled to keep the focused one whole, with its ring, showing only whole rows, with a chevron
// below where more lies beyond it. A list that shows its own cue for more above takes its `scroll` in; one whose rows
// lift with focus takes in more `ringRoom`.
@Composable
internal fun ColumnScope.Rows(
    gap: Dp,
    scroll: ScrollState = rememberScrollState(),
    ringRoom: Dp = RING_ROOM,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shown = remember { ShownArea() }
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberNextInView(), LocalShownArea provides shown) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .showsItemsIn(shown, inset = with(LocalDensity.current) { ringRoom.roundToPx() })
                .verticalScroll(scroll, enabled = false)
                .padding(vertical = ringRoom),
            verticalArrangement = Arrangement.spacedBy(gap),
            content = content,
        )
    }
    if (scroll.maxValue in 1 until Int.MAX_VALUE) {
        MoreBelow(scroll.canScrollForward, Modifier.padding(start = ROW_PADDING_X))
    }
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
