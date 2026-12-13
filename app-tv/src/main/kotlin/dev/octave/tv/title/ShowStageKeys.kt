package dev.octave.tv.title

import androidx.compose.ui.input.key.Key
import dev.octave.tv.sample.EpisodeAt

// A show's page: the note's More or its block; the action and the watched button on
// a row; the choices on a row under them; the season tabs, with one season its heading alone; the open season's cards.
internal class ShowStageKeys(private val state: ShowPageState) {
    private val oneSeason: Boolean get() = state.page.seasons.size == 1

    // Answers false for Left from the page's leftmost item, which the rail takes.
    fun press(at: ShowSpot, key: Key): Boolean {
        if (key == Key.DirectionLeft && isLeftmost(at)) return false
        when (at) {
            ShowSpot.NoteMore -> if (key == Key.DirectionDown) state.action.requestFocus()
            ShowSpot.Note -> state.pressOnNoteBlock(key)
            ShowSpot.NoEpisodes -> Unit
            ShowSpot.Action -> pressOnButton(key, before = null, after = { state.watched.requestFocus() })
            ShowSpot.Watched -> pressOnButton(key, before = { state.action.requestFocus() }, after = null)
            is ShowSpot.Row -> pressOnChoice(at.kind, key)
            is ShowSpot.Season -> pressOnTab(at.season, key)
            is ShowSpot.Episode -> pressOnCard(at.at, key)
        }
        return true
    }

    // Whether nothing lies left of a spot: the words, the action, and the first choice, tab or card.
    private fun isLeftmost(at: ShowSpot): Boolean = when (at) {
        ShowSpot.NoteMore, ShowSpot.Note, ShowSpot.NoEpisodes, ShowSpot.Action -> true
        ShowSpot.Watched -> false
        is ShowSpot.Row -> at.kind == state.rows.first()
        is ShowSpot.Season -> at.season == 0
        is ShowSpot.Episode -> at.at.episode == 0
    }

    // From the tabs or the cards, Back returns to the action, and the page moves back. Answers whether it stayed.
    fun back(): Boolean {
        if (!state.inList()) return false
        state.leaveTheList(ShowSpot.Action)
        return true
    }

    private fun pressOnButton(key: Key, before: (() -> Unit)?, after: (() -> Unit)?) {
        when (key) {
            Key.DirectionUp -> state.focusAboveActions()
            Key.DirectionDown -> state.rows.firstOrNull()?.let(state::focusRow) ?: below()
            Key.DirectionLeft -> before?.invoke()
            Key.DirectionRight -> after?.invoke()
        }
    }

    // Along the row, and between its lines where it wraps; Up from the first line to the action, Down from the last
    // below the stage.
    private fun pressOnChoice(kind: ChoiceKind, key: Key) {
        val index = state.rows.indexOf(kind)
        when (key) {
            Key.DirectionLeft -> state.rows.getOrNull(index - 1)?.let(state::focusRow)
            Key.DirectionRight -> state.rows.getOrNull(index + 1)?.let(state::focusRow)
            Key.DirectionUp -> state.menus.onLine(kind, step = -1)?.let(state::focusRow) ?: state.action.requestFocus()
            Key.DirectionDown -> state.menus.onLine(kind, step = 1)?.let(state::focusRow) ?: below()
        }
    }

    // The open season's tab; with one season, its row at the viewer's place.
    private fun below() {
        if (oneSeason) return state.enterSeason(state.season)
        state.pickUpSeason(state.season)
    }

    // Left and Right along the tabs, stopping at the ends; Down enters the season, as Select does.
    private fun pressOnTab(index: Int, key: Key) {
        when (key) {
            Key.DirectionUp -> aboveTheTabs()
            Key.DirectionDown -> state.enterSeason(index)
            Key.DirectionLeft -> if (index > 0) state.focusSeason(index - 1)
            Key.DirectionRight -> if (index < state.page.seasons.lastIndex) state.focusSeason(index + 1)
        }
    }

    // Left and Right along the cards, stopping at the ends; Up to the tabs, or with one season above them.
    private fun pressOnCard(at: EpisodeAt, key: Key) {
        val last = state.page.seasons[at.season].episodes.lastIndex
        when (key) {
            Key.DirectionUp -> if (oneSeason) aboveTheTabs() else state.focusSeason(at.season)
            Key.DirectionLeft -> if (at.episode > 0) state.focusEpisode(at.copy(episode = at.episode - 1))
            Key.DirectionRight -> if (at.episode < last) state.focusEpisode(at.copy(episode = at.episode + 1))
        }
    }

    // The first choice; with none, the action.
    private fun aboveTheTabs() {
        val first = state.rows.firstOrNull()
        state.leaveTheList(if (first == null) ShowSpot.Action else ShowSpot.Row(first))
    }
}
