package dev.octave.tv

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import dev.octave.tv.library.Loaded
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private const val POSTER_ROWS = 2

// What Home, Films or Shows shows in place of its titles: placeholders while they load; the reason's words and its
// button, which takes focus, when they can't load; and when there are none, a sentence with no button, focus resting
// on the tab (screens 02 and 05). Only Try again acts: OK leaves the words to be read.
@Composable
internal fun ListState(
    tab: Tab,
    list: Loaded<*>,
    button: FocusRequester,
    onRetry: () -> Unit,
    onEmpty: () -> Unit,
) {
    val inset = Modifier.padding(horizontal = Tokens.sysSpaceInsetX.tvDp, vertical = Tokens.sysSpaceM.tvDp)
    when (list) {
        Loaded.Loading -> {
            val width = Tokens.sysSizePosterWidth.tvDp
            Placeholders(POSTER_ROWS, width, width * 3 / 2, inset, columns = Tokens.sysLayoutColumns)
        }
        is Loaded.Problem -> {
            LaunchedEffect(list) { button.requestFocus() }
            Message(
                reasonHeading(list),
                reasonBody(list),
                MessageButton(buttonFor(list).words, button) {
                    if (buttonFor(list) == ProblemButton.TryAgain) onRetry()
                },
                inset,
            )
        }
        is Loaded.Ready -> {
            LaunchedEffect(Unit) { onEmpty() }
            val words = emptyWords(tab)
            Message(sharedWords(words.first), sharedWords(words.second), button = null, modifier = inset)
        }
    }
}

// The heading and sentence for a tab with no titles.
private fun emptyWords(tab: Tab): Pair<Int, Int> = when (tab) {
    Tab.Films -> SharedR.string.empty_films_title to SharedR.string.empty_films_body
    Tab.Shows -> SharedR.string.empty_shows_title to SharedR.string.empty_shows_body
    Tab.Home, Tab.Search -> SharedR.string.empty_library_title to SharedR.string.empty_library_body
}
