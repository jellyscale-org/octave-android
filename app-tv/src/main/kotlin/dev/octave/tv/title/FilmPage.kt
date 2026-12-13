package dev.octave.tv.title

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import dev.octave.tv.ui.theme.isLargeText

// A menu beside a choice, in canvas pixels.
private const val MENU_WIDTH = 616

// A film's page, or an episode's: below 130% the stage, with the words at its foot (FilmStage); from 130% one column
// (FilmLargePage). The rail lies over the page, under its menus and sheets.
@Composable
internal fun FilmPage(state: FilmPageState, rail: @Composable () -> Unit) {
    val large = isLargeText()
    SideEffect { state.large = large }
    if (large) FilmLargePage(state) else FilmStage(state)
    rail()
    ChoiceMenuLayer(state.menus, MENU_WIDTH) { choiceValues(state.source, it.kind) }
    AboutSheet(state)
    ActionSheetLayer(state.more, state.page.film.title, detail = { startOverDetail(state, it) }, onAction = state::act)
    ToastLayer(state.toast)
}
