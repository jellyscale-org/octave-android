package dev.octave.tv

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.tv.home.HomeScreen
import dev.octave.tv.home.HomeState
import dev.octave.tv.home.RowState
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.ui.theme.OctaveTheme
import kotlin.math.roundToInt
import dev.octave.design.R as SharedR

private const val FRAME_MILLIS = 16
private const val SETTLE_FRAMES = 90
private const val RING_SCAN_ROOM = 48f
private val ringScratch = ThreadLocal.withInitial { IntArray(0) }

// One drawn frame of a row while a key is held and after: where it has scrolled to, in pixels, which card has
// focus, how many pixels of that card are on screen, and how many pixels of its focus ring are drawn.
internal data class Frame(val held: Boolean, val scroll: Int, val card: Int, val visible: Int, val ring: Int)

// Home as a lead over one row of `cards`, with focus on the row's first card, as after Down from the lead. Rows are as
// Home's sample ones.
internal fun rowHome(cards: List<SampleCard>): HomeState {
    val lead = SampleCard("The Lead", SampleKind.Film(1999, 100), "A note.")
    val row = SampleRow(SharedR.string.heading_recently_added, false, cards)
    return HomeState(lead, listOf(row), topRow = 0)
}

// Home with one row of posters, long enough to hold a key along.
internal fun longRowHome(cards: Int): HomeState =
    rowHome(List(cards) { SampleCard("Poster ${it + 1}", SampleKind.Film(2000 + it), "A note.") })

// Shows Home to a remote and stops the clock. A TV is never in touch mode, where nothing can take focus, and
// Robolectric's window starts in it, so the activity opens again once it is off.
internal fun AndroidComposeTestRule<*, ComponentActivity>.showToRemote(
    scenario: ActivityScenario<ComponentActivity>,
    home: HomeState,
    reducedMotion: Boolean = false,
    pictures: PictureSource? = null,
) {
    drawPicturesInStep()
    InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    var inTouchMode = false
    scenario.onActivity { activity -> inTouchMode = activity.window.decorView.isInTouchMode }
    if (inTouchMode) {
        scenario.recreate()
    }
    scenario.onActivity(::restorePicturesWhenClosed)
    runOnUiThread {
        activity.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = reducedMotion) {
                if (pictures != null) {
                    CompositionLocalProvider(LocalPictureSource provides pictures) {
                        HomeScreen(home, onOpen = { _, _, _ -> }, onPlay = {})
                    }
                } else {
                    HomeScreen(home, onOpen = { _, _, _ -> }, onPlay = {})
                }
            }
        }
    }
    waitForIdle()
    mainClock.autoAdvance = false
}

// Holds a key as a remote does: one down, then repeats at its pace, each drawn frame by frame. The clock must be
// stopped. `stride` is the distance from one card to the next.
internal fun AndroidComposeTestRule<*, ComponentActivity>.hold(
    home: HomeState,
    key: Int,
    presses: Int,
    everyMillis: Int,
    stride: Int,
): List<Frame> = holdWatching(key, presses, everyMillis) { held -> frame(home, stride, held) }

// Holds a key as `hold` does, drawing each frame and then handing back what `watch` sees in it.
internal fun <Seen> AndroidComposeTestRule<*, ComponentActivity>.holdWatching(
    key: Int,
    presses: Int,
    everyMillis: Int,
    watch: (held: Boolean) -> Seen,
): List<Seen> {
    val frames = mutableListOf<Seen>()
    val downTime = SystemClock.uptimeMillis()
    repeat(presses) { count ->
        send(KeyEvent(downTime, downTime + count * everyMillis, KeyEvent.ACTION_DOWN, key, count))
        repeat(everyMillis / FRAME_MILLIS) { frames += drawn { watch(true) } }
    }
    send(KeyEvent(downTime, downTime + presses * everyMillis, KeyEvent.ACTION_UP, key, 0))
    repeat(SETTLE_FRAMES) { frames += drawn { watch(false) } }
    return frames
}

internal fun <Seen> AndroidComposeTestRule<*, ComponentActivity>.drawn(watch: () -> Seen): Seen {
    mainClock.advanceTimeByFrame()
    return watch()
}

internal fun AndroidComposeTestRule<*, ComponentActivity>.send(event: KeyEvent) {
    runOnUiThread { activity.dispatchKeyEvent(event) }
}

private fun AndroidComposeTestRule<*, ComponentActivity>.frame(home: HomeState, stride: Int, held: Boolean): Frame {
    val row = home.rows.first()
    val node = onAllNodes(isFocused()).fetchSemanticsNodes().singleOrNull()
    val scroll = row.scroll.firstVisibleItemIndex * stride + row.scroll.firstVisibleItemScrollOffset
    return Frame(held, scroll, row.place, node?.boundsInRoot?.width?.toInt() ?: 0, ringPixels(node?.boundsInRoot))
}

// The focus ring is the only thing drawn in its colour on this Home. Scans only the region around the focused node
// when known, reusing a scratch buffer and recycling the captured bitmap immediately.
private fun AndroidComposeTestRule<*, ComponentActivity>.ringPixels(focusedBounds: Rect?): Int {
    val screen = onRoot().captureToImage().asAndroidBitmap()
    try {
        val left = if (focusedBounds != null) (focusedBounds.left - RING_SCAN_ROOM).roundToInt().coerceAtLeast(0) else 0
        val top = if (focusedBounds != null) (focusedBounds.top - RING_SCAN_ROOM).roundToInt().coerceAtLeast(0) else 0
        val right = if (focusedBounds != null) (focusedBounds.right + RING_SCAN_ROOM).roundToInt().coerceAtMost(screen.width) else screen.width
        val bottom = if (focusedBounds != null) (focusedBounds.bottom + RING_SCAN_ROOM).roundToInt().coerceAtMost(screen.height) else screen.height
        val width = (right - left).coerceAtLeast(0)
        val height = (bottom - top).coerceAtLeast(0)
        val count = width * height
        if (count == 0) return 0
        var pixels = ringScratch.get()!!
        if (pixels.size < count) {
            pixels = IntArray(count)
            ringScratch.set(pixels)
        }
        screen.getPixels(pixels, 0, width, left, top, width, height)
        val ring = StandardColors.focusRing.toArgb()
        var matches = 0
        for (index in 0 until count) {
            if (pixels[index] == ring) matches++
        }
        return matches
    } finally {
        screen.recycle()
    }
}
