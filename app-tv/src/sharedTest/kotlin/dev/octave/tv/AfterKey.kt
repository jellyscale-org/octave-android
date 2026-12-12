package dev.octave.tv

// What the focus gate reads right after a key. The accessibility tree can lag the screen by a few frames while a
// page glides, reporting no focus though the ring is already drawn; so a read with no visible focus is let through
// only while the screen shows a ring at that same moment, and only up to `limitMillis`. A read with no focus in the
// tree and no ring on the screen is a gap: focus lost or invisible, which the gate fails at once.
internal sealed interface AfterKey<out T> {
    data class Found<T>(val focused: T, val waitedMillis: Int) : AfterKey<T>

    data class Gap(val why: String) : AfterKey<Nothing>
}

// `read` is the visible focus the tree reports, or null; `ringDrawn` whether the screen shows a focus ring now.
internal fun <T> focusAfterKey(
    read: () -> T?,
    ringDrawn: () -> Boolean,
    pause: () -> Unit,
    pauseMillis: Int,
    limitMillis: Int,
): AfterKey<T> {
    var waited = 0
    while (true) {
        read()?.let { return AfterKey.Found(it, waited) }
        if (!ringDrawn()) return AfterKey.Gap("no focus in the tree and no ring on the screen $waited ms after the key")
        if (waited >= limitMillis) return AfterKey.Gap("no focus in the tree for $waited ms after the key")
        pause()
        waited += pauseMillis
    }
}
