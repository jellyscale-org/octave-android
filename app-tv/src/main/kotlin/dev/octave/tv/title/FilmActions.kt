package dev.octave.tv.title

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.res.stringResource
import dev.octave.tv.home.runningTime
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Wide enough for a lifted button's ring to clear the next button: the lift moves its edge by 4% of its width.
private val BUTTONS_GAP = Tokens.sysSpaceL.tvDp

// The gap the split decision counts between the buttons: the gap the row had before it widened for the lift, so
// where Right and Down from Resume go is unchanged.
private val DECISION_GAP = 16.tvDp

// Resume (or Play), the play button carrying the place, then the watched button and More, on one row while they fit
// the words' column; where they would pass it, by measured width, the round buttons take the line under Resume,
// decided once at layout. Focus is the ring; nothing moves along the row. The buttons stand `BUTTONS_GAP` apart
// where the column has room, else closer, and never past the column's end.
@Composable
internal fun StageActions(state: FilmPageState, modifier: Modifier = Modifier) {
    Layout(
        contents = listOf(
            { FilmPlayButton(state, Modifier) },
            { state.underPlay.forEach { UnderPlayButton(state, it) } },
        ),
        modifier = modifier.drawnOnlyWhole(),
    ) { (play, rounds), constraints ->
        val loose = constraints.copy(minWidth = 0)
        val placedPlay = play.single().measure(loose)
        val placedRounds = rounds.map { it.measure(loose) }
        val roundsWidth = placedRounds.sumOf { it.width }
        val roundsHeight = placedRounds.maxOfOrNull { it.height } ?: 0
        val wideGap = BUTTONS_GAP.roundToPx()
        val narrowGap = DECISION_GAP.roundToPx()
        // Resume's measured width carries its lifted ring's room at its start; the decision counts the button
        // itself and the narrow gaps, as the row was decided before the lift.
        var playWidth = placedPlay.width
        repeat(2) { playWidth = placedPlay.width - liftedRingReach(playWidth.toDp(), BUTTON_LIFT).tvDp.roundToPx() }
        val decided = playWidth + narrowGap * placedRounds.size + roundsWidth
        // Past that, the round buttons must still fit beside Resume and its room.
        val leftover = constraints.maxWidth - placedPlay.width - roundsWidth
        val sideBySide = decided <= constraints.maxWidth && leftover >= 0
        state.actionsSplit = !sideBySide
        if (!sideBySide) {
            val roundsRoom = liftedRingReach(roundsHeight.toDp(), BUTTON_LIFT).tvDp.roundToPx()
            val start = minOf(roundsRoom, (constraints.maxWidth - roundsWidth).coerceAtLeast(0))
            val gap = fittedGap(constraints.maxWidth - start - roundsWidth, placedRounds.size - 1, wideGap)
            val height = placedPlay.height + wideGap + roundsHeight
            return@Layout layout(constraints.maxWidth, height) {
                placedPlay.place(0, 0)
                placeInLine(placedRounds, start, placedPlay.height + wideGap, gap, roundsHeight)
            }
        }
        val gap = fittedGap(leftover, placedRounds.size, wideGap)
        val height = maxOf(placedPlay.height, roundsHeight)
        layout(constraints.maxWidth, height) {
            placedPlay.place(0, (height - placedPlay.height) / 2)
            placeInLine(placedRounds, placedPlay.width + gap, (height - roundsHeight) / 2, gap, roundsHeight)
        }
    }
}

// The widest gap up to `wide` that `gaps` gaps can take out of `leftover` pixels.
private fun fittedGap(leftover: Int, gaps: Int, wide: Int): Int {
    if (gaps <= 0) return 0
    return minOf(wide, leftover / gaps).coerceAtLeast(0)
}

// Places buttons left to right from `start`, `gap` apart, each centred in a line `height` tall from `top`.
private fun Placeable.PlacementScope.placeInLine(buttons: List<Placeable>, start: Int, top: Int, gap: Int, height: Int) {
    var x = start
    buttons.forEach { button ->
        button.place(x, top + (height - button.height) / 2)
        x += button.width + gap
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

// The watched button reads "Mark as watched", then "Watched" with its check in rose on the rose tint; for a screen
// reader it is a toggle named "Watched", read as on or off. More opens its sheet.
@Composable
private fun UnderPlayButton(state: FilmPageState, button: FilmButton) {
    val onFocused = { state.focused(FilmSpot.Button(button)) }
    val requester = state.buttonRequesters.getValue(button)
    when (button) {
        FilmButton.Primary -> Unit
        FilmButton.Watched -> RoundButton(
            if (state.watched) SharedR.drawable.ic_mark_watched_fill else SharedR.drawable.ic_mark_watched,
            stringResource(if (state.watched) SharedR.string.state_watched else SharedR.string.action_mark_watched),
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
