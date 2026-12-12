package dev.octave.tv.title

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.octave.tv.sample.episode
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// On the stage: the action, then the watched button, which marks the episode the action plays, on one row.
// shortcut: the show's More (Remove from Continue watching; Mark as watched for the whole show) joins them once the
// server has place actions and can mark a whole show; until then it would hold nothing, so it isn't shown.
@Composable
internal fun ShowStageActions(state: ShowPageState, modifier: Modifier) {
    Row(
        modifier,
        // `l` apart, so the action's lifted ring clears the watched button.
        horizontalArrangement = Arrangement.spacedBy(Tokens.sysSpaceL.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ShowPlayButton(state, Modifier)
        val watched = state.isWatched(state.next)
        RoundButton(
            if (watched) SharedR.drawable.ic_mark_watched_fill else SharedR.drawable.ic_mark_watched,
            stringResource(if (watched) SharedR.string.state_watched else SharedR.string.action_mark_watched_short),
            stringResource(SharedR.string.state_watched),
            state.watched,
            onFocused = { state.focused(ShowSpot.Watched) },
            onClick = state::toggleWatched,
            on = watched,
        )
    }
}

@Composable
private fun ShowPlayButton(state: ShowPageState, modifier: Modifier) {
    val now = currentMinute()
    val action = showAction(state)
    PlayButton(
        action,
        actionLine(state, now, spoken = false),
        spokenPlay(action, actionLine(state, now, spoken = true)),
        actionPlace(state),
        state.action,
        modifier.drawnOnlyWhole(),
        onFocused = { state.focused(ShowSpot.Action) },
    ) { state.playEpisode(state.next, fromPlace = true) }
}

private fun actionPlace(state: ShowPageState): Float? {
    val facts = state.page.episode(state.next)
    if (facts.watched) return null
    return facts.place?.watched
}

// "Resume episode 4", whichever season is open; "Play episode 1" for one not started.
@Composable
private fun showAction(state: ShowPageState): String {
    val facts = state.page.episode(state.next)
    val underWay = facts.place != null && !facts.watched
    val episode = "episode" to facts.number.toString()
    if (underWay) return sharedWords(SharedR.string.action_resume_episode_number, episode)
    return sharedWords(SharedR.string.action_play_episode_number, episode)
}

// The action's second line: "Watched" for a show watched to the end; else the episode's place and when it ends, or
// when it ends from the start. In full words for a screen reader.
@Composable
private fun actionLine(state: ShowPageState, now: Long, spoken: Boolean): String? {
    if (state.page.show.watched) return stringResource(SharedR.string.state_watched)
    val facts = state.page.episode(state.next)
    val left = facts.place?.takeIf { !facts.watched }?.minutesLeft
    if (spoken) return spokenPlayLine(left, facts.minutes, now)
    return playLine(left, facts.minutes, now)
}
