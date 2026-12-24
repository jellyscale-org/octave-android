package dev.octave.tv.title

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import dev.octave.tv.title.stage.standardEasing
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.tvDp

// How far a page has moved to its other state, from 0 to 1 once it is `there`, over the time its shade takes to ease
// there. Read it as the page is laid out or drawn. With reduced motion it is there in the same frame.
@Composable
internal fun rememberMove(there: Boolean): () -> Float {
    val target = if (there) 1f else 0f
    val duration = OctaveTokens.sysMotionDurationCrossfade
    val moved = animateFloatAsState(target, tween(duration, easing = standardEasing(OctaveTokens)), label = "move")
    if (duration == 0) return { target }
    return { moved.value }
}

// How far, in canvas pixels, a page rises as it leaves for its cast and details, and they as they come.
private const val RISE = 160

// A title's page rises and fades out as its cast and details rise into its place and fade in, `moved` from 0 to 1. Only
// the drawing moves: the page's places, which its shade is read from, stay where they are.
// Whichever of the two is `told` is in what the app tells Android is on the screen, for a screen reader to find.
internal fun Modifier.leaving(told: Boolean, moved: () -> Float): Modifier =
    passing(told, { 1f - moved() }, { -moved() })

internal fun Modifier.arriving(told: Boolean, moved: () -> Float): Modifier =
    passing(told, moved) { 1f - moved() }

// Android isn't told of a layer that is wholly clear, so one it is to be told of is never less than this: too faint to
// see, and gone from the next frame.
private const val FAINTEST = 1f / 255

private fun Modifier.passing(told: Boolean, shown: () -> Float, lower: () -> Float): Modifier = this
    .then(if (told) Modifier else Modifier.clearAndSetSemantics {})
    .graphicsLayer { alpha = if (told) shown().coerceAtLeast(FAINTEST) else shown() }
    .drawWithContent { translate(top = lower() * RISE.tvDp.toPx()) { this@drawWithContent.drawContent() } }

// A column that the remote scrolls by steps rather than by focus: each press goes on from where the last one is
// taking it.
internal class Glide(val scroll: ScrollState) {
    var target by mutableStateOf<Int?>(null)
        private set

    val at: Int get() = target ?: scroll.value

    // Answers whether there was anywhere to go.
    fun to(place: Int): Boolean {
        val end = place.coerceIn(0, scroll.maxValue)
        if (end == at) return false
        target = end
        return true
    }

    fun ended(end: Int) {
        if (target == end) target = null
    }
}

@Composable
internal fun Glides(glide: Glide) {
    val still = isReducedMotion()
    val target = glide.target
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        // Focus may take the column somewhere else on the way, which ends this too.
        try {
            if (still) glide.scroll.scrollTo(target) else glide.scroll.animateScrollTo(target)
        } finally {
            glide.ended(target)
        }
    }
}
