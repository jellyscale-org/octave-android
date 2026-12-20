package dev.octave.tv.home

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged

// Whether Home, built anew while it is shown, may take focus: never where the Home it replaces was replaced with focus
// on the rail, until focus comes into Home again or Home is shown afresh. A late answer, which may first send Home
// back to choosing its lead, leaves focus on the rail.
internal class HomeFocus {
    private var onScreen = false
    private var built: HomeState? = null
    private var leftOnRail = false

    // Called as Home is composed, before the Home it replaces is gone. Reading the rail here redraws nothing.
    fun built(home: HomeState?, railHasFocus: () -> Boolean) {
        if (home === built) return
        if (built != null && onScreen) leftOnRail = Snapshot.withoutReadObservation(railHasFocus)
        built = home
    }

    fun mayTake(): Boolean = !leftOnRail

    // Home, or its placeholders while it chooses its lead, on the screen.
    @Composable
    fun Shown(content: @Composable () -> Unit) {
        DisposableEffect(Unit) {
            onScreen = true
            leftOnRail = false
            onDispose { onScreen = false }
        }
        Box(Modifier.onFocusChanged { if (it.hasFocus) leftOnRail = false }) { content() }
    }
}
