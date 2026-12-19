package dev.octave.tv.title

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.octave.tv.home.spokenTimeLeft
import dev.octave.tv.home.timeLeft
import dev.octave.tv.sharedWords
import dev.octave.design.R as SharedR

// A play button's words: its action, the line under it, and both as a screen reader says them.
internal class PlayWords(val action: String, val line: String?, val spoken: String)

// A film's Resume: "Resume" over "1 h 12 min left, ends at 10:52 PM", or "Resume" alone where the server doesn't give
// the length.
@Composable
internal fun resumeFilmWords(minutesLeft: Int?): PlayWords {
    val action = stringResource(SharedR.string.action_resume)
    if (minutesLeft == null) return PlayWords(action, null, action)
    val now = currentMinute()
    val spoken = endsAt(spokenTimeLeft(minutesLeft), now, minutesLeft)
    return PlayWords(action, endsAt(timeLeft(minutesLeft), now, minutesLeft), spokenPlay(action, spoken))
}

// A show's Resume names its episode, "Resume “The Night Ferry”", or its number where it has no name, over "Season 2,
// episode 4 · 38 min left, ends at 10:20 PM"; the season and episode alone where the server doesn't give the length.
@Composable
internal fun resumeEpisodeWords(season: Int, number: Int, name: String?, minutesLeft: Int?): PlayWords {
    val action = name?.let { sharedWords(SharedR.string.action_resume_named_episode, "name" to it) }
        ?: sharedWords(SharedR.string.action_resume_episode_number, "episode" to number.toString())
    val which = sharedWords(
        SharedR.string.format_season_episode,
        "season" to season.toString(),
        "episode" to number.toString(),
    )
    if (minutesLeft == null) return PlayWords(action, which, spokenPlay(action, which))
    val now = currentMinute()
    val line = factPair(which, endsAt(timeLeft(minutesLeft), now, minutesLeft))
    val spoken = factPair(which, endsAt(spokenTimeLeft(minutesLeft), now, minutesLeft))
    return PlayWords(action, line, spokenPlay(action, spoken))
}
