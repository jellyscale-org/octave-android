package dev.octave.tv

// What the focus gate judges a ring on: the screen once what has focus has stopped changing. A lift takes a moment to
// draw, and a busy device draws it late, so a single capture can catch it partway. Captures are taken apart, each
// pause longer than a lift, until two in a row agree, up to `limitMillis`. A capture that fails is taken again within
// the same limit. A screen that never settles is a failure, never a pass; one that settles is judged as drawn, so a
// ring that settles unlifted still fails.
internal sealed interface Settled<out T> {
    data class Shown<T>(val capture: T) : Settled<T>

    // `last` is the last capture taken, if any was, to show with the failure.
    data class Unsettled<T>(val why: String, val last: T?) : Settled<T>
}

internal const val SETTLE_LIMIT_MILLIS = 1_000

// `capture` is null where the capture failed; `release` frees a capture no longer needed; `elapsed` is the
// milliseconds since the first capture.
internal fun <T : Any> settledCapture(
    capture: () -> T?,
    agree: (T, T) -> Boolean,
    release: (T) -> Unit,
    elapsed: () -> Int,
    pause: () -> Unit,
    limitMillis: Int = SETTLE_LIMIT_MILLIS,
): Settled<T> {
    var last: T? = null
    while (true) {
        val next = capture()
        val earlier = last
        if (next != null && earlier != null && agree(earlier, next)) {
            release(earlier)
            return Settled.Shown(next)
        }
        if (next != null) {
            earlier?.let(release)
            last = next
        }
        val at = elapsed()
        if (at >= limitMillis) return Settled.Unsettled(unsettledWhy(last, at), last)
        pause()
    }
}

private fun unsettledWhy(last: Any?, at: Int): String {
    if (last == null) return "NO SCREENSHOT in $at ms"
    return "UNSETTLED focus: the ring was still changing $at ms after focus settled"
}

// Whether two screens draw rose on the same pixels inside `area`: what the ring's place and lift show.
internal fun Pixels.sameRoseAs(other: Pixels, area: PixelBox, isRose: (Int) -> Boolean): Boolean {
    val columns = maxOf(area.left, 0)..minOf(area.right, width - 1, other.width - 1)
    val lines = maxOf(area.top, 0)..minOf(area.bottom, height - 1, other.height - 1)
    return lines.all { line -> columns.all { column -> isRose(this[column, line]) == isRose(other[column, line]) } }
}
