package dev.octave.tv

import android.view.KeyEvent
import android.view.KeyEvent.ACTION_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// A sign-in ending takes AppShell away while Right's frame is pending; its cancelled scope must still open the gate.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GateOnLeaveTest {
    @Test
    fun cancellingTheFrameWaitOpensTheGate() = runBlocking {
        val gate = KeyGate()
        val scope = CoroutineScope(Dispatchers.Unconfined + StillFrame)
        var openings = 0
        holdGateForFrame(gate, scope) {
            openings++
            gate.open {}
        }

        assertTrue("Right did not hold the next press", gate.holds(KeyEvent(ACTION_DOWN, KEYCODE_DPAD_CENTER)))
        assertEquals(0, openings)

        scope.cancel()

        assertFalse("the gate still holds presses", gate.holds(KeyEvent(ACTION_DOWN, KEYCODE_DPAD_CENTER)))
        assertEquals(1, openings)
    }

    @Test
    fun aScopeCancelledBeforeRightOpensTheGate() = runBlocking {
        val gate = KeyGate()
        val scope = CoroutineScope(Dispatchers.Unconfined + StillFrame)
        scope.cancel()
        var openings = 0
        holdGateForFrame(gate, scope) {
            openings++
            gate.open {}
        }

        assertFalse("the gate still holds presses", gate.holds(KeyEvent(ACTION_DOWN, KEYCODE_DPAD_CENTER)))
        assertEquals(1, openings)
    }
}

// A frame clock that never draws, so the shell can leave while the wait is pending.
private object StillFrame : MonotonicFrameClock {
    override suspend fun <Result> withFrameNanos(onFrame: (frameTimeNanos: Long) -> Result): Result =
        suspendCancellableCoroutine {}
}
