package dev.octave.tv.grid

import java.util.Calendar
import java.util.TimeZone

internal const val MINUTE_MILLIS = 60_000L

// The time now. Tests set their own, so that a clock time is always the same.
internal object TonightClock {
    var now: () -> Long = System::currentTimeMillis
}
