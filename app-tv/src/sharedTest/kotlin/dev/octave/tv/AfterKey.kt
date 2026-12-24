package dev.octave.tv

// What the focus gate reads right after a key. The accessibility tree can lag the screen while a page glides,
// reporting no focus though the ring is drawn; so a read with no visible focus is let through while the screen shows
// a ring at that same moment, up to `limitMillis` after the key. A read with no focus in the tree and no ring on the
// screen is a gap: focus lost or invisible, which the gate fails at once.
//
// A key to or from a title's cast may have one more read (`mayReadAgain`). A read asks the app for one part of the page
// after another, and one frame of that move swaps the page for the cast: a read under way then can miss both, though
// focus is on one of them throughout, and the cast draws no ring to show it. The move has one such frame, so the next
// read, at once, has nothing to miss.
internal sealed interface AfterKey<out T> {
    data class Found<T>(val focused: T, val waitedMillis: Int) : AfterKey<T>

    data class Gap(val why: String) : AfterKey<Nothing>
}

internal const val AFTER_KEY_LIMIT_MILLIS = 2_000

// `read` is the visible focus the tree reports, or null; `ringDrawn` whether the screen shows a focus ring now;
// `elapsed` the milliseconds since the key.
internal fun <T> focusAfterKey(
    read: () -> T?,
    ringDrawn: () -> Boolean,
    elapsed: () -> Int,
    pause: () -> Unit,
    mayReadAgain: Boolean = false,
    limitMillis: Int = AFTER_KEY_LIMIT_MILLIS,
): AfterKey<T> {
    var readsAgain = mayReadAgain
    while (true) {
        val at = elapsed()
        // Focus the tree reports only past the limit is not found in time.
        if (at >= limitMillis) return AfterKey.Gap("no focus in the tree $at ms after the key")
        read()?.let { return AfterKey.Found(it, at) }
        if (readsAgain) {
            readsAgain = false
            continue
        }
        if (!ringDrawn()) {
            return AfterKey.Gap("no focus in the tree and no ring on the screen $at ms after the key")
        }
        pause()
    }
}
