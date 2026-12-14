package dev.octave.tv

import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos

// The app shell's effects on focus and Back as screens replace one another.

// Once the player or a page has closed onto a tab's screen, the presses that waited go on to that screen, once it has
// its place back: its own effects ask for it as it is drawn again, by the frame after. A page the player closes onto
// opens the gate itself.
@Composable
internal fun OpenGateOnReturn(cover: Any?) {
    val openGate = rememberOpenGate()
    LaunchedEffect(cover) {
        if (cover != null) return@LaunchedEffect
        withFrameNanos {}
        withFrameNanos {}
        openGate()
    }
}

// Once Settings or the account menu has closed, the screen it was opened from takes its opening focus as it is drawn
// again; the account button takes it back, by the frame after, and the presses that waited go on to it. The presses go
// before `done`, so a Back held while the menu closed is judged with the button focused and the menu's own flag still
// set.
@Composable
internal fun BackOnTheAccountButton(closed: Boolean, rail: RailState, done: () -> Unit) {
    val openGate = rememberOpenGate()
    LaunchedEffect(closed) {
        if (!closed) return@LaunchedEffect
        withFrameNanos {}
        withFrameNanos {}
        rail.focus(null)
        openGate()
        done()
    }
}

// Back goes to the rail, unless `goToRail` answers that it didn't; with focus already there it is the system's, and
// leaves Octave, unless `leavesRail` takes it. Where focus is gets read when Back is pressed: a handler switched on
// and off by recomposition is a frame late for a quick key pair. `stays` answers whether the screen kept Back for itself. Back waits behind presses the gate
// holds.
@Composable
internal fun BackToRail(
    gate: KeyGate,
    rail: RailState,
    stays: () -> Boolean,
    leavesRail: () -> Boolean,
    goToRail: () -> Boolean,
) {
    val dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
    val latestStays by rememberUpdatedState(stays)
    val latestLeavesRail by rememberUpdatedState(leavesRail)
    val latestGoToRail by rememberUpdatedState(goToRail)
    DisposableEffect(dispatcher, rail) {
        val callback = object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (gate.holdsBack(::handleOnBackPressed)) return
                val kept = if (rail.hasFocus) latestLeavesRail() else latestStays() || latestGoToRail()
                if (kept) return
                // Stand aside and let the same Back through.
                isEnabled = false
                dispatcher.onBackPressed()
                isEnabled = true
            }
        }
        dispatcher.addCallback(callback)
        onDispose { callback.remove() }
    }
}
