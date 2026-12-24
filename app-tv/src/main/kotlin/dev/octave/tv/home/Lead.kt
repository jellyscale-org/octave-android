package dev.octave.tv.home

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import dev.octave.tv.CONTENT_START
import dev.octave.tv.LocalRailEntry
import dev.octave.tv.LocalTakesOver
import dev.octave.tv.leaveForRail
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.title.LARGEST_TEXT
import dev.octave.tv.title.PlayButton
import dev.octave.tv.title.PlayWords
import dev.octave.tv.title.RoundButton
import dev.octave.tv.title.StageTitle
import dev.octave.tv.title.TITLE_WIDTH
import dev.octave.tv.title.TitleKind
import dev.octave.tv.title.continueEpisodeWords
import dev.octave.tv.title.currentMinute
import dev.octave.tv.title.drawnOnlyWhole
import dev.octave.tv.title.playEpisodeWords
import dev.octave.tv.title.playWords
import dev.octave.tv.title.rememberStageTitle
import dev.octave.tv.title.resumeFilmWords
import dev.octave.tv.title.spokenPlay
import dev.octave.tv.title.titleKind
import dev.octave.tv.title.stage.SAFE_STRENGTH
import dev.octave.tv.title.stage.STAGE_HEIGHT
import dev.octave.tv.title.stage.Stage
import dev.octave.tv.title.stage.StageMarks
import dev.octave.tv.title.stage.StageShape
import dev.octave.tv.title.factPair
import dev.octave.tv.title.wordsWidth
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.max
import kotlin.math.min
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The lead on the 1920 by 1080 canvas, from x 120. Its buttons stand 372 px down whatever its title, 40 under the
// words that stack upward from them. From 130% text the words start 150 px down instead, and at 200% from the top of
// the safe area, with the buttons under them.
private const val BUTTONS_TOP = 372
private const val LEAD_TOP = 150
internal const val FACTS_TO_BUTTONS = 40
internal const val LEAD_TITLE_TO_FACTS = 18

// How far above the top of the first row's lifted ring the scrim under the rows fades in, in canvas pixels.
private const val ROWS_SCRIM_FADE = 160

// The lead's picture fills the screen from its top and fades out onto the ground under the posters, so their captions
// sit on the ground. A lead with only a poster has it at the trailing safe edge, from the top of the safe area to
// above the rows.
// shortcut: no board draws Home's lead with only a poster; this keeps it clear of Recently added until one does.
private val LEAD_PICTURE = StageShape(STAGE_HEIGHT, fadeIn = 0, posterWidth = 290, posterHeight = 435, Tokens.sysSpaceInsetY)

// The top of the lead's buttons, which `leadPlaced` reads from inside the lead.
private val ButtonsTop = HorizontalAlignmentLine(::min)

// Marks the lead's buttons, or their placeholders, for `leadPlaced`.
internal fun Modifier.leadButtons(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height, mapOf(ButtonsTop to 0)) { placeable.place(0, 0) }
}

// Places the lead, or its placeholders, down the screen by its buttons, so they stand still whatever words arrive
// above them. Words too tall for the room above the buttons keep to the safe area and push the buttons down.
@Composable
internal fun Modifier.leadPlaced(): Modifier {
    val wordsTop = if (LocalDensity.current.fontScale >= LARGEST_TEXT) Tokens.sysSpaceInsetY else LEAD_TOP
    if (isLargeText()) return padding(top = wordsTop.tvDp)
    return layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val top = max(Tokens.sysSpaceInsetY.tvDp.roundToPx(), BUTTONS_TOP.tvDp.roundToPx() - placeable[ButtonsTop])
        layout(placeable.width, top + placeable.height) { placeable.place(0, top) }
    }
}

// The gap from the lead's buttons to the first row's heading: one step wider than any gap inside the lead, and from
// 130% text a step wider again.
@Composable
internal fun sectionGap() = if (isLargeText()) Tokens.sysSpace2xl.tvDp else Tokens.sysSpaceXl.tvDp

// The lead's picture behind Home, its scrim under the lead's words, `words` in canvas pixels, and the rows on the
// ground's fixed scrim from `ringTop`, the top of the first row's lifted ring in canvas pixels, once placed. From 130%
// text it gives way to the title's ground.
@Composable
internal fun LeadPicture(lead: SampleCard, words: Rect, ringTop: Float?, marks: StageMarks) {
    if (isLargeText()) return
    Stage(lead.title, lead.art, { words }, marks, LEAD_PICTURE) { ringTop?.let { RowsScrim(it) } }
}

// From `top` canvas pixels down, across the whole width under the rows' rings and captions, the ground at the fixed
// scrim's strength, which holds them to their contrast over any picture; above it the scrim fades to clear over
// `ROWS_SCRIM_FADE`, so the picture beside the lead's words still shows.
@Composable
private fun RowsScrim(top: Float) {
    val tone = OctaveColors.ground.copy(alpha = SAFE_STRENGTH)
    Canvas(Modifier.fillMaxSize()) {
        val unit = 1.tvDp.toPx()
        val solid = top * unit
        val fade = listOf(Color.Transparent, tone)
        drawRect(Brush.verticalGradient(fade, startY = solid - ROWS_SCRIM_FADE * unit, endY = solid))
        drawRect(tone, topLeft = Offset(0f, solid))
    }
}

// What sits above the rows: the lead's words, or without a lead the top of the safe area. `onWordsPlaced` hears where
// the words are on the screen, in canvas pixels.
@Composable
internal fun HomeHead(
    home: HomeState,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    // Try again on Continue watching, where it didn't load; none where it did.
    onRetryContinue: RetryContinue?,
    onWordsPlaced: (Rect) -> Unit,
) {
    val lead = home.lead
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    Box(Modifier.fillMaxWidth().onSizeChanged { home.headHeight = it.height }) {
        if (lead == null) {
            Spacer(Modifier.height(Tokens.sysSpaceInsetY.tvDp))
            return@Box
        }
        Column(
            Modifier
                .leadPlaced()
                .padding(start = CONTENT_START.tvDp)
                .widthIn(max = wordsWidth().tvDp)
                .onGloballyPositioned {
                    val at = it.positionInRoot()
                    val size = it.size
                    onWordsPlaced(Rect(at.x / unit, at.y / unit, (at.x + size.width) / unit, (at.y + size.height) / unit))
                },
        ) {
            // A lead from Continue watching has no fact line: its Play or Resume says what plays.
            LeadHeading(lead.title, if (lead.progress == null) leadFacts(lead) else null)
            LeadActions(home, lead, onOpen, onPlay, onRetryContinue != null, Modifier.padding(top = FACTS_TO_BUTTONS.tvDp))
            onRetryContinue?.let { ContinueProblem(home, it, Modifier.padding(top = sectionGap())) }
        }
    }
}

// The lead's title, stepped down where it is long, then its kind and year, where it has a fact line.
@Composable
private fun LeadHeading(title: String, facts: String?) {
    // From 130% the title is measured against the wider column, so it keeps the size the larger text gives it.
    val measure = if (isLargeText()) wordsWidth() else TITLE_WIDTH
    val set = rememberStageTitle(title, measure, grows = isLargeText(), room = titleRoom(facts))
    StageTitle(title, Modifier.drawnOnlyWhole(), set, measure)
    if (facts == null) return
    OctaveText(
        facts,
        OctaveType.meta,
        Modifier
            .padding(top = LEAD_TITLE_TO_FACTS.tvDp)
            .drawnOnlyWhole(),
        OctaveColors.textSecondary,
    )
}

// The height the title has between the top of the safe area and what stands under it, in pixels. Large text has no
// limit, its buttons giving way.
@Composable
private fun titleRoom(facts: String?): Int {
    if (isLargeText()) return Int.MAX_VALUE
    val measurer = rememberTextMeasurer()
    return with(LocalDensity.current) {
        val words = (BUTTONS_TOP - FACTS_TO_BUTTONS - Tokens.sysSpaceInsetY).tvDp.roundToPx()
        if (facts == null) return words
        words - LEAD_TITLE_TO_FACTS.tvDp.roundToPx() - measurer.measure(facts, OctaveType.meta).size.height
    }
}

// Its kind and year, each where reported: "Film · 2022".
@Composable
private fun leadFacts(lead: SampleCard): String {
    val kind = lead.kind
    val name = stringResource(if (kind is SampleKind.Film) SharedR.string.kind_film else SharedR.string.kind_show)
    val year = when (kind) {
        is SampleKind.Film -> kind.year
        is SampleKind.Show -> kind.year
        is SampleKind.Episode -> null
    }
    if (year == null) return name
    return factPair(name, year.toString())
}

// Play or Resume, and Details. Down leaves for the first row's place, wherever it is drawn.
// shortcut: holding Select or Menu on Play opens nothing, as on a card; wire both when Home's cards have their title
// menu.
@Composable
private fun LeadActions(
    home: HomeState,
    lead: SampleCard,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    continueFailed: Boolean,
    modifier: Modifier,
) {
    val railEntry = LocalRailEntry.current
    val play = leadPlayWords(lead)
    val takesOver = LocalTakesOver.current && home.topRow == ON_LEAD && !home.onDetails
    val details = stringResource(SharedR.string.action_details)
    Row(
        modifier
            .leadButtons()
            .focusProperties {
                // Up from the rows lands on Play, whichever button is nearer.
                onEnter = { if (requestedFocusDirection == FocusDirection.Up) home.play.requestFocus() }
                // Right stops at the buttons' end; Left from Play reaches the rail.
                onExit = {
                    if (requestedFocusDirection == FocusDirection.Right) cancelFocusChange()
                    if (requestedFocusDirection == FocusDirection.Left) leaveForRail(railEntry)
                }
            }
            .focusGroup()
            .onPreviewKeyEvent {
                val down = it.nativeKeyEvent.keyCode == AndroidKeyEvent.KEYCODE_DPAD_DOWN
                if (!down) return@onPreviewKeyEvent false
                if (continueFailed) {
                    if (it.type == KeyEventType.KeyDown) home.tryAgain.requestFocus()
                    return@onPreviewKeyEvent true
                }
                if (home.rows.isEmpty()) return@onPreviewKeyEvent false
                if (it.type == KeyEventType.KeyDown) home.focusFirstRow()
                true
            },
        // A gutter apart, so Play's lifted ring clears Details.
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceGutter.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayButton(
            play.action,
            play.line,
            play.spoken,
            watched = lead.progress?.watched,
            home.play,
            modifier = leadRingPlaced(home) { !home.onDetails },
            drawsFocus = { focused -> home.drawsRing(ON_LEAD, isPlace = !home.onDetails, focused || takesOver) },
            onFocused = {
                home.onDetails = false
                home.onTryAgain = false
                home.showRow(ON_LEAD)
            },
            onClick = {
                val ask = leadPlayAsk(lead)
                if (ask == null) onOpen(lead.id, lead.title, lead.kind.titleKind()) else onPlay(ask)
            },
        )
        RoundButton(
            SharedR.drawable.ic_article,
            details,
            details,
            home.details,
            onFocused = {
                home.onDetails = true
                home.onTryAgain = false
                home.showRow(ON_LEAD)
            },
            onClick = { onOpen(lead.id, lead.title, lead.kind.titleKind()) },
            modifier = leadRingPlaced(home) { home.onDetails },
            drawsFocus = { focused -> home.drawsRing(ON_LEAD, isPlace = home.onDetails, focused) },
        )
    }
}

// A film's "Play" with "1 h 43 min, ends at 10:12 PM", or a show's "Play episode 1" with "Season 1, episode 1 · 51
// min", as its title page words them; a show whose episodes aren't known says "Play" alone. A lead from Continue
// watching words its episode as Continue watching does, and resumes a film the viewer has started, as its title page
// does.
@Composable
private fun leadPlayWords(lead: SampleCard): PlayWords {
    val episode = lead.firstEpisode
    val progress = lead.progress
    if (progress != null && episode != null) return continueEpisodeWords(episode, progress)
    if (progress?.started == true) return resumeFilmWords(progress.minutesLeft)
    if (episode != null) return playEpisodeWords(episode.season, episode.number, episode.minutes)
    val action = stringResource(SharedR.string.action_play)
    val minutes = (lead.kind as? SampleKind.Film)?.minutes ?: progress?.minutesLeft
    val now = currentMinute()
    val line = playWords(null, minutes, now, spoken = false)
    return PlayWords(action, line, spokenPlay(action, playWords(null, minutes, now, spoken = true)))
}

// Tells Home where a lead button is placed, for the ring's hand-over while the page glides. `isPlace` is whether it
// is the button last focused, which has focus while the lead has.
private fun leadRingPlaced(home: HomeState, isPlace: () -> Boolean) = Modifier.onGloballyPositioned { button ->
    val top = button.positionInRoot().y
    val focused = home.topRow == ON_LEAD && isPlace()
    home.ringPlaced(ON_LEAD, isPlace(), focused, top, top + button.size.height, BUTTON_LIFT)
}
