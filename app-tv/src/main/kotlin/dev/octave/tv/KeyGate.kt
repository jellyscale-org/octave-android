package dev.octave.tv

import android.view.KeyEvent
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

// Holds the remote's presses while a screen is being replaced, and hands them on, in order, once the new screen has
// its focus. A press that arrived before the new screen was drawn would otherwise reach the screen being left, or
// nothing at all.
internal class KeyGate {
    private sealed interface Held {
        data class Key(val event: KeyEvent) : Held

        data class Back(val handle: () -> Unit) : Held
    }

    private val held = ArrayDeque<Held>()
    private var closed = false
    private var replaying = false
    private var dropping = false

    // The keys whose last press was dropped before its release came: the rest of it is dropped too.
    private val droppedDown = mutableSetOf<Int>()

    // Whether the viewer has pressed anything, held or not. The rest of a press made before Octave opened doesn't count.
    var pressed = false
        private set

    // From now until `open`, presses wait.
    fun close() {
        closed = true
    }

    // From now until `open`, presses do nothing, nor do those waiting: they aren't meant for the screen to come.
    fun closeAndDrop() {
        closed = true
        dropping = true
        held.filterIsInstance<Held.Key>().forEach { drop(it.event) }
        held.clear()
    }

    // Answers whether the press goes no further now: while the gate is closed, or behind presses still waiting.
    fun holds(event: KeyEvent): Boolean {
        if (replaying) return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) pressed = true
        if (dropping || isRestOfDropped(event)) {
            drop(event)
            return true
        }
        droppedDown -= event.keyCode
        if (!waits()) return false
        held.addLast(Held.Key(KeyEvent(event)))
        return true
    }

    // Back reaches the app through its own path, so it waits in the same line as the keys.
    fun holdsBack(handle: () -> Unit): Boolean {
        if (!waits()) return false
        if (dropping) return true
        held.addLast(Held.Back(handle))
        return true
    }

    private fun waits(): Boolean {
        if (replaying) return false
        return closed || held.isNotEmpty()
    }

    private fun drop(event: KeyEvent) {
        if (event.action == KeyEvent.ACTION_UP) droppedDown -= event.keyCode else droppedDown += event.keyCode
    }

    // A repeat or the release of a press whose start was dropped, rather than a new press.
    private fun isRestOfDropped(event: KeyEvent): Boolean {
        val startsAPress = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        return !startsAPress && event.keyCode in droppedDown
    }

    // Hands the waiting presses on, in order. One that replaces the screen again closes the gate, and the rest wait
    // for that screen.
    fun open(dispatch: (KeyEvent) -> Unit) {
        closed = false
        dropping = false
        while (!closed) {
            val next = held.removeFirstOrNull() ?: return
            replaying = true
            try {
                when (next) {
                    is Held.Key -> dispatch(next.event)
                    is Held.Back -> next.handle()
                }
            } finally {
                replaying = false
            }
        }
    }
}

// Holds presses until the screen drawn on the next frame has its focus. A cancelled wait must still open the gate.
internal fun holdGateForFrame(gate: KeyGate, scope: CoroutineScope, openGate: () -> Unit) {
    gate.close()
    // ATOMIC starts the body even when the shell has already left, so the gate is opened by the finally.
    scope.launch(start = CoroutineStart.ATOMIC) {
        try {
            withFrameNanos {}
        } finally {
            openGate()
        }
    }
}

internal val LocalKeyGate = staticCompositionLocalOf { KeyGate() }

// Opens the gate, handing the waiting presses to the activity as the remote sent them.
@Composable
internal fun rememberOpenGate(): () -> Unit {
    val gate = LocalKeyGate.current
    val activity = LocalActivity.current
    return remember(gate, activity) { { gate.open { event -> activity?.dispatchKeyEvent(event) } } }
}
