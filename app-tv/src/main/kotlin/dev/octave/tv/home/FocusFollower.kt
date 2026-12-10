package dev.octave.tv.home

import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.ScrollScope
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.math.sign

// Compose's own bring-into-view spring.
private val glideSpring = spring<Float>().vectorize(Float.VectorConverter)

// Twice as stiff, for a row that had to hurry to keep its focused card in sight: at a remote's usual 50 ms repeat a
// held key then moves the row much as Compose's spring did, but with the card always in sight.
private val briskSpring = spring<Float>(stiffness = Spring.StiffnessMedium * 2).vectorize(Float.VectorConverter)
private val zero = AnimationVector1D(0f)
private const val UNSET = -1L

// Below this many pixels the row has arrived.
private const val ARRIVED = 0.01f

// A row laid out, in pixels along it. A row's cards are all one width.
private class RowGeometry(
    val position: Float,
    val width: Int,
    val stride: Int,
    val insetBefore: Int,
    val insetAfter: Int,
    val safeWidth: Int,
) {
    // Where the row rests to show the card wholly inside the safe area, moving as little as it can from `from`.
    fun restFor(card: Int, from: Float): Float =
        from.coerceAtLeast((card * stride + width - safeWidth).toFloat()).coerceAtMost((card * stride).toFloat())

    fun isWhole(card: Int, at: Float) = restFor(card, at) == at

    fun distanceTo(card: Int) = restFor(card, position) - position

    // Whether a scroll by `distance` heads for the card and stops short of where it rests, give or take a pixel
    // of rounding, as a screen reader's request to show the card does.
    fun fallsShortOf(card: Int, distance: Float): Boolean {
        val toRest = distanceTo(card)
        if (toRest == 0f || sign(distance) != sign(toRest)) return false
        return abs(distance) <= abs(toRest) + 1f
    }
}

private fun LazyListState.geometry(): RowGeometry? {
    val info = layoutInfo
    val width = info.visibleItemsInfo.firstOrNull()?.size ?: return null
    val stride = width + info.mainAxisItemSpacing
    val position = (firstVisibleItemIndex * stride + firstVisibleItemScrollOffset).toFloat()
    val safeWidth = info.viewportEndOffset - info.afterContentPadding
    return RowGeometry(position, width, stride, info.beforeContentPadding, info.afterContentPadding, safeWidth)
}

// Lays the row out at once where it rests to show the card, if it has been laid out before.
internal fun LazyListState.jumpToRest(card: Int) {
    val row = geometry() ?: return
    dispatchRawDelta(row.distanceTo(card))
}

// Scrolls a row after its focused card, as Compose's bring-into-view does: on every frame, with the same spring,
// and only as far as shows the card wholly inside the safe area, so the next card peeks past it. Compose's own
// scrolling keeps heading for a card focus has left whenever the card focused next is already in view, and lets
// a held key run ahead of it off the screen. This one always heads for the focused card, and never draws a frame
// with less than `leastInView` pixels of its picture, which carries the ring and is `pictureWidth` wide at the
// card's start, in sight. With reduced motion it jumps instead, the whole way in the next frame.
internal class FocusFollower(
    private val scroll: LazyListState,
    private val scope: CoroutineScope,
    private val leastInView: Float,
    private val pictureWidth: Float,
    private val isReducedMotion: () -> Boolean,
) {
    private var heading = 0

    // How far the row has still to go, in pixels, as worked out after the last frame.
    private var remaining = 0f
    private var glide: Job? = null

    // Told as a card takes focus, before anything is drawn.
    fun follow(card: Int) {
        val row = scroll.geometry() ?: return
        val isGliding = glide?.isActive == true
        if (row.isWhole(card, row.position)) {
            // As Compose does, the row goes on to the card it is heading for, unless the focused one would leave.
            if (isGliding && row.isWhole(card, row.restFor(heading, row.position))) return
            glide?.cancel()
            heading = card
            return
        }
        // As Compose does, the frame after this still steps as the row was going, and turns after it.
        heading = card
        glideOn()
    }

    // Told before Left or Right looks for the next card, which Compose looks for among the cards as last laid
    // out. After presses with nothing drawn between them, or a scroll from outside, the row is first brought at
    // once near the focused card, then glides to it, even if the press finds no card beyond it.
    fun catchUp(card: Int) {
        val row = scroll.geometry() ?: return
        if (row.isWhole(card, row.position)) return
        heading = card
        val distance = row.distanceTo(card)
        val kept = row.keptInView(distance)
        if (kept != distance) {
            scroll.dispatchRawDelta(distance - kept)
            remaining = kept
        }
        glideOn()
    }

    // Told when something outside, such as a screen reader, asks to scroll the row. A screen reader asks to show
    // the card it reads by scrolling only until the card meets the screen's edge, which would stop the row short
    // of the safe area and the card's ring: a scroll that heads for the focused card, no further than where it
    // rests, takes the row there as a press would. Any other scroll, such as a page along the row, goes as asked.
    fun scrollFromOutside(card: Int, distance: Float): Boolean {
        // Asked for when the card is already on screen; a scroll would stop the row on its way.
        if (distance == 0f) return false
        val row = scroll.geometry()
        if (row != null && row.fallsShortOf(card, distance)) {
            heading = card
            glideOn()
            return true
        }
        scope.launch { scroll.animateScrollBy(distance) }
        return true
    }

    private fun glideOn() {
        if (glide?.isActive == true) return
        glide = scope.launch(start = CoroutineStart.UNDISPATCHED) { glide() }
    }

    // The distance, or the nearest to it at which the row still shows `leastInView` of the card's picture. A card
    // ahead comes in picture first; a card behind comes in by its far end, where a large card has its words.
    private fun RowGeometry.keptInView(distance: Float): Float =
        distance.coerceIn(-(insetBefore + pictureWidth - leastInView), insetAfter + width - leastInView)

    // As Compose moves bring-into-view: each frame steps the spring towards where the row headed after the last.
    private suspend fun glide() = scroll.scroll {
        val durationScale = durationScale()
        if (durationScale == 0f) {
            jump()
            return@scroll
        }
        var spring = glideSpring
        var velocity = 0f
        var lastFrame = UNSET
        var isStuck = false
        remaining = scroll.geometry()?.distanceTo(heading) ?: 0f
        while (abs(remaining) >= ARRIVED && !isStuck) {
            withFrameNanos { frame ->
                if (lastFrame == UNSET) lastFrame = frame
                val start = AnimationVector1D(remaining)
                // A spring hands back the one vector it reuses: only its value is kept.
                val speed = AnimationVector1D(velocity)
                val playTime = ((frame - lastFrame) / durationScale).roundToLong()
                val next = spring.getValueFromNanos(playTime, start, zero, speed).value
                velocity = spring.getVelocityFromNanos(playTime, start, zero, speed).value
                lastFrame = frame
                val glided = remaining - next
                val step = keepInView(glided)
                if (step != glided) spring = briskSpring
                remaining = next
                // At either end of the row nothing more can scroll.
                isStuck = abs(scrollBy(step)) < abs(step)
            }
            remaining = scroll.geometry()?.distanceTo(heading) ?: 0f
        }
    }

    // In the next frame, the whole way to where the row rests for the card focused by then, however many presses
    // came first.
    private suspend fun ScrollScope.jump() = withFrameNanos {
        val distance = scroll.geometry()?.distanceTo(heading) ?: return@withFrameNanos
        scrollBy(distance)
    }

    // The device's animator duration scale, as Compose's own animations take it; at 0 the row jumps. Reduced motion
    // jumps even where the coroutine carries no scale.
    private suspend fun durationScale(): Float {
        if (isReducedMotion()) return 0f
        return currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
    }

    // The step, or as much more as keeps `leastInView` of the picture of the card the row heads for in the frame
    // it draws.
    private fun keepInView(step: Float): Float {
        val row = scroll.geometry() ?: return step
        val distance = row.distanceTo(heading)
        val left = distance - step
        val kept = row.keptInView(left)
        if (kept == left) return step
        return distance - kept
    }
}
