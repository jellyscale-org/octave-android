package dev.octave.tv

// What the focus gate makes of one capture taken once focus has settled in the tree.
internal sealed interface Judged {
    data object Passed : Judged

    // A ring closes round focus, but not yet where its lift ends: a lift takes a moment to draw, and a busy device
    // draws it late.
    data class Lifting(val why: String) : Judged

    // Focus missing, clipped, wrong or outside the safe area: failed as soon as it is seen.
    data class Failed(val why: String) : Judged
}

internal sealed interface Settled<out T> {
    data class Passed<T>(val capture: T) : Settled<T>

    // `last` is the last capture taken, if any was, to show with the failure.
    data class Failed<T>(val why: String, val last: T?) : Settled<T>
}

internal const val SETTLE_LIMIT_MILLIS = 1_000

// Captures are judged until one passes within `limitMillis`. Only a ring still lifting is taken again; anything
// else wrong fails at the capture that shows it, and is never forgiven by a later one. A capture that fails to be
// taken is taken again within the same limit; a pass that comes past the limit is a failure. `elapsed` is the
// milliseconds since the first capture.
internal fun <T : Any> settledCapture(
    capture: () -> T?,
    judge: (T) -> Judged,
    release: (T) -> Unit,
    elapsed: () -> Int,
    pause: () -> Unit,
    limitMillis: Int = SETTLE_LIMIT_MILLIS,
): Settled<T> {
    var last: T? = null
    var lifting = ""
    while (true) {
        val next = capture()
        val at = elapsed()
        if (next != null) {
            last?.let(release)
            last = next
            when (val judged = judge(next)) {
                Judged.Passed -> {
                    if (at <= limitMillis) return Settled.Passed(next)
                    return Settled.Failed("UNSETTLED focus: passed only $at ms after focus settled", next)
                }
                is Judged.Failed -> return Settled.Failed(judged.why, next)
                is Judged.Lifting -> lifting = judged.why
            }
        }
        if (at >= limitMillis) return Settled.Failed(unsettledWhy(last, lifting, at), last)
        pause()
    }
}

private fun unsettledWhy(last: Any?, lifting: String, at: Int): String {
    if (last == null) return "NO SCREENSHOT in $at ms"
    return "$lifting, still $at ms after focus settled"
}
