package dev.octave.tv.title

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import dev.octave.tv.library.LocalPictureMarks
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.sample.EpisodeAt
import dev.octave.tv.sample.SampleShowPage
import dev.octave.tv.sample.SampleVersion
import dev.octave.tv.sample.episode
import dev.octave.tv.settings.LocalPictureLimit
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

// Refreshes an open show page from the server after playing or marking watched.
internal val LocalRefreshShow = staticCompositionLocalOf<((String) -> Unit)?> { null }

// Fetches ready versions for the episode Play or Resume currently names, without delaying page opening.
internal val LocalEpisodeVersions = staticCompositionLocalOf<(suspend (String) -> List<SampleVersion>?)?> { null }

// A show's page: its picture, the title, the fact line and the description, then Play; the season tabs and the open
// season's episodes under them; Down past them shows the cast and details. The rail lies over the page.
@Composable
internal fun ShowPage(state: ShowPageState, rail: @Composable () -> Unit) {
    SeasonOpens(state)
    val page = state.page
    val episodeVersions = LocalEpisodeVersions.current
    val targetEpisodeId = state.targetEpisodeId
    val targetReady = state.isTargetReady
    LaunchedEffect(state, targetEpisodeId, targetReady, episodeVersions) {
        if (episodeVersions == null || targetEpisodeId == null || !targetReady) return@LaunchedEffect
        if (state.hasLoadedVersionsFor(targetEpisodeId)) return@LaunchedEffect
        val versions = episodeVersions(targetEpisodeId) ?: return@LaunchedEffect
        state.updateTargetVersions(targetEpisodeId, versions)
    }
    val pictureMarks = LocalPictureMarks.current
    val pictureLimit = LocalPictureLimit.current()
    if (pictureMarks != null) {
        val visitTried = remember(state.id) { mutableSetOf<String>() }
        val openSeason = page.seasons.getOrNull(state.season)
        LaunchedEffect(state.id, state.season, openSeason, pictureMarks, pictureMarks.contextVersion, pictureLimit) {
            if (pictureLimit != null || openSeason == null) return@LaunchedEffect
            val episodeIds = openSeason.episodes
                .filter { it.ready && !it.watched }
                .mapNotNull { it.id }
            if (episodeIds.isNotEmpty()) pictureMarks.request(episodeIds, visitTried)
        }
    }
    val setWatched = LocalSetTitleWatched.current
    SideEffect { state.offersWatched = setWatched != null }
    TitleBackdrop(
        page.show.title,
        page.art,
        state.rows,
        // With no seasons the words end where a film's do.
        footAt = if (state.noEpisodes) REST_FOOT else SHOW_FOOT,
        belowAt = SEASONS_AT,
        below = { if (!state.noEpisodes) SeasonsAndEpisodes(state) },
    ) { widest, opened, lettering ->
        PageWords(page.show.title, showMeta(page), state.rows, widest, opened, lettering)
        if (state.noEpisodes) {
            NoEpisodes(state, Modifier.padding(top = Tokens.sysSpaceL.tvDp))
        } else {
            PageButtons {
                ShowPlayButton(state)
                if (state.hasStartOver) {
                    val startOverLabel = stringResource(SharedR.string.action_start_over)
                    RoundButton(
                        icon = SharedR.drawable.ic_start_over,
                        caption = startOverLabel,
                        spoken = startOverLabel,
                        requester = state.startOverButton,
                        onFocused = { state.focused(ShowSpot.StartOver) },
                        onClick = state::startOver,
                    )
                }
                if (setWatched != null) ShowWatchedButton(state, state.watchedMenu)
                MoreButton(state.more, state.moreButton) { state.focused(ShowSpot.More) }
            }
        }
    }
    RowsFocus(state.rows)
    rail()
    MoreMenuLayer(state.more, state.moreButton)
    if (setWatched != null) {
        val refreshShow = LocalRefreshShow.current
        ShowWatchedOverlay(state, state.watchedMenu, setWatched)
        var episodeReturn by remember(state) { mutableStateOf<FocusRequester?>(null) }
        LaunchedEffect(state.episodeMenu.isOpen) {
            if (state.episodeMenu.isOpen) {
                episodeReturn = state.lastEpisodeRequester()
            } else {
                val target = episodeReturn ?: return@LaunchedEffect
                episodeReturn = null
                withFrameNanos {}
                target.requestFocus()
            }
        }
        SingleWatchedMenuOverlay(
            menu = state.episodeMenu,
            onSetWatched = setWatched,
            onSucceeded = { id, watched ->
                state.applyEpisodeWatchedById(id, watched)
                refreshShow?.invoke(state.id)
            },
            onClose = { state.episodeMenu.close() },
            heldContent = { item ->
                val season = state.page.seasons.getOrNull(state.season)
                val episodeIndex = season?.episodes?.indexOfFirst { it.id == item.id } ?: -1
                if (season != null && episodeIndex >= 0) {
                    val at = EpisodeAt(state.season, episodeIndex)
                    val facts = season.episodes[episodeIndex]
                    val watched = state.isEpisodeWatched(at)
                    if (season.hasStills) {
                        StillCardFace(facts, watched, focused = true)
                    } else {
                        EpisodeTileFace(facts, watched, focused = true)
                    }
                }
            },
        )
    }
}

@Composable
private fun SeasonsAndEpisodes(state: ShowPageState) {
    SeasonTabs(state)
    EpisodeTiles(state, Modifier.padding(top = TABS_TO_TILES.tvDp))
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

// "Play episode 1" with "Season 1, episode 1 · 51 min" under it; where Continue watching or the server's
// `continueEpisode` names an episode, words it accordingly. If that episode is not ready yet, displays the existing
// not-ready words instead of skipping ahead.
@Composable
private fun ShowPlayButton(state: ShowPageState) {
    val page = state.page
    val at = state.targetAt
    val facts = page.episode(at)
    val seasonNumber = page.seasons[at.season].number
    val active = state.activeContinue
    val limit = keptLimitName()
    val named = when {
        !facts.ready -> notReadyPlayWords(seasonNumber, facts.number, facts.title ?: active?.episode?.name, limit)
        active != null -> continueEpisodeWords(active.episode.copy(name = facts.title ?: active.episode.name), active.progress, limit)
        else -> playEpisodeWords(seasonNumber, facts.number, facts.minutes, limit)
    }
    val words = named.wholeParts(limit)
    PlayButton(
        words.action,
        words.line,
        words.spoken,
        watched = active?.progress?.watched?.takeIf { facts.ready },
        state.playButton,
        Modifier,
        onFocused = { state.focused(ShowSpot.Play) },
        onClick = state::playFirst,
    )
}

@Composable
private fun notReadyPlayWords(season: Int, number: Int?, name: String?, limit: String?): PlayWords {
    val action = when {
        name != null -> sharedWords(SharedR.string.action_play_named_episode, "name" to name)
        number == null -> sharedWords(SharedR.string.action_play_unnumbered)
        season == 0 -> sharedWords(SharedR.string.action_play_specials_episode_number, "episode" to number.toString())
        else -> sharedWords(SharedR.string.action_play_episode_number, "episode" to number.toString())
    }
    val which = episodeWhich(season, number)
    val line = factPair(which, sharedWords(SharedR.string.episode_not_ready))
    val spoken = when {
        name != null -> sharedWords(SharedR.string.episode_named_not_ready_to_play, "name" to name)
        number == null -> sharedWords(SharedR.string.episode_unnumbered_not_ready_to_play)
        else -> sharedWords(SharedR.string.episode_not_ready_to_play, "episode" to number.toString())
    }
    return namedPlayWords(action, limit, line, spoken)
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
            OctaveColors.textPrimary,
        )
    }
}

// "Season 1, episode 1 · 51 min".
@Composable
internal fun factPair(first: String, rest: String): String =
    sharedWords(SharedR.string.format_fact_pair, "first" to first, "rest" to rest)
