package dev.octave.tv.title

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.octave.tv.CONTENT_START
import dev.octave.tv.home.runningTime
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.episode
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Where the season tabs start on the canvas at rest, 8 px above the boards' 788, so a focused tile's lifted ring stays
// inside the safe area and nothing moves; the tiles stand 28 under the tabs, the page's spacing elsewhere.
private const val SEASONS_AT = 780
private const val TABS_TO_TILES = 28
private const val WORDS_TO_SEASONS = 64

// Where a show's words end at rest, above its season tabs; its loading page puts them there too.
internal const val SHOW_FOOT = SEASONS_AT - WORDS_TO_SEASONS

// A show's page: its picture, the title, the fact line and the description, then Play; the season tabs and the open
// season's episodes under them; Down past them shows the description, facts and cast. The rail lies over the page.
@Composable
internal fun ShowPage(state: ShowPageState, rail: @Composable () -> Unit) {
    AboutFocus(state)
    PlayFocus(state)
    SeasonOpens(state)
    val about = state.aboutShown
    val page = state.page
    TitleBackdrop(
        page.show.title,
        page.art,
        state.scroll,
        about,
        // With no seasons the words end where a film's do.
        footAt = if (state.noEpisodes) REST_FOOT else SHOW_FOOT,
        belowAt = SEASONS_AT,
        below = { UnderTheButtons(state) },
    ) {
        PageHeading(page.show.title, showMeta(page), about)
        if (!about) RestingDescription(page.note) { state.descriptionCut = it }
        if (state.noEpisodes) {
            NoEpisodes(state, Modifier.padding(top = Tokens.sysSpaceL.tvDp))
        } else {
            PageButtons(about) {
                ShowPlayButton(state)
                if (state.hasMore) MoreButton(state.more, state.moreButton) { state.focused(ShowSpot.More) }
            }
        }
    }
    rail()
    MoreMenuLayer(state.more, state.moreButton)
}

// The seasons and episodes, then, once Down reaches them, the description, facts and cast.
@Composable
private fun UnderTheButtons(state: ShowPageState) {
    if (!state.noEpisodes) {
        SeasonTabs(state, Modifier.padding(start = CONTENT_START.tvDp))
        EpisodeTiles(state, Modifier.padding(top = TABS_TO_TILES.tvDp))
    }
    if (!state.aboutShown) return
    // In the words' width, as on a film's page, so no section runs past the safe area.
    Column(Modifier.padding(start = CONTENT_START.tvDp).widthIn(max = wordsWidth().tvDp)) {
        AboutSection(
            state.page.show.title,
            PageAbout(state.page.note, state.page.facts),
            state.aboutRequesters,
            onFocused = state::focusedAbout,
        )
    }
}

// Once Down has drawn the description under the episodes, it takes focus; once Up has drawn the page at rest again,
// the presses held meanwhile go on to the episode last focused.
@Composable
private fun AboutFocus(state: ShowPageState) {
    val openGate = rememberOpenGate()
    LaunchedEffect(state.aboutShown) {
        if (!state.aboutShown && !state.leavingAbout) return@LaunchedEffect
        withFrameNanos {}
        if (state.aboutShown) state.aboutRequesters.first().requestFocus() else state.leftAbout()
        openGate()
    }
}

// Once Up has drawn the page at its top again, Play takes focus; the presses held meanwhile go on to it.
@Composable
private fun PlayFocus(state: ShowPageState) {
    val openGate = rememberOpenGate()
    LaunchedEffect(state.returningToPlay) {
        if (!state.returningToPlay) return@LaunchedEffect
        withFrameNanos {}
        state.focusPlayAtTop()
        openGate()
    }
}

// A season opened by its tab is drawn before the presses that waited go on, so Down reaches its episodes.
@Composable
private fun SeasonOpens(state: ShowPageState) {
    val openGate = rememberOpenGate()
    LaunchedEffect(state.season) {
        if (!state.seasonOpening) return@LaunchedEffect
        withFrameNanos {}
        state.seasonOpened()
        openGate()
    }
}

// "Play episode 1" with "Season 1, episode 1 · 51 min" under it; where Continue watching has the show, Resume naming
// its episode.
@Composable
private fun ShowPlayButton(state: ShowPageState) {
    val page = state.page
    val resume = state.resume
    val at = state.resumeAt ?: state.first
    val facts = page.episode(at)
    val season = page.seasons[at.season].number
    val words = if (resume != null) {
        val name = facts.title ?: resume.firstEpisode?.name
        resumeEpisodeWords(season, facts.number, name, resume.progress?.minutesLeft)
    } else {
        val (action, line) = playEpisodeWords(season, facts.number, facts.minutes)
        PlayWords(action, line, spokenPlay(action, line))
    }
    PlayButton(
        words.action,
        words.line,
        words.spoken,
        watched = resume?.progress?.watched,
        state.playButton,
        Modifier,
        onFocused = { state.focused(ShowSpot.Play) },
        onClick = state::playFirst,
    )
}

// A show's Play: "Play episode 1", and under it "Season 1, episode 1 · 51 min", the running time where reported.
@Composable
internal fun playEpisodeWords(season: Int, number: Int, minutes: Int?): Pair<String, String> {
    val action = sharedWords(SharedR.string.action_play_episode_number, "episode" to number.toString())
    val which = sharedWords(
        SharedR.string.format_season_episode,
        "season" to season.toString(),
        "episode" to number.toString(),
    )
    return action to (minutes?.let { factPair(which, runningTime(it)) } ?: which)
}

// The meta line: genres, year, then seasons, each only where reported, "Drama · 2023 · 3 seasons".
@Composable
private fun showMeta(page: SampleShowPage): String? = metaLine(
    listOfNotNull(
        genreWords(page.facts?.genres),
        page.firstYear?.toString(),
        page.seasons.size.takeIf { it > 0 }?.let { sharedWords(SharedR.string.format_season_count, "count" to it) },
    ),
)

// "No episodes yet", then what happens next, in Play's place, focused and read as one block.
@Composable
private fun NoEpisodes(state: ShowPageState, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    val heading = sharedWords(SharedR.string.empty_show_title)
    val body = sharedWords(SharedR.string.empty_show_body)
    Column(
        modifier
            .widthIn(max = Tokens.sysSizeNoteMeasure.tvDp)
            .focusRequester(state.noEpisodesWords)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) state.focused(ShowSpot.NoEpisodes)
            }
            .focusable()
            .clearAndSetSemantics { contentDescription = "$heading. $body" }
            .focusRing(focused, OctaveColors.focusRing)
            // Room for the ring under the last line's descenders.
            .padding(bottom = Tokens.sysSpaceS.tvDp),
    ) {
        OctaveText(heading, OctaveType.subheading, color = OctaveColors.textDisplay)
        OctaveText(
            body,
            OctaveType.body,
            Modifier.padding(top = Tokens.sysSpaceS.tvDp),
            OctaveColors.textSecondary,
        )
    }
}

// "Season 1, episode 1 · 51 min".
@Composable
internal fun factPair(first: String, rest: String): String =
    sharedWords(SharedR.string.format_fact_pair, "first" to first, "rest" to rest)
