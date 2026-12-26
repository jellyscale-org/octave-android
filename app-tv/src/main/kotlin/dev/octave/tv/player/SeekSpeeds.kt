package dev.octave.tv.player

// How long each speed takes to cross the whole title, the slowest first, and the least a second of holding moves.
private val CROSSES_IN_MS = listOf(240_000L, 60_000L, 20_000L)
private const val LEAST_PER_SECOND_MS = 10_000L

internal val SEEK_SPEEDS = CROSSES_IN_MS.size

// Left or Right is held once it has been down this long. The hold then goes up a speed each time this much of it passes.
internal const val HELD_AFTER_MS = 400L
private const val SPEEDS_UP_EVERY_MS = 1_500L

// A press adds to the one before it when it begins within this long of that one's release.
internal const val PRESSES_WITHIN_MS = 500L

// A held key that has not repeated for this long may have been let go unheard, so the marker stops. Android repeats a
// held key every 50 ms, unless the TV's maker chose another pace.
internal const val UNHEARD_AFTER_MS = 2_000L

// The speed, from 1, that a hold has reached `heldMs` after it began at `firstSpeed`.
internal fun seekSpeed(heldMs: Long, firstSpeed: Int): Int =
    (firstSpeed + heldMs / SPEEDS_UP_EVERY_MS).coerceAtMost(SEEK_SPEEDS.toLong()).toInt()

// How far a hold that began at `firstSpeed` has moved the marker in `heldMs`. Worked out from the time alone, so how
// often it is asked changes nothing.
internal fun seekDistance(heldMs: Long, firstSpeed: Int, lengthMs: Long): Long =
    (firstSpeed..SEEK_SPEEDS).sumOf { speed ->
        val begins = (speed - firstSpeed) * SPEEDS_UP_EVERY_MS
        val ends = if (speed == SEEK_SPEEDS) Long.MAX_VALUE else begins + SPEEDS_UP_EVERY_MS
        distanceAt(speed, heldMs.coerceIn(begins, ends) - begins, lengthMs)
    }

private fun distanceAt(speed: Int, forMs: Long, lengthMs: Long): Long =
    maxOf(forMs * lengthMs / CROSSES_IN_MS[speed - 1], forMs * LEAST_PER_SECOND_MS / 1_000)
