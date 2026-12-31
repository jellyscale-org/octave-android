package dev.octave.tv.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import dev.octave.tv.PlaybackRuntime
import dev.octave.tv.home.RetryContinue
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleRow
import kotlinx.coroutines.asCoroutineDispatcher
import dev.octave.design.R as SharedR

// Home's rows once its rows and Continue watching have both answered: Continue watching first, where it holds a
// title, then the rest, then any genre rows loaded beneath. None while either loads, or where Home has no titles.
internal fun LibraryLists.homeRows(): List<SampleRow>? {
    val rows = home.readyValue()?.takeIf { it.isNotEmpty() } ?: return null
    if (continuing == Loaded.Loading) return null
    val titles = continuing.readyValue().orEmpty()
    val base = if (titles.isEmpty()) {
        rows
    } else {
        listOf(SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = titles)) + rows
    }
    return base + genreRows
}

// Home's lead: the newest title in Continue watching, which resumes, else one chosen from the first row's titles.
@Composable
internal fun rememberHomeLead(library: Library, lists: LibraryLists, rows: List<SampleRow>): Loaded<SampleCard?> {
    val resuming = lists.continuing.readyValue()?.firstOrNull() ?: return rememberLead(library, rows.first().cards)
    return Loaded.Ready(resuming)
}

// Try again on Continue watching, where it didn't load.
internal fun LibraryLists.continueRetry(): RetryContinue? {
    if (continuing !is Loaded.Problem) return null
    return ::retryContinuing
}

// Once a play ends, Continue watching is asked again, after the player's last report has gone, so it has the place
// the viewer just left.
@Composable
internal fun RefreshAfterPlaying(playing: Any?, lists: LibraryLists, onReturned: () -> Unit = {}) {
    val played = remember { booleanArrayOf(false) }
    LaunchedEffect(playing == null) {
        if (playing != null) {
            played[0] = true
            return@LaunchedEffect
        }
        if (!played[0]) return@LaunchedEffect
        played[0] = false
        onReturned()
        lists.refreshContinuing(after = reportsSent)
    }
}

internal val reportsSent = PlaybackRuntime.reports.asCoroutineDispatcher()
