package dev.octave.tv

// What the focus gate reads right after a key. The accessibility tree can lag the screen while a page glides,
// reporting no focus though the ring is drawn; so a read with no visible focus is let through while the screen shows
// a ring at that same moment, up to `limitMillis` after the key. Only within `graceMillis` of the key, the frame
// the key lands in, may the screen show no ring. Past that, a read with no focus in the tree and no ring on the
// screen is a gap: focus lost or invisible, which the gate fails at once.
internal sealed interface AfterKey<out T> {
    data class Found<T>(val focused: T, val waitedMillis: Int) : AfterKey<T>

    data class Gap(val why: String) : AfterKey<Nothing>
}

internal const val AFTER_KEY_GRACE_MILLIS = 200
internal const val AFTER_KEY_LIMIT_MILLIS = 2_000

// `read` is the visible focus the tree reports, or null; `ringDrawn` whether the screen shows a focus ring now;
// `elapsed` the milliseconds since the key.
internal fun <T> focusAfterKey(
    read: () -> T?,
    ringDrawn: () -> Boolean,
    elapsed: () -> Int,
    pause: () -> Unit,
    graceMillis: Int = AFTER_KEY_GRACE_MILLIS,
    limitMillis: Int = AFTER_KEY_LIMIT_MILLIS,
): AfterKey<T> {
    while (true) {
        val at = elapsed()
        read()?.let { return AfterKey.Found(it, at) }
        if (at >= limitMillis) return AfterKey.Gap("no focus in the tree $at ms after the key")
        if (!ringDrawn() && at > graceMillis) {
            return AfterKey.Gap("no focus in the tree and no ring on the screen $at ms after the key")
        }
        pause()
    }
}
