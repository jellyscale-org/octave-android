package dev.octave.tv.player

import android.widget.FrameLayout
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import dev.octave.tv.ui.theme.OctaveTokens
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull

// How far up the picture the subtitle lines are lifted, clear of an open panel or of the bar. The bar, a held seek's
// bubble and the picture say where they were laid out, so the lines follow whatever height the bar has. The player is
// told frame by frame without the screen being composed again. What the O stands clear of is `subtitlesCovered`, which
// the bar is no part of, so the O never moves for it.
internal class SubtitleLift(private val controls: PlayerControls) {
    // Where the bar's solid ground, the next-episode offer and the bubble begin, down the screen; null while none is laid out.
    var barTop by mutableStateOf<Float?>(null)
    var offerTop by mutableStateOf<Float?>(null)
    var bubbleTop by mutableStateOf<Float?>(null)
    var picture by mutableStateOf<Rect?>(null)

    // The ground under what shows now: the chapters stand in the bar's place.
    val groundTop: Float? get() = if (controls.chaptersOpen) controls.chapterStrip.top else barTop

    private val lift = Animatable(0f)

    // The share of the picture, from its foot, that the lines end above now.
    val share: Float get() = lift.value

    // Up over `rise` and down over `fall`, from wherever the lines are. A panel opening or closing moves them at once, as
    // does a picture taking another shape.
    suspend fun follow(rise: AnimationSpec<Float>, fall: AnimationSpec<Float>) {
        var before: Covered? = null
        snapshotFlow { covered() }.filterNotNull().collectLatest { now ->
            val atOnce = before == null || before?.picture != now.picture || before?.byPanel == true || now.byPanel
            before = now
            if (atOnce) {
                lift.snapTo(now.share)
                tellThePlayer()
                return@collectLatest
            }
            lift.animateTo(now.share, if (now.share > share) rise else fall) { tellThePlayer() }
        }
    }

    private fun tellThePlayer() {
        controls.player?.setSubtitlesCovered(share)
    }

    private fun covered(): Covered? {
        val picture = picture?.takeIf { it.height > 0 } ?: return null
        if (controls.tracksOpen || controls.infoOpen) return Covered(controls.subtitlesCovered(), byPanel = true, picture)
        if (controls.next.isCounting) {
            val top = offerTop ?: return null
            return Covered(((picture.bottom - top) / picture.height).coerceIn(0f, 1f), byPanel = false, picture)
        }
        if (!controls.barShows) return Covered(0f, byPanel = false, picture)
        val bar = groundTop ?: return null
        val top = if (controls.bubbleShows) minOf(bar, bubbleTop ?: bar) else bar
        return Covered(((picture.bottom - top) / picture.height).coerceIn(0f, 1f), byPanel = false, picture)
    }

    private data class Covered(val share: Float, val byPanel: Boolean, val picture: Rect)
}

// Reduced motion makes both durations nothing, so the lines then move at once.
@Composable
internal fun rememberSubtitleLift(controls: PlayerControls): SubtitleLift {
    val lift = remember(controls) { SubtitleLift(controls) }
    val tokens = OctaveTokens
    LaunchedEffect(lift, tokens) {
        lift.follow(
            rise = moving(tokens.sysMotionDurationEnter, tokens.sysMotionEasingEnter),
            fall = moving(tokens.sysMotionDurationExit, tokens.sysMotionEasingExit),
        )
    }
    return lift
}

private fun moving(durationMs: Int, easing: FloatArray): AnimationSpec<Float> =
    tween(durationMs, easing = CubicBezierEasing(easing[0], easing[1], easing[2], easing[3]))

// The subtitles, laid exactly over the picture. Plain lines are drawn over the bar, so its scrim never dims them. A
// picture track and one with a style of its own keep their place, so the bar is drawn over them; and while the film is
// `opening`, so is its black. A screen reader is told nothing of this layer: it would count what lies under it, the
// focused picture or the bar, as covered and leave that out.
@Composable
internal fun BoxScope.SubtitleLines(controls: PlayerControls, view: FrameLayout, lift: SubtitleLift, opening: Boolean) {
    val track = controls.state.subtitleTracks.firstOrNull { it.selected }
    val plain = controls.pictures?.isText == true || track != null && !track.isPictures && !track.hasOwnStyle
    val overTheBar = plain && (controls.barShows || controls.next.isCounting) && !opening
    Box(Modifier.matchParentSize().zIndex(if (overTheBar) 0f else UNDER_THE_BAR).clearAndSetSemantics {}) {
        AndroidView(
            factory = { view },
            modifier = Modifier
                .align(Alignment.Center)
                .then(controls.pictureShape)
                .onGloballyPositioned { lift.picture = Rect(it.positionInRoot(), it.size.toSize()) },
        )
    }
}

// The picture is drawn first, then the subtitles that nothing raises, then the rest of the player.
internal const val PICTURE_LAYER = -2f
private const val UNDER_THE_BAR = -1f
