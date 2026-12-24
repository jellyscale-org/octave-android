package dev.octave.tv.title.stage

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.util.lerp
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.isHigherContrast
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import dev.octave.design.OctaveTokensTvDark as Tokens

// From here down, in canvas pixels, the foot scrim alone, at 86% and more, holds any words over any picture.
private const val FOOT_HOLDS_FROM = 840

// How strong the scrim behind a title page's words is: behind the title, and behind the rest under it.
internal data class Strengths(val title: Float, val rest: Float)

private val SAFE = Strengths(SAFE_STRENGTH, SAFE_STRENGTH)

// The shade over a title page's picture, worked out once for the page and kept with it, so it is the same after the
// player. `wordsRise` says the page scrolls its words up over the picture, as a show with still cards does.
internal class PageShade(val wordsRise: Boolean = false) {
    // None until the picture has been read under the page's words.
    var strengths by mutableStateOf<Strengths?>(null)

    // How many times the page has turned: the shade eases on from what is drawn at each.
    var turns by mutableIntStateOf(0)
        private set

    // The page goes to its description, facts and cast, back from them, or straight to its top. Called as it scrolls,
    // so nothing is drawn of the new place before the ease to it.
    fun turn() {
        turns++
    }
}

// Where a title's page stands: its shade, how far it has scrolled, and whether it shows the description, facts and cast.
internal class PageStand(val shade: PageShade, val scroll: ScrollState, val about: Boolean)

// Reads the picture once under the words of the page at rest, when they have held still for `duration.dwell`. A page
// whose words rise is read everywhere they can come to rest, so no focus stop needs more.
@Composable
internal fun ReadPageShade(source: StageSource?, marks: StageMarks, fades: StageFades, page: PageStand) {
    val tokens = OctaveTokens
    val tones = remember(tokens) { toneBounds(tokens) }
    val higherContrast = isHigherContrast()
    val shade = page.shade
    LaunchedEffect(source, higherContrast, tokens, fades, page.about, shade) {
        if (source == null || higherContrast || page.about) return@LaunchedEffect
        snapshotFlow { marks.onStage().map { it.movedDown(page.scroll.value) } }
            .distinctUntilChanged()
            .collectLatest { resting ->
                if (resting.isEmpty() || shade.strengths != null) return@collectLatest
                delay(tokens.sysMotionDurationDwell.toLong())
                val places = listOf(ofTitle(resting), underTitle(resting))
                    .map { marks -> if (shade.wordsRise) marks.map { it.risen(fades.unit) } else marks }
                val deadline = System.nanoTime() + READ_LIMIT_NANOS
                val (title, rest) = withContext(Dispatchers.Default) { strengthsFor(source, places, tones, fades, deadline) }
                shade.strengths = Strengths(title, rest)
            }
    }
}

private fun Mark.movedDown(by: Int): Mark = copy(box = box.translate(Offset(0f, by.toFloat())))

// Every place the mark passes from where it rests up to the safe area's top. Words low on the page, an episode's, stay
// where the foot scrim holds them.
private fun Mark.risen(unit: Float): Mark {
    if (ratio >= WORDS_RATIO && box.top >= FOOT_HOLDS_FROM * unit) return this
    return copy(box = box.copy(top = minOf(box.top, Tokens.sysSpaceInsetY * unit)))
}

// The scrim behind a title page's words as drawn, in pixels from the stage's top left: at `titleStrength` from `top`
// to `titleTo`, at `restStrength` from `restFrom` down, and clear past `right`.
internal data class WordsScrim(
    val top: Float,
    val titleTo: Float,
    val restFrom: Float,
    val right: Float,
    val titleStrength: Float,
    val restStrength: Float,
)

private fun wordsScrim(words: Rect, marks: List<Mark>, unit: Float, strengths: Strengths): WordsScrim {
    val restFrom = firstWordsTop(marks) ?: (words.top * unit)
    val top = minOf(words.top * unit, restFrom)
    val titleTo = ofTitle(marks).maxOfOrNull { it.box.bottom } ?: restFrom
    return WordsScrim(
        top,
        titleTo.coerceIn(top, restFrom),
        restFrom,
        words.right * unit,
        strengths.title,
        strengths.rest,
    )
}

private fun lerp(from: WordsScrim, to: WordsScrim, at: Float) = WordsScrim(
    lerp(from.top, to.top, at),
    lerp(from.titleTo, to.titleTo, at),
    lerp(from.restFrom, to.restFrom, at),
    lerp(from.right, to.right, at),
    lerp(from.titleStrength, to.titleStrength, at),
    lerp(from.restStrength, to.restStrength, at),
)

// The page's shade, strength and shape as one, following the words as the page scrolls. It eases from what is drawn
// when the page turns to its description, facts and cast, at 94%, when it goes back, and when its picture has been
// read; until then, and with more contrast, it is at 94%. Read as it is drawn, once the words are placed, it is never a
// frame behind them.
@Composable
internal fun rememberWordsScrim(words: () -> Rect, marks: StageMarks, page: PageStand): () -> WordsScrim {
    val strengths = page.shade.strengths?.takeUnless { page.about || isHigherContrast() } ?: SAFE
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    val drawn = remember { Drawn() }
    val turns = page.shade.turns
    val from = remember(strengths, page.about, turns) { drawn.last }
    val duration = OctaveTokens.sysMotionDurationCrossfade
    val ease = remember(strengths, page.about, turns) { Animatable(0f) }
    val spec = tween<Float>(duration, easing = standardEasing(OctaveTokens))
    LaunchedEffect(ease) { ease.animateTo(1f, spec) }
    return {
        val next = wordsScrim(words(), marks.onStage(), unit, strengths)
        val last = drawn.last
        val now = when {
            // With reduced motion, and until something is drawn, it is there at once.
            duration == 0 || last == null -> next
            // The page has just turned and its ease has yet to start.
            page.shade.turns != turns -> last
            from == null -> next
            else -> lerp(from, next, ease.value)
        }
        drawn.last = now
        now
    }
}

private class Drawn(var last: WordsScrim? = null)
