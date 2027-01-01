package dev.octave.tv.home

import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import dev.octave.tv.CONTENT_START
import dev.octave.tv.LocalRailEntry
import dev.octave.tv.LocalTakesOver
import dev.octave.tv.MarkedMetaText
import dev.octave.tv.leaveForRail
import dev.octave.tv.library.pictureMarkIdOf
import dev.octave.tv.player.PlayAsk
import dev.octave.tv.rememberFrozenPictureMark
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.spokenWithPictureMark
import dev.octave.tv.withPictureMark
import dev.octave.tv.title.LARGE_WORDS_WIDTH
import dev.octave.tv.title.PlayButton
import dev.octave.tv.title.PlayWords
import dev.octave.tv.title.RoundButton
import dev.octave.tv.title.StageTitleSet
import dev.octave.tv.title.TITLE_RATIO
import dev.octave.tv.title.TitleKind
import dev.octave.tv.title.continueEpisodeWords
import dev.octave.tv.title.currentMinute
import dev.octave.tv.title.factPair
import dev.octave.tv.title.playEpisodeWords
import dev.octave.tv.title.playWords
import dev.octave.tv.title.resumeFilmWords
import dev.octave.tv.title.spokenPlay
import dev.octave.tv.title.titleKind
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.atTitleSize
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Title step-down rules from the approved design (canvas pixels at default text size).
internal val HOME_LEAD_ONE_LINE_STEPS = listOf(112, 96, 72)
internal const val HOME_LEAD_WRAP_STEP = 56
internal val HOME_POSTER_ONE_LINE_STEPS = listOf(88, 72, 56)
internal const val HOME_POSTER_WRAP_STEP = 48
private const val HOME_WRAP_LINES = 2
private const val WRAPPED_LINE_HEIGHT = 0.95f

internal const val LEAD_TITLE_TO_BUTTONS = 40
internal const val POSTER_TITLE_TO_FACTS = 16
internal const val POSTER_FACTS_FOOT = 478

// Chooses the largest single-line size from `oneLineSteps` that fits inside `widthPx` with no overflow and no word
// wider than `widthPx`; otherwise wraps to two lines at `wrapSize`, then ends with an ellipsis.
internal fun homeTitleSet(
    title: String,
    display: TextStyle,
    measurer: TextMeasurer,
    widthPx: Int,
    oneLineSteps: List<TextUnit>,
    wrapSize: TextUnit,
): StageTitleSet {
    for (size in oneLineSteps) {
        val style = display.atTitleSize(size, display.lineHeight.value)
        val layout = measurer.measure(title, style, maxLines = 1, constraints = Constraints(maxWidth = widthPx))
        if (layout.lineCount == 1 && !layout.hasVisualOverflow && layout.size.width <= widthPx) {
            return StageTitleSet(style, maxLines = 1)
        }
    }
    val wrapped = display.atTitleSize(wrapSize, WRAPPED_LINE_HEIGHT)
    return StageTitleSet(wrapped, maxLines = HOME_WRAP_LINES)
}

@Composable
internal fun rememberHomeTitle(
    title: String,
    oneLineSteps: List<Int>,
    wrapStep: Int,
    widthCanvasPx: Int = HOME_TITLE_WIDTH,
): StageTitleSet {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val large = isLargeText()
    val widthPx = with(density) { widthCanvasPx.tvDp.roundToPx() }
    val display = OctaveType.display
    val stepSizes = oneLineSteps.map { step ->
        if (large) with(density) { (step * density.fontScale * 0.85f).roundToInt().tvDp.toSp() } else (step / 2f).sp
    }
    val wrapSize = if (large) {
        with(density) { (wrapStep * density.fontScale * 0.85f).roundToInt().tvDp.toSp() }
    } else {
        (wrapStep / 2f).sp
    }
    return remember(title, widthPx, measurer, display, stepSizes, wrapSize) {
        homeTitleSet(title, display, measurer, widthPx, stepSizes, wrapSize)
    }
}

// Continue watching / empty lead / failed CW words + action bar (buttons end at y 622; title stacks upward with no
// facts line). `printed` is how much of the title shows, from 0 to 1, for a picture that carries its lettering: the
// title keeps its place, and a screen reader its heading.
@Composable
internal fun HomeLeadBlock(
    home: HomeState,
    card: SampleCard,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    modifier: Modifier = Modifier,
    printed: () -> Float = { 1f },
) {
    val large = isLargeText()
    val widthCanvas = if (large) LARGE_WORDS_WIDTH else HOME_TITLE_WIDTH
    val set = rememberHomeTitle(
        title = card.title,
        oneLineSteps = HOME_LEAD_ONE_LINE_STEPS,
        wrapStep = HOME_LEAD_WRAP_STEP,
        widthCanvasPx = widthCanvas,
    )
    Column(
        modifier.padding(start = CONTENT_START.tvDp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        TightText(
            card.title,
            set.style,
            Modifier
                .widthIn(max = widthCanvas.tvDp)
                .semantics { heading() }
                .graphicsLayer { alpha = printed() },
            OctaveColors.textDisplay,
            maxLines = set.maxLines,
            ratio = TITLE_RATIO,
        )
        LeadActions(
            home = home,
            card = card,
            onOpen = onOpen,
            onPlay = onPlay,
            modifier = Modifier.padding(top = LEAD_TITLE_TO_BUTTONS.tvDp),
        )
    }
}

// Poster row heading above the cards (title 88/72/56 then 2x48 + "Film · 2023" / "Show · 2023"). No buttons.
@Composable
internal fun HomePosterTitleBlock(
    card: SampleCard,
    modifier: Modifier = Modifier,
) {
    val set = rememberHomeTitle(
        title = card.title,
        oneLineSteps = HOME_POSTER_ONE_LINE_STEPS,
        wrapStep = HOME_POSTER_WRAP_STEP,
        widthCanvasPx = HOME_TITLE_WIDTH,
    )
    val facts = posterFacts(card)
    val widthPx = with(LocalDensity.current) { HOME_TITLE_WIDTH.tvDp.roundToPx() }
    val markId = if (card.kind is SampleKind.Film) card.id else null
    Column(
        modifier
            .padding(start = CONTENT_START.tvDp)
            .widthIn(max = HOME_TITLE_WIDTH.tvDp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        TightText(
            card.title,
            set.style,
            Modifier
                .widthIn(max = HOME_TITLE_WIDTH.tvDp)
                .semantics { heading() },
            OctaveColors.textDisplay,
            maxLines = set.maxLines,
            ratio = TITLE_RATIO,
        )
        MarkedMetaText(
            markId = markId,
            base = facts,
            style = OctaveType.meta,
            color = OctaveColors.textPrimary,
            maxWidthPx = widthPx,
            modifier = Modifier.padding(top = POSTER_TITLE_TO_FACTS.tvDp),
        )
    }
}

// "Film · 2023" or "Show · 2023" (only what lists carry; no per-title page fetches).
@Composable
internal fun posterFacts(card: SampleCard): String {
    val kind = card.kind
    val name = stringResource(if (kind is SampleKind.Film) SharedR.string.kind_film else SharedR.string.kind_show)
    val year = when (kind) {
        is SampleKind.Film -> kind.year
        is SampleKind.Show -> kind.year
        is SampleKind.Episode -> null
    }
    if (year == null) return name
    return factPair(name, year.toString())
}

// Resume/Play, optional Start over (only when `progress.started == true`), and Details.
@Composable
private fun LeadActions(
    home: HomeState,
    card: SampleCard,
    onOpen: (id: String, name: String, kind: TitleKind?) -> Unit,
    onPlay: (PlayAsk) -> Unit,
    modifier: Modifier,
) {
    val railEntry = LocalRailEntry.current
    val basePlay = leadPlayWords(card)
    val shownMark = rememberFrozenPictureMark(pictureMarkIdOf(card), card.cardKey(), home.activeZone)
    val playLine = basePlay.line?.let { withPictureMark(it, shownMark) }
    val playSpoken = if (basePlay.line != null) spokenWithPictureMark(basePlay.spoken, shownMark) else basePlay.spoken
    val showStartOver = hasStartOver(card)
    val takesOver = LocalTakesOver.current && home.topRow == ON_LEAD && home.leadButton == LeadButton.Play
    val details = stringResource(SharedR.string.action_details)
    val startOverLabel = stringResource(SharedR.string.action_start_over)
    Row(
        modifier
            .focusProperties {
                onEnter = {
                    if (requestedFocusDirection == FocusDirection.Up) home.play.requestFocus()
                }
                onExit = {
                    if (requestedFocusDirection == FocusDirection.Right) cancelFocusChange()
                    if (requestedFocusDirection == FocusDirection.Left) leaveForRail(railEntry)
                }
            }
            .focusGroup()
            .onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (it.nativeKeyEvent.keyCode) {
                    AndroidKeyEvent.KEYCODE_DPAD_DOWN -> home.focusDownFromLead()
                    AndroidKeyEvent.KEYCODE_DPAD_UP -> true
                    else -> false
                }
            },
        horizontalArrangement = Arrangement.spacedBy(if (isLargeText()) Tokens.sysSpaceL.tvDp else Tokens.sysSpaceGutter.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayButton(
            basePlay.action,
            playLine,
            playSpoken,
            watched = card.progress?.watched,
            home.play,
            drawsFocus = { focused -> focused || takesOver },
            onFocused = { home.focusLeadButton(LeadButton.Play) },
            onClick = {
                val ask = leadPlayAsk(card)
                if (ask == null) onOpen(card.id, card.title, card.kind.titleKind()) else onPlay(ask)
            },
        )
        if (showStartOver) {
            RoundButton(
                SharedR.drawable.ic_start_over,
                startOverLabel,
                startOverLabel,
                home.startOver,
                onFocused = { home.focusLeadButton(LeadButton.StartOver) },
                onClick = { onPlay(startOverPlayAsk(card)) },
            )
        }
        RoundButton(
            SharedR.drawable.ic_article,
            details,
            details,
            home.details,
            onFocused = { home.focusLeadButton(LeadButton.Details) },
            onClick = { onOpen(card.id, card.title, card.kind.titleKind()) },
        )
    }
}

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
