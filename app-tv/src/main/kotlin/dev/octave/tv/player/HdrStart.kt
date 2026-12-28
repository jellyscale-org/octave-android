package dev.octave.tv.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.octave.player.DynamicRange
import kotlinx.coroutines.delay

// How long the first picture may take before the O shows on the black.
private const val LATE_MS = 5_000L

// Whether a film's start is on plain black: on a TV that shows HDR, until the film is known to come in SDR. A picture in
// HDR turns the TV, which may go black for it and would cut the O in two. So the O comes only after that, to open the
// film.
@Composable
internal fun startsOnBlack(request: PlayRequest, feed: FilmFeed, controls: PlayerControls, opening: Opening): Boolean {
    val context = LocalContext.current
    val tvShowsHdr = remember(request) { Players.showsHdr(context) }
    // The player open says nothing of the playback that replaces its own.
    val playsSdr = !controls.beingReplaced && controls.state.picture?.range == DynamicRange.SDR
    val inSdr = request.listedSdr || feed.sentHdr == false || playsSdr
    return tvShowsHdr && !inSdr && opening.isStart && !request.returning
}

// Whether the first picture is late. The time counts from Play, and afresh from each playback that replaces the one
// before (`attempt`), and from the end of the TV's change to the film's frame rate, for which it may go black too.
@Composable
internal fun pictureIsLate(ready: Boolean, controls: PlayerControls, attempt: Int): Boolean {
    val awaited = (!ready || controls.beingReplaced) && !controls.state.tvTakesRate
    var late by remember(awaited, attempt) { mutableStateOf(false) }
    LaunchedEffect(awaited, attempt) {
        if (!awaited) return@LaunchedEffect
        delay(LATE_MS)
        late = true
    }
    return late
}
