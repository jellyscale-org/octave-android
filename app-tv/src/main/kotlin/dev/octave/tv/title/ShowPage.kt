package dev.octave.tv.title

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.platform.LocalDensity
import dev.octave.tv.rememberOpenGate
import kotlinx.coroutines.flow.filterNotNull

// A menu beside a show's choice, in canvas pixels: as wide as a film's.
private const val MENU_WIDTH = 616

// A show's page: the stage, the seasons and their episodes. An episode's page opens
// over it.
@Composable
internal fun ShowPage(state: ShowPageState, rail: @Composable () -> Unit) {
    EpisodePageFocus(state)
    val episodePage = state.episodePage
    if (episodePage != null) {
        FilmPage(episodePage, rail)
        return
    }
    val largest = LocalDensity.current.fontScale >= LARGEST_TEXT
    SideEffect { state.noteBlockShown = largest }
    ShowStage(state)
    rail()
    ChoiceMenuLayer(state.menus, MENU_WIDTH) { choiceValues(state.source, it.kind) }
    NoteSheet(state)
    EpisodeMenuSheet(state)
    ToastLayer(state.toast, aboveRow = state.pageMovedUp)
}

// An episode's page takes its opening focus once drawn; Back from it returns to its row once the show's page is
// drawn again. Presses wait meanwhile.
@Composable
private fun EpisodePageFocus(state: ShowPageState) {
    val openGate = rememberOpenGate()
    LaunchedEffect(state.episodePage) {
        val shown = state.episodePage ?: return@LaunchedEffect
        shown.focusOpening()
        withFrameNanos {}
        openGate()
    }
    // Collected, not keyed on the row: finishing the return clears it, which must not cancel the presses' release.
    LaunchedEffect(state) {
        snapshotFlow { state.returningTo }.filterNotNull().collect {
            withFrameNanos {}
            state.finishReturn()
            withFrameNanos {}
            openGate()
        }
    }
}
