package dev.octave.tv.title

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import dev.octave.tv.home.runningTime
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Wide enough for Resume's lifted ring to clear the round buttons: the lift moves its edge by 4% of its width,
// up to the words column's width.
private val BUTTONS_GAP = Tokens.sysSpaceL.tvDp

// The gap the split decision counts between Resume and the round buttons, in canvas pixels: the width the row
// had before the placement gap widened, so where Right and Down from Resume go is unchanged.
private const val DECISION_GAP = 16

// Resume (or Play), the play button carrying the place, then the watched button and More, on one row while they fit
// the words' column; where they would pass it, by measured width, the round buttons take the line under Resume,
// decided once at layout. Focus is the ring; nothing moves along the row.
@Composable
internal fun StageActions(state: FilmPageState, modifier: Modifier = Modifier) {
    Layout(
        contents = listOf(
            { FilmPlayButton(state, Modifier) },
            {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(BUTTONS_GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    state.underPlay.forEach { UnderPlayButton(state, it) }
                }
            },
        ),
        modifier = modifier.drawnOnlyWhole(),
    ) { (play, rounds), constraints ->
        val placedPlay = play.single().measure(constraints.copy(minWidth = 0))
        val placedRounds = rounds.single().measure(constraints.copy(minWidth = 0))
        val gap = BUTTONS_GAP.roundToPx()
        // Resume's measured width carries its lifted ring's room at its start; the decision counts the button
        // itself, less that room, and the narrower gap the split was decided by before the widening.
        var playWidth = placedPlay.width
        repeat(2) { playWidth = placedPlay.width - liftedRingReach(playWidth, BUTTON_LIFT) }
        val sideBySide = playWidth + DECISION_GAP + placedRounds.width <= constraints.maxWidth
        state.actionsSplit = !sideBySide
        if (!sideBySide) {
            val height = placedPlay.height + gap + placedRounds.height
            val roundsRoom = liftedRingReach(placedRounds.height, BUTTON_LIFT)
            return@Layout layout(constraints.maxWidth, height) {
                placedPlay.place(0, 0)
                placedRounds.place(roundsRoom, placedPlay.height + gap)
            }
        }
        val height = maxOf(placedPlay.height, placedRounds.height)
        layout(constraints.maxWidth, height) {
            placedPlay.place(0, (height - placedPlay.height) / 2)
            placedRounds.place(placedPlay.width + gap, (height - placedRounds.height) / 2)
        }
    }
}

// "Resume" with "1 h 12 min left, ends at 22:52" and the ring; or "Play" with "Ends at 23:14".
@Composable
private fun FilmPlayButton(state: FilmPageState, modifier: Modifier) {
    val film = state.page.film
    val place = film.place?.takeIf { state.hasPlace }
    val now = currentMinute()
    val action = stringResource(if (place != null) SharedR.string.action_resume else SharedR.string.action_play)
    val spoken = spokenPlay(action, spokenPlayLine(place?.minutesLeft, film.minutes, now))
    PlayButton(
        action,
        playLine(place?.minutesLeft, film.minutes, now),
        spoken,
        place?.watched,
        state.buttonRequesters.getValue(FilmButton.Primary),
        modifier.drawnOnlyWhole(),
        onFocused = { state.focused(FilmSpot.Button(FilmButton.Primary)) },
        onClick = state::playPrimary,
    )
}

// The watched button reads "Mark watched", then "Watched" with its check in rose on the rose tint; for a screen
// reader it is a toggle named "Watched", read as on or off. More opens its sheet.
@Composable
private fun UnderPlayButton(state: FilmPageState, button: FilmButton) {
    val onFocused = { state.focused(FilmSpot.Button(button)) }
    val requester = state.buttonRequesters.getValue(button)
    when (button) {
        FilmButton.Primary -> Unit
        FilmButton.Watched -> RoundButton(
            if (state.watched) SharedR.drawable.ic_mark_watched_fill else SharedR.drawable.ic_mark_watched,
            stringResource(if (state.watched) SharedR.string.state_watched else SharedR.string.action_mark_watched_short),
            stringResource(SharedR.string.state_watched),
            requester,
            onFocused,
            onClick = state::toggleWatched,
            on = state.watched,
        )
        FilmButton.More -> {
            val more = stringResource(SharedR.string.action_more)
            RoundButton(SharedR.drawable.ic_more, more, more, requester, onFocused, onClick = state::openMore)
        }
    }
}

// Start over in More gives the running time and when it ends from now: "2 h 28 min, ends at 00:08".
@Composable
internal fun startOverDetail(state: FilmPageState, action: SheetAction): SheetDetail? {
    if (action != SheetAction.StartOver) return null
    val minutes = state.page.film.minutes ?: return null
    val now = currentMinute()
    return SheetDetail(endsAt(runningTime(minutes), now, minutes), endsAt(spokenLength(minutes), now, minutes))
}
