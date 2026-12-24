package dev.octave.tv.title

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.octave.tv.home.runningTime
import dev.octave.tv.home.spokenTimeLeft
import dev.octave.tv.home.timeLeft
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.settings.LocalPictureLimit
import dev.octave.tv.settings.limitName
import dev.octave.tv.sharedWords
import dev.octave.design.R as SharedR

// A play button's words: its action, the line under it, and both as a screen reader says them.
internal class PlayWords(val action: String, val line: String?, val spoken: String)

// How Play or Resume names an episode: by its name, else as the unnumbered episode, else by its number among the
// specials or in its season.
private class EpisodeActions(
    @StringRes val named: Int,
    @StringRes val unnumbered: Int,
    @StringRes val specials: Int,
    @StringRes val numbered: Int,
)

private val RESUME_ACTIONS = EpisodeActions(
    SharedR.string.action_resume_named_episode,
    SharedR.string.action_resume_unnumbered,
    SharedR.string.action_resume_specials_episode_number,
    SharedR.string.action_resume_episode_number,
)

private val PLAY_ACTIONS = EpisodeActions(
    SharedR.string.action_play_named_episode,
    SharedR.string.action_play_unnumbered,
    SharedR.string.action_play_specials_episode_number,
    SharedR.string.action_play_episode_number,
)

// "Up to 720p" while this TV keeps a picture limit.
@Composable
internal fun keptLimitName(): String? {
    val limit = LocalPictureLimit.current() ?: return null
    return limitName(limit)
}

// A film's Resume:"Resume" over "1 h 12 min left, ends at 10:52 PM", or "Resume" alone where the server doesn't give
// the length. A version, where the page names one, comes first on the line.
@Composable
internal fun resumeFilmWords(minutesLeft: Int?, version: String? = null): PlayWords {
    val action = stringResource(SharedR.string.action_resume)
    if (minutesLeft == null) return namedPlayWords(action, version, null, null)
    val now = currentMinute()
    val spoken = endsAt(spokenTimeLeft(minutesLeft), now, minutesLeft)
    return namedPlayWords(action, version, endsAt(timeLeft(minutesLeft), now, minutesLeft), spoken)
}

// A film's button words, its line and spoken line led by the version's name where there is one to name.
@Composable
internal fun namedPlayWords(action: String, version: String?, line: String?, spoken: String?): PlayWords {
    if (version == null) return PlayWords(action, line, spokenPlay(action, spoken))
    val named = spoken?.let { twoFacts(version, it) } ?: version
    return PlayWords(action, metaLine(listOfNotNull(version, line)), spokenPlay(action, named))
}

// An episode from Continue watching, named as `episodeAction` names it. From a place, "Resume “The Night Ferry”" over
// "Season 2, episode 4 · 38 min left, ends at 10:20 PM"; at its start, "Play “The Night Ferry”" over "Season 2,
// episode 4 · Ends at 10:20 PM". Where the server doesn't give the length, the season and episode alone.
@Composable
internal fun continueEpisodeWords(episode: SampleFirstEpisode, progress: SampleProgress, limit: String? = null): PlayWords {
    val actions = if (progress.started) RESUME_ACTIONS else PLAY_ACTIONS
    val action = episodeAction(actions, episode.season, episode.number, episode.name)
    val which = episodeWhich(episode.season, episode.number)
    val now = currentMinute()
    val line = placeLine(progress, now, spoken = false)?.let { factPair(which, it) } ?: which
    val spoken = placeLine(progress, now, spoken = true)?.let { factPair(which, it) } ?: which
    return namedPlayWords(action, limit, line, spoken)
}

// A show's Play from its start: "Play episode 1" over "Season 1, episode 1 · 51 min", the running time where
// reported; "Play Specials, episode 3" over "Specials, episode 3" for a special.
@Composable
internal fun playEpisodeWords(season: Int, number: Int?, minutes: Int?, limit: String? = null): PlayWords {
    val action = episodeAction(PLAY_ACTIONS, season, number, name = null)
    val which = episodeWhich(season, number)
    val line = minutes?.let { factPair(which, runningTime(it)) } ?: which
    return namedPlayWords(action, limit, line, line)
}

// The words as they are, or where a picture limit leads them, breaking only between the line's parts when it is too
// long for one.
internal fun PlayWords.wholeParts(limit: String?): PlayWords {
    if (limit == null) return this
    val whole = line?.split(" · ")?.joinToString(" · ") { it.replace(' ', ' ') }
    return PlayWords(action, whole, spoken)
}

@Composable
private fun episodeAction(actions: EpisodeActions, season: Int, number: Int?, name: String?): String {
    if (name != null) return sharedWords(actions.named, "name" to name)
    if (number == null) return sharedWords(actions.unnumbered)
    val episode = "episode" to number.toString()
    if (season == 0) return sharedWords(actions.specials, episode)
    return sharedWords(actions.numbered, episode)
}

// Where the episode sits: "Season 2, episode 4", "Specials, episode 3", or its season alone where it has no number.
@Composable
internal fun episodeWhich(season: Int, number: Int?): String {
    if (number == null) return seasonName(season)
    val episode = "episode" to number.toString()
    if (season == 0) return sharedWords(SharedR.string.format_specials_episode, episode)
    return sharedWords(SharedR.string.format_season_episode, "season" to season.toString(), episode)
}

// The place's words: the time left from a place, when it ends from the start; none where the length isn't known.
@Composable
private fun placeLine(progress: SampleProgress, now: Long, spoken: Boolean): String? {
    val minutes = progress.minutesLeft
    if (!progress.started) return playLine(null, minutes, now)
    if (spoken) return spokenPlayLine(minutes, null, now)
    return playLine(minutes, null, now)
}
