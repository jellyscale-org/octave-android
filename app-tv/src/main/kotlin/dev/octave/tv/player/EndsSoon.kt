package dev.octave.tv.player

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.tv.sharedWords
import kotlinx.coroutines.delay
import dev.octave.design.R as SharedR

private const val SHOWN_BY_ITSELF_MS = 10_000L

// The server's warning that the conversion behind the film may stop. Its notice shows once by itself, until its time is
// up or Back ends it, and from then on only beside the player bar for as long as the warning lasts.
internal class EndsSoonWarning {
    enum class Phase {
        None,
        ByItself,
        WithBar,

        // Back ended it with the bar up: it comes back with the next bar, so that Back is seen to do something.
        AfterThisBar,
    }

    var phase by mutableStateOf(Phase.None)
        private set

    fun hear(coming: Boolean, alreadySaid: Boolean) {
        phase = when {
            !coming -> Phase.None
            alreadySaid -> Phase.WithBar
            else -> Phase.ByItself
        }
    }

    fun clear() {
        phase = Phase.None
    }

    fun onScreen(barShows: Boolean): Boolean = phase == Phase.ByItself || (phase == Phase.WithBar && barShows)

    fun timeUp() {
        if (phase == Phase.ByItself) phase = Phase.WithBar
    }

    fun barGone() {
        if (phase == Phase.AfterThisBar) phase = Phase.WithBar
    }

    // Whether there was a notice showing by itself for Back to end.
    fun dismiss(barShows: Boolean): Boolean {
        if (phase != Phase.ByItself) return false
        phase = if (barShows) Phase.AfterThisBar else Phase.WithBar
        return true
    }
}

// Announced when it shows by itself, and not each time it comes up with the bar.
@Composable
internal fun BoxScope.EndsSoonNotice(controls: PlayerControls, address: String?) {
    val warning = controls.endsSoon
    LaunchedEffect(warning, warning.phase) {
        if (warning.phase != EndsSoonWarning.Phase.ByItself) return@LaunchedEffect
        delay(SHOWN_BY_ITSELF_MS)
        warning.timeUp()
    }
    LaunchedEffect(warning.phase, controls.barShows) {
        if (!controls.barShows) warning.barGone()
    }
    if (!controls.endsSoonShows) return
    val knownAddress = address?.takeIf { it.isNotBlank() }
    Notice(
        SharedR.drawable.ic_clock,
        sharedWords(SharedR.string.player_ends_soon_title),
        sharedWords(
            SharedR.string.player_ends_soon_body,
            "address" to knownAddress.orEmpty(),
            "addressKnown" to if (knownAddress == null) "other" else "yes",
        ),
        announced = warning.phase == EndsSoonWarning.Phase.ByItself,
    )
}
