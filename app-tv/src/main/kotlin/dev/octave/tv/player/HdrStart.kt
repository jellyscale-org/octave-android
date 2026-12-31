package dev.octave.tv.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.octave.player.DynamicRange
import dev.octave.player.displaySwitchesFrameRateWithBlank
import kotlinx.coroutines.delay

// How long the first picture may take before the O shows on the black.
private const val LATE_MS = 5_000L

internal fun shouldStartOnBlack(
    tvShowsHdr: Boolean,
    inSdr: Boolean,
    switchesFrameRateWithBlank: Boolean,
    isStart: Boolean,
    returning: Boolean,
): Boolean = (switchesFrameRateWithBlank || (tvShowsHdr && !inSdr)) && isStart && !returning

// Whether a film's start is on plain black: whenever the TV may blank the screen, either for HDR on a TV that shows
// it until the film is known to come in SDR, or for a frame-rate switch that is not seamless. That keeps the O from
// being cut in two, so it comes once to open the film.
@Composable
internal fun startsOnBlack(request: PlayRequest, feed: FilmFeed, controls: PlayerControls, opening: Opening): Boolean {
    val context = LocalContext.current
    val tvShowsHdr = remember(request) { Players.showsHdr(context) }
    val switchesRate = remember(request) { displaySwitchesFrameRateWithBlank(context, controls.matchFrameRate()) }
    val rememberedSdr = remember(request) {
        val server = request.source as? PlaySource.Server ?: return@remember false
        val url = server.signIns.active.value?.server?.url ?: return@remember false
        RememberedRanges.of(context).isSdr(url, server.titleId)
    }
    // The player open says nothing of the playback that replaces its own.
    val playsSdr = !controls.beingReplaced && controls.state.picture?.range == DynamicRange.SDR
    val inSdr = request.listedSdr || rememberedSdr || feed.sentHdr == false || playsSdr
    return shouldStartOnBlack(tvShowsHdr, inSdr, switchesRate, opening.isStart, request.returning)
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
