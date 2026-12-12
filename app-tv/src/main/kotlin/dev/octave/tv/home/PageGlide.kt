package dev.octave.tv.home

import androidx.compose.animation.core.Easing
import androidx.compose.runtime.withFrameNanos

private const val UNSET = -1L
private const val NANOS_PER_MILLI = 1_000_000f

// shortcut: one frame of a 60 Hz screen. The key came about a frame before the glide's first frame, so that frame
// already moves and the glide ends about `durationMillis` after the key; read the display's rate if a TV runs faster.
private const val FRAME_NANOS = 16_666_667L

// The page's glide to the place of focus: one movement over `durationMillis`, easing as `easing` does. The distance
// left is worked out again each frame, so a row laid out anew on the way is still met exactly, and the last frame
// ends on the place. Once there, the ring kept on the way is let go, in case its hand-over was never told.
internal suspend fun HomeState.glideToPlace(durationMillis: Int, easing: Easing) {
    list.scroll {
        var start = UNSET
        var eased = 0f
        while (eased < 1f) {
            withFrameNanos { now ->
                if (start == UNSET) start = now - FRAME_NANOS
                val next = easing.transform(((now - start) / NANOS_PER_MILLI / durationMillis).coerceAtMost(1f))
                val left = distanceToPlace()
                // The distance left shrinks as the easing says, whatever it has become since the last frame.
                val step = if (next >= 1f) left else left * (next - eased) / (1f - eased)
                scrollBy(step)
                eased = next
            }
        }
    }
    releaseRing()
}
