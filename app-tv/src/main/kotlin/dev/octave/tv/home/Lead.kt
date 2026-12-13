package dev.octave.tv.home

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.title.PlayButton
import dev.octave.tv.title.STAGE_WORDS_UNPLACED
import dev.octave.tv.title.STAGE_WORDS_WIDTH
import dev.octave.tv.title.StageTitle
import dev.octave.tv.title.currentMinute
import dev.octave.tv.title.endingAt
import dev.octave.tv.title.placedOnCanvas
import dev.octave.tv.title.playLine
import dev.octave.tv.title.spokenPlay
import dev.octave.tv.title.spokenPlayLine
import dev.octave.tv.title.twoFacts
import dev.octave.tv.title.stage.OnFill
import dev.octave.tv.title.stage.OnStage
import dev.octave.tv.title.stage.STAGE_WIDTH
import dev.octave.tv.title.stage.Stage
import dev.octave.tv.title.stage.StageMarks
import dev.octave.tv.title.stage.StageShape
import dev.octave.tv.title.stage.wordsMark
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.endsOnBaseline
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tokenColor
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt
import dev.octave.tv.CONTENT_START
import dev.octave.tv.LocalRailEntry
import dev.octave.tv.leaveForRail
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The band above the lead, from the screen's top; it grows with the text.
private const val BAND_HEIGHT = 144
private const val BAND_GROWTH = 64

// The lead's stage under the band; from 130% text it is 32 px shorter, so the first row's heading still peeks.
private const val LEAD_HEIGHT = 780
private const val LARGER_TEXT_SHORTER = 32
private const val FADE_IN = 96
private const val LARGEST_TEXT = 2f

// The words' column is at most 1,040 px wide; at 200% it wants 1,416, so a poster's place gives way to it.
private const val LARGEST_WORDS_WIDTH = 1416
private const val LARGEST_NOTE_WIDTH = 1300

// Below 130% text the note is held to two lines; from 130% it shows whole, so no word is lost.
private const val NOTE_LINES = 2

// A poster's place keeps 48 px between it and the words, and never comes under half the stage's height.
private const val POSTER_GAP = 48
private const val REST_FILL = 0.5f
private const val FOCUS_FILL = 0.92f
private val HAIRLINE = 2.tvDp
private val CAPSULE = RoundedCornerShape(percent = 50)
private val DETAILS_WORDS = OctaveType.label.copy(fontWeight = FontWeight.SemiBold)

// How tall the lead's stage stands by design at this text size: from 130% it is 32 px shorter, so the first row's
// heading still peeks, and at 200% it gives up nothing.
@Composable
internal fun leadStageLeast(): Int {
    val scale = LocalDensity.current.fontScale
    return if (isLargeText() && scale < LARGEST_TEXT) LEAD_HEIGHT - LARGER_TEXT_SHORTER else LEAD_HEIGHT
}

// The band's height in canvas pixels at this text size.
@Composable
internal fun bandHeight(): Int {
    val scale = LocalDensity.current.fontScale
    return BAND_HEIGHT + (BAND_GROWTH * (scale - 1f)).roundToInt()
}

// The gap from the words above the rows to the first row's heading: one step wider than any gap inside them, and
// from 130% text a step wider again.
@Composable
internal fun sectionGap(): Dp = if (isLargeText()) Tokens.sysSpace2xl.tvDp else Tokens.sysSpaceXl.tvDp

// The gaps inside the lead's words, on the title page's rhythm: one step up from 130% text, and at 200% the lines of a group
// take `l`, so they stay wider than the lines' own leading.
internal class LeadGaps(val title: Dp, val lines: Dp, val actions: Dp)

@Composable
internal fun leadGaps(): LeadGaps {
    val large = isLargeText()
    val largest = LocalDensity.current.fontScale >= LARGEST_TEXT
    val lines = when {
        largest -> Tokens.sysSpaceL
        large -> Tokens.sysSpaceM
        else -> Tokens.sysSpaceS
    }
    return LeadGaps(
        title = (if (large) Tokens.sysSpaceXl else Tokens.sysSpaceL).tvDp,
        lines = lines.tvDp,
        actions = (if (large) Tokens.sysSpaceXl else Tokens.sysSpaceL).tvDp,
    )
}

// What sits above the rows: the band, then the lead, or with nothing to continue its message.
@Composable
internal fun HomeHead(home: HomeState, onOpen: (id: String, name: String) -> Unit, onPlay: (PlayAsk) -> Unit) {
    val lead = home.lead
    Box(Modifier.fillMaxWidth().onSizeChanged { home.headHeight = it.height }) {
        if (lead != null) LeadStage(home, lead, onOpen, onPlay)
        Column {
            Spacer(Modifier.height(bandHeight().tvDp))
            if (home.nothingToContinue) NothingToContinue()
        }
    }
}

// Continue watching's first title, fixed, on the stage under the band: its picture fading in from the band, the
// scrim's corner under the words, which end `l` above the stage's foot. At larger text the words grow upward; past
// the band they start `l` under it and the stage grows to hold them.
@Composable
private fun LeadStage(
    home: HomeState,
    lead: SampleCard,
    onOpen: (id: String, name: String) -> Unit,
    onPlay: (PlayAsk) -> Unit,
) {
    var words by remember { mutableStateOf(STAGE_WORDS_UNPLACED) }
    var wordsHeight by remember { mutableIntStateOf(0) }
    val marks = remember { StageMarks() }
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    val large = isLargeText()
    val largest = LocalDensity.current.fontScale >= LARGEST_TEXT
    val foot = Tokens.sysSpaceL
    val least = leadStageLeast()
    val height = maxOf(least, wordsHeight + 2 * foot)
    val wanted = if (largest) LARGEST_WORDS_WIDTH else STAGE_WORDS_WIDTH
    val place = leadPlace(least, wanted)
    val shape = StageShape(height, FADE_IN, place.posterWidth, place.posterHeight, posterTop = 0)
    Box(
        Modifier
            .padding(top = bandHeight().tvDp)
            .fillMaxWidth()
            .height(height.tvDp),
    ) {
        Stage(lead.title, lead.art, words, marks, shape)
        OnStage(marks) {
            LeadWords(
                home,
                lead,
                onOpen,
                onPlay,
                large = large,
                largest = largest,
                modifier = Modifier
                    .endingAt(height - foot)
                    .padding(start = CONTENT_START.tvDp)
                    .placedOnCanvas { words = it }
                    .onSizeChanged { wordsHeight = (it.height / unit).roundToInt() }
                    .widthIn(max = place.words.tvDp),
            )
        }
    }
}

// Where the words and a poster's place meet, in canvas pixels: the column the words may take and the 2:3 place left
// for a poster.
internal class LeadPlace(val words: Int, val posterWidth: Int, val posterHeight: Int)

// A poster's place is 2:3, from the stage's top to its foot, and keeps 48 px between it and the words' column, never
// under half the height the stage has by design. Where the words' column wants more room than that leaves, the place
// keeps its half and the column narrows.
internal fun leadPlace(full: Int, wanted: Int): LeadPlace {
    val across = STAGE_WIDTH - CONTENT_START - Tokens.sysSpaceInsetX
    val room = (across - wanted - POSTER_GAP) * 3 / 2
    val tall = maxOf(minOf(full, room), full / 2)
    val posterWidth = tall * 2 / 3
    val words = minOf(wanted, across - POSTER_GAP - posterWidth)
    return LeadPlace(words, posterWidth, tall)
}

// From the top, on the rhythm: the title, the facts, a show's episode, the note, then Resume and Details.
@Composable
private fun LeadWords(
    home: HomeState,
    lead: SampleCard,
    onOpen: (id: String, name: String) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    large: Boolean,
    largest: Boolean,
    modifier: Modifier,
) {
    val gaps = leadGaps()
    Column(modifier) {
        StageTitle(lead.title, Modifier.endsOnBaseline())
        OctaveText(
            leadFacts(lead),
            OctaveType.meta,
            Modifier.capLineBelow(gaps.title, OctaveType.meta),
            OctaveColors.textSecondary,
        )
        val episode = lead.kind as? SampleKind.Episode
        episode?.let { OctaveText(leadLine(lead), OctaveType.body, Modifier.capLineBelow(gaps.lines, OctaveType.body)) }
        lead.note?.let { LeadNote(it, large, largest, Modifier.capLineBelow(gaps.lines, OctaveType.body)) }
        LeadActions(home, lead, onOpen, onPlay, Modifier.padding(top = gaps.actions))
    }
}

// "Film · 2021 · 2 h 28 min", or "Show" for an episode, whose line says what plays.
@Composable
private fun leadFacts(lead: SampleCard): String {
    if (lead.kind is SampleKind.Episode) return stringResource(SharedR.string.kind_show)
    val length = (lead.kind as? SampleKind.Film)?.minutes?.let { runningTime(it) } ?: return leadLine(lead)
    return twoFacts(leadLine(lead), length)
}

@Composable
private fun LeadNote(note: String, large: Boolean, largest: Boolean, modifier: Modifier) {
    val secondary = OctaveColors.textSecondary
    // From 130% the note shows whole, and at 200% it may run wider than the note measure.
    val measure = if (largest) LARGEST_NOTE_WIDTH else Tokens.sysSizeNoteMeasure
    val lines = if (large) Int.MAX_VALUE else NOTE_LINES
    BasicText(
        note,
        modifier
            .widthIn(max = measure.tvDp)
            .wordsMark(secondary),
        style = OctaveType.body.copy(color = secondary),
        maxLines = lines,
        overflow = TextOverflow.Ellipsis,
    )
}

// Resume, carrying the place, and Details. Down leaves for the first row's place, wherever it is drawn.
// shortcut: holding Select or Menu on Resume opens nothing, as on a card; wire both when Home's cards have their
// title menu.
@Composable
private fun LeadActions(
    home: HomeState,
    lead: SampleCard,
    onOpen: (id: String, name: String) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    modifier: Modifier,
) {
    val railEntry = LocalRailEntry.current
    val progress = lead.progress
    val minutes = (lead.kind as? SampleKind.Film)?.minutes
    val now = currentMinute()
    val action = stringResource(if (progress != null) SharedR.string.action_resume else SharedR.string.action_play)
    Row(
        modifier
            .focusProperties {
                // Up from the rows lands on Resume, whichever button is nearer.
                onEnter = { if (requestedFocusDirection == FocusDirection.Up) home.resume.requestFocus() }
                // Right stops at the buttons' end; Left from Resume reaches the rail.
                onExit = {
                    if (requestedFocusDirection == FocusDirection.Right) cancelFocusChange()
                    if (requestedFocusDirection == FocusDirection.Left) leaveForRail(railEntry)
                }
            }
            .focusGroup()
            .onPreviewKeyEvent {
                val down = it.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN
                if (!down || home.rows.isEmpty()) return@onPreviewKeyEvent false
                if (it.type == KeyEventType.KeyDown) home.focusFirstRow()
                true
            },
        // `l` apart, so Resume's lifted ring clears Details.
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceL.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayButton(
            action,
            playLine(progress?.minutesLeft, minutes, now),
            spokenPlay(action, spokenPlayLine(progress?.minutesLeft, minutes, now)),
            progress?.watched,
            home.resume,
            modifier = leadRingPlaced(home) { !home.onDetails },
            drawsFocus = { focused -> home.drawsRing(ON_LEAD, isPlace = !home.onDetails, focused) },
            onFocused = {
                home.onDetails = false
                home.showRow(ON_LEAD)
            },
            onClick = { onPlay(playAsk(lead)) },
        )
        DetailsButton(home, onOpen = { onOpen(lead.id, lead.title) })
    }
}

// A see-through capsule at the control's height: the control tone at 50% with a hairline edge, filling to 92% with
// focus.
@Composable
private fun DetailsButton(home: HomeState, onOpen: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    // Ring, lift and fill: on Details with focus, unless the ring is kept elsewhere while the page glides.
    val shown = home.drawsRing(ON_LEAD, isPlace = home.onDetails, focused)
    val colors = OctaveColors
    val height = if (isLargeText()) Tokens.sysLargeTextControl.tvDp else Tokens.sysSizeControl.tvDp
    // Over a picture, the words are held to their contrast on the fill they have at rest; the neutral control tone
    // stands for every title's, so a color arriving moves nothing.
    val restFill = tokenColor(OctaveTokens.refColorAmbientNeutralControl).copy(alpha = REST_FILL)
    Box(
        Modifier
            .heightIn(min = height)
            .focusRequester(home.details)
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) return@onFocusChanged
                home.onDetails = true
                home.showRow(ON_LEAD)
            }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onOpen)
            .then(leadRingPlaced(home) { home.onDetails })
            .focusLift(shown, BUTTON_LIFT)
            .focusRing(shown, colors.focusRing, Dp.Infinity)
            .background(colors.surfaceControl.copy(alpha = if (shown) FOCUS_FILL else REST_FILL), CAPSULE)
            .border(HAIRLINE, colors.lineHairline, CAPSULE)
            .padding(horizontal = Tokens.sysSpaceL.tvDp),
        contentAlignment = Alignment.Center,
    ) {
        OnFill(restFill) { OctaveText(stringResource(SharedR.string.action_details), DETAILS_WORDS) }
    }
}

// Tells Home where a lead button is placed, for the ring's hand-over while the page glides. `isPlace` is whether it
// is the button last focused, which has focus while the lead has.
private fun leadRingPlaced(home: HomeState, isPlace: () -> Boolean) = Modifier.onGloballyPositioned { button ->
    val top = button.positionInRoot().y
    val focused = home.topRow == ON_LEAD && isPlace()
    home.ringPlaced(ON_LEAD, isPlace(), focused, top, top + button.size.height, BUTTON_LIFT)
}

// With nothing to continue there is no lead: its message, the heading's cap line `xl` under the band.
@Composable
private fun NothingToContinue() {
    val measure = Tokens.sysSizeNoteMeasure.tvDp
    Column(Modifier.padding(start = CONTENT_START.tvDp)) {
        OctaveText(
            stringResource(SharedR.string.empty_continue_title),
            OctaveType.heading,
            Modifier
                .capLineBelow(Tokens.sysSpaceXl.tvDp, OctaveType.heading)
                .widthIn(max = measure)
                .semantics { heading() },
            OctaveColors.textDisplay,
        )
        OctaveText(
            stringResource(SharedR.string.empty_continue_body),
            OctaveType.lead,
            Modifier.capLineBelow(Tokens.sysSpaceS.tvDp, OctaveType.lead).widthIn(max = measure),
            OctaveColors.textSecondary,
        )
    }
}
