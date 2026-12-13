package dev.octave.tv

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import dev.octave.tv.grid.GridLoading
import dev.octave.tv.library.Loaded
import dev.octave.tv.signin.GroundWordmark
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// What Films or Shows shows in place of its titles: posters' places while they load; the reason's words, its alert
// icon and its one button, which takes focus, when they can't load; and when there are none, what is missing on
// `server`, with no button, focus resting on the rail (`onRest`), so the viewer can always leave. Only Try again acts:
// OK leaves the words to be read.
// `stillChosen` says whether the tab this was composed for is still the one showing: focus is taken only while it is,
// so a failure that lands as another screen is chosen leaves focus where the viewer put it.
@Composable
internal fun ListState(
    tab: Tab,
    list: Loaded<*>,
    button: FocusRequester,
    server: String?,
    onRetry: () -> Unit,
    onRest: () -> Unit,
    stillChosen: () -> Boolean = { true },
) {
    when (list) {
        Loaded.Loading -> {
            // Focus rests on the rail while titles load, so the viewer can always leave.
            LaunchedEffect(tab) { if (stillChosen()) onRest() }
            GridLoading(loading = true)
        }
        is Loaded.Problem -> {
            // Two lists that fail the same way are one problem: the tab, so that the tab chosen next takes focus too.
            LaunchedEffect(tab, list) { if (stillChosen()) button.requestFocus() }
            WordsInPlace {
                Message(
                    reasonHeading(list),
                    reasonBody(list),
                    MessageButton(buttonFor(list).words, button) {
                        if (buttonFor(list) == ProblemButton.TryAgain) onRetry()
                    },
                )
            }
        }
        is Loaded.Ready -> {
            LaunchedEffect(tab) { if (stillChosen()) onRest() }
            val words = emptyWords(tab)
            // A screen with no title has the wordmark as its only decoration.
            WordsInPlace(wordmark = true, centered = tab == Tab.Home) {
                Message(
                    sharedWords(words.first),
                    sharedWords(words.second, "address" to (server ?: sharedWords(SharedR.string.empty_server_unnamed))),
                    button = null,
                    alert = false,
                )
            }
        }
    }
}

// Words where each screen's board draws them: Home's in the middle of the screen, and a grid's at the top, under the
// line its sort pill keeps. Both sit inside the safe area's edges, the rail's room aside, with the wordmark off the
// bottom right where the screen has no titles.
@Composable
private fun WordsInPlace(wordmark: Boolean = false, centered: Boolean = false, words: @Composable () -> Unit) {
    val place = if (centered) Alignment.CenterStart else Alignment.TopStart
    Box(Modifier.fillMaxSize(), contentAlignment = place) {
        if (wordmark) GroundWordmark()
        Box(
            Modifier.padding(
                start = CONTENT_START.tvDp,
                end = Tokens.sysSpaceInsetX.tvDp,
                top = (if (centered) Tokens.sysSpaceM else Tokens.sysSpace2xl).tvDp,
                bottom = Tokens.sysSpaceM.tvDp,
            ),
        ) { words() }
    }
}

// The heading and sentence for a tab with no titles: what is missing, and that anything added to the server shows up
// here.
private fun emptyWords(tab: Tab): Pair<Int, Int> = when (tab) {
    Tab.Films -> SharedR.string.empty_films_title to SharedR.string.empty_films_body
    Tab.Shows -> SharedR.string.empty_shows_title to SharedR.string.empty_shows_body
    Tab.Home -> SharedR.string.empty_home_title to SharedR.string.empty_home_body
}
