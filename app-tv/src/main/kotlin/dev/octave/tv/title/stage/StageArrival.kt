package dev.octave.tv.title.stage

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import dev.octave.tv.ui.theme.OctaveTokens
import kotlinx.coroutines.flow.first

// Where a stage's wide picture is on its way in.
internal enum class ArrivalStep { Waiting, Fading, In }

internal class Arrival(atOnce: Boolean) {
    var step by mutableStateOf(if (atOnce) ArrivalStep.In else ArrivalStep.Waiting)

    // How far it has faded in, from 0 to 1. Read it as the stage is drawn.
    val share = Animatable(if (atOnce) 1f else 0f)
}

// How a stage's wide picture comes in. One that comes as the page opens is there at once (held invisible in `Stage`
// until its shade is read). One sent late, once a poster or a type card has stood in its place, waits for an open
// description to close and for its shade reading to finish, so the words, picture, and final shade arrive together.
@Composable
internal fun rememberArrival(
    shown: StageLoad.Shown?,
    page: PageStand?,
    shadeReady: () -> Boolean = { true },
): Arrival {
    val stand by rememberUpdatedState(page)
    val isReady by rememberUpdatedState(shadeReady)
    val tokens = OctaveTokens
    val arrival = remember(shown) { Arrival(atOnce = shown?.late != true) }
    LaunchedEffect(arrival) {
        if (arrival.step == ArrivalStep.In) return@LaunchedEffect
        // A closing description takes the page back to its top, which it may still be on its way to.
        snapshotFlow { stand.showsDescription() || stand.isScrolling() || !isReady() }.first { !it }
        arrival.step = ArrivalStep.Fading
        arrival.share.animateTo(1f, tween(tokens.sysMotionDurationCrossfade, easing = standardEasing(tokens)))
        arrival.step = ArrivalStep.In
    }
    return arrival
}

// Open, or not yet done closing.
private fun PageStand?.showsDescription(): Boolean = this != null && (description?.open == true || opened() > 0f)

private fun PageStand?.isScrolling(): Boolean = this != null && scroll.isScrollInProgress
