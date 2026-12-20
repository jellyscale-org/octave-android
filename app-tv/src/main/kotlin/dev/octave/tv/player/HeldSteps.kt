package dev.octave.tv.player

private const val SECOND_MS = 1_000L
private const val HALF_MINUTE_MS = 30_000L
private const val MINUTE_MS = 60_000L
private const val TWO_MINUTES_MS = 120_000L

// How far each repeat of a held Left or Right moves the marker, `heldMs` after the key went down: the skip step for
// the first second, then 30 s, then 1 min, each for a second, then 2 min.
internal fun heldStepMs(heldMs: Long, skipMs: Long): Long = when {
    heldMs < SECOND_MS -> skipMs
    heldMs < 2 * SECOND_MS -> HALF_MINUTE_MS
    heldMs < 3 * SECOND_MS -> MINUTE_MS
    else -> TWO_MINUTES_MS
}
