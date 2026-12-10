package dev.octave.tv.grid

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import java.util.Calendar
import java.util.TimeZone

internal const val MINUTE_MILLIS = 60_000L
private const val HALF_HOUR_MINUTES = 30

// The first time offered is at least this far away.
private const val EARLIEST_MINUTES = 45
private const val TIMES_OFFERED = 5

// The time now. Tests set their own, so that the times offered are always the same.
internal object TonightClock {
    var now: () -> Long = System::currentTimeMillis
}

private fun currentMinute(): Long {
    val now = TonightClock.now()
    return now - now % MINUTE_MILLIS
}

// Five times half an hour apart on the wall clock, the first a whole or half hour at least 45 minutes away, in the
// device's time zone. Across a change of clocks a wall time that does not exist, or comes again, is offered once.
internal fun finishTimes(now: Long, zone: TimeZone = TimeZone.getDefault()): List<Long> {
    val first = Calendar.getInstance(zone).apply {
        timeInMillis = now + EARLIEST_MINUTES * MINUTE_MILLIS
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        val past = get(Calendar.MINUTE) % HALF_HOUR_MINUTES
        if (past != 0) set(Calendar.MINUTE, get(Calendar.MINUTE) - past + HALF_HOUR_MINUTES)
    }
    val firstMinute = first.get(Calendar.MINUTE)
    val times = mutableListOf(first.timeInMillis)
    var step = 1
    while (times.size < TIMES_OFFERED) {
        // Set as wall-clock fields, so each step is half an hour on the clock, not of elapsed time.
        val next = (first.clone() as Calendar).apply { set(Calendar.MINUTE, firstMinute + step * HALF_HOUR_MINUTES) }
        if (next.timeInMillis > times.last()) times += next.timeInMillis
        step++
    }
    return times
}

// The time to finish by, shared by Films and Shows and kept while Octave is open. The clock moves on a minute at a
// time, so that when a title ends, and what fits, stays true.
internal class Tonight(finishBy: Long? = null) {
    var now by mutableLongStateOf(currentMinute())
        private set

    // When the chosen time is, or none for any time.
    var finishBy by mutableStateOf(finishBy)

    // The times offered, and the time in use among them in its place once the offered ones have moved past it.
    val times: List<Long>
        get() {
            val offered = finishTimes(now)
            val chosen = finishBy ?: return offered
            if (chosen in offered) return offered
            return (offered + chosen).sorted()
        }

    // A chosen time that has passed returns to any time.
    fun tick() {
        now = currentMinute()
        val chosen = finishBy ?: return
        if (chosen <= now) finishBy = null
    }

    // Whether the title would end by the chosen time if started now.
    // A title whose running time isn't known can't be said to.
    fun fits(minutesToGo: Int?): Boolean {
        val chosen = finishBy ?: return true
        if (minutesToGo == null) return false
        return now + minutesToGo * MINUTE_MILLIS <= chosen
    }

    // When the title would end if started now.
    fun endsAt(minutesToGo: Int): Long = now + minutesToGo * MINUTE_MILLIS

    companion object {
        val Saver: Saver<Tonight, Long> = Saver(
            save = { it.finishBy ?: -1L },
            restore = { saved -> Tonight(saved.takeIf { it >= 0 }).also(Tonight::tick) },
        )
    }
}
