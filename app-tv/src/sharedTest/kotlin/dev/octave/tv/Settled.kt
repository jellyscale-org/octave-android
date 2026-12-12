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

// The box the rose takes inside `area`, or null where none is drawn: where a ring is and how far it has lifted. A
// rose caret blinking inside a field's ring leaves it as it is.
internal fun Pixels.roseBox(area: PixelBox, isRose: (Int) -> Boolean): PixelBox? {
    val columns = maxOf(area.left, 0)..minOf(area.right, width - 1)
    val lines = maxOf(area.top, 0)..minOf(area.bottom, height - 1)
    val rose = lines.flatMap { line -> columns.filter { column -> isRose(this[column, line]) }.map { it to line } }
    if (rose.isEmpty()) return null
    return PixelBox(rose.minOf { it.first }, rose.minOf { it.second }, rose.maxOf { it.first }, rose.maxOf { it.second })
}
