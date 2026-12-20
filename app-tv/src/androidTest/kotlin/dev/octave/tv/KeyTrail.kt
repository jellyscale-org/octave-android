package dev.octave.tv

import android.os.SystemClock

// The remote's last presses and where focus settled after them, by the system's uptime, so a failed check says what
// led to it: each key's down and up as they were sent, which shows a stall between them, and focus after each step.
internal class KeyTrail(private val size: Int = 40) {
    private val lines = ArrayDeque<String>()

    @Synchronized
    fun add(line: String) {
        lines.addLast("${SystemClock.uptimeMillis()} $line")
        if (lines.size > size) lines.removeFirst()
    }

    @Synchronized
    override fun toString(): String = lines.joinToString("\n")
}
