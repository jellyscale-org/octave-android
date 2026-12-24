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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import dev.octave.tv.title.PageDescription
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

// The furthest a still card scrolls the page, in canvas pixels: the tallest one, its name and description on two lines
// each in the largest text the picture shows with, brought whole above the screen's foot.
private const val MOST_RISE = 410

// How strong the scrim behind a title page's words is: behind the title, and behind the rest under it.
internal data class Strengths(val title: Float, val rest: Float)

private val SAFE = Strengths(SAFE_STRENGTH, SAFE_STRENGTH)

// The strengths a page needs at rest and with its description open, never less than at rest.
internal data class PageStrengths(val atRest: Strengths, val open: Strengths) {
    fun at(opened: Float) = Strengths(lerp(atRest.title, open.title, opened), lerp(atRest.rest, open.rest, opened))
}

private val ALL_SAFE = PageStrengths(SAFE, SAFE)

// The shade over a title page's picture, worked out once for the page and kept with it, so it is the same after the
// player. `wordsRise` says the page scrolls its words up over the picture, as a show with still cards does.
// Never worked out again: a page keeps its title and picture, and a new text size, density or direction rebuilds it.
internal class PageShade(val wordsRise: Boolean = false) {
    // None until the picture has been read under the page's words.
    var strengths by mutableStateOf<PageStrengths?>(null)

    // How many times the page has turned: the shade eases on from what is drawn at each.
    var turns by mutableIntStateOf(0)
        private set

    // The page goes to its cast and details, back from them, or straight to its top. Called as it goes, so nothing is
    // drawn of the new place before the ease to it.
    fun turn() {
        turns++
    }
}

// Where a title's page stands: its shade, how far it has scrolled, whether it shows its cast and details and how far it
// has moved to them, and its description and how far that has opened.
internal class PageStand(
    val shade: PageShade,
    val scroll: ScrollState,
    val cast: Boolean = false,
    val moved: () -> Float = { 0f },
    val opened: () -> Float = { 0f },
    val description: PageDescription? = null,
)

// Reads the picture once under the words of the page at rest, when they have held still for `duration.dwell`, and in the
// same reading where they go once the description opens. A page whose words rise is read everywhere they pass and come to
// rest, so no focus stop needs more. Only what lies where the scrim behind `words` is drawn counts: past it, a stronger
// one would help nothing.
@Composable
internal fun ReadPageShade(source: StageSource?, words: () -> Rect, marks: StageMarks, fades: StageFades, page: PageStand) {
    val tokens = OctaveTokens
    val tones = remember(tokens) { toneBounds(tokens) }
    val higherContrast = isHigherContrast()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val shade = page.shade
    val atRest = !page.cast && page.description?.open != true
    LaunchedEffect(source, higherContrast, tokens, fades, atRest, shade) {
        if (source == null || higherContrast || !atRest) return@LaunchedEffect
        snapshotFlow { marks.onStage().map { it.movedDown(page.scroll.value) } }
            .distinctUntilChanged()
            .collectLatest { resting ->
                if (resting.isEmpty() || shade.strengths != null) return@collectLatest
                delay(tokens.sysMotionDurationDwell.toLong())
                val right = words().right
                val groups = listOf(ofTitle(resting), underTitle(resting))
                val places = groups.map { marks -> marks.passed(shade.wordsRise, fades.unit).within(right, fades.unit, rtl) }
                val openRight = maxOf(right, (page.description?.openRight ?: 0) / fades.unit)
                val openPlaces = page.description?.whenOpen?.let { opened ->
                    groups.map { marks ->
                        marks.map(opened).aboveTheFoot(shade.wordsRise, fades.unit).within(openRight, fades.unit, rtl)
                    }
                }
                val deadline = System.nanoTime() + READ_LIMIT_NANOS
                val read = withContext(Dispatchers.Default) {
                    strengthsFor(source, places + openPlaces.orEmpty(), tones, fades, deadline)
                }
                shade.strengths = pageStrengths(read)
            }
    }
}

// The title's strength and the rest's at rest, then, where the description opens, both again with it open.
private fun pageStrengths(read: List<Float>): PageStrengths {
    val atRest = Strengths(read[0], read[1])
    if (read.size == 2) return PageStrengths(atRest, atRest)
    return PageStrengths(atRest, Strengths(maxOf(atRest.title, read[2]), maxOf(atRest.rest, read[3])))
}

private fun Mark.movedDown(by: Int): Mark = copy(box = box.translate(Offset(0f, by.toFloat())))

// Every place the marks pass as a still card scrolls a page whose words `rise`, inside the safe area.
private fun List<Mark>.passed(rise: Boolean, unit: Float): List<Mark> {
    if (!rise) return this
    return aboveTheFoot(rise, unit).map {
        val top = maxOf(it.box.top - MOST_RISE * unit, Tokens.sysSpaceInsetY * unit)
        it.copy(box = it.box.copy(top = minOf(it.box.top, top)))
    }
}

// The marks of a page whose words `rise` as far down as the foot scrim takes over. None for words lower on it, an
// episode's, which stay down there.
private fun List<Mark>.aboveTheFoot(rise: Boolean, unit: Float): List<Mark> {
    val foot = FOOT_HOLDS_FROM * unit
    if (!rise) return this
    return filterNot { it.ratio >= WORDS_RATIO && it.box.top >= foot }
        .map { it.copy(box = it.box.copy(bottom = minOf(it.box.bottom, foot))) }
}

// What of the marks lies where the scrim behind words ending at `right` is drawn.
private fun List<Mark>.within(right: Float, unit: Float, rtl: Boolean): List<Mark> {
    val (from, to) = scrimAcross(right, unit, rtl)
    return mapNotNull { it.between(from, to) }
}

// Where across the stage the scrim behind words ending at `right` is drawn, in pixels, from the safe area's side.
private fun scrimAcross(right: Float, unit: Float, rtl: Boolean): Pair<Float, Float> {
    val from = Tokens.sysSpaceInsetX * unit
    val to = (right + FADE_ACROSS) * unit
    val across = STAGE_WIDTH * unit
    return if (rtl) across - to to across - from else from to to
}

private fun Mark.between(from: Float, to: Float): Mark? {
    val left = maxOf(box.left, from)
    val right = minOf(box.right, to)
    return if (left < right) copy(box = box.copy(left = left, right = right)) else null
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

// Behind the cast and details, which lie all over the picture.
private fun wholeStage(unit: Float) = WordsScrim(0f, 0f, 0f, STAGE_WIDTH * unit, SAFE_STRENGTH, SAFE_STRENGTH)

private fun lerp(from: WordsScrim, to: WordsScrim, at: Float) = WordsScrim(
    lerp(from.top, to.top, at),
    lerp(from.titleTo, to.titleTo, at),
    lerp(from.restFrom, to.restFrom, at),
    lerp(from.right, to.right, at),
    lerp(from.titleStrength, to.titleStrength, at),
    lerp(from.restStrength, to.restStrength, at),
)

// The page's shade, strength and shape as one, following the words as the page scrolls and as its description opens. It
// eases from what is drawn when the page turns to its cast and details, at 94%, when it goes back, and when its picture
// has been read; until then, and with more contrast, it is at 94%. Read as it is drawn, once the words are placed, it is
// never a frame behind them. Reading it changes nothing: whoever draws it says so in `drawn`.
@Composable
internal fun rememberWordsScrim(words: () -> Rect, marks: StageMarks, page: PageStand, drawn: DrawnScrim): () -> WordsScrim {
    val strengths = page.shade.strengths?.takeUnless { page.cast || isHigherContrast() } ?: ALL_SAFE
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    val turns = page.shade.turns
    val from = remember(strengths, page.cast, turns) { drawn.last }
    val duration = OctaveTokens.sysMotionDurationCrossfade
    val ease = remember(strengths, page.cast, turns) { Animatable(0f) }
    val spec = tween<Float>(duration, easing = standardEasing(OctaveTokens))
    LaunchedEffect(ease) { ease.animateTo(1f, spec) }
    return {
        val next = if (page.cast) wholeStage(unit) else wordsScrim(words(), marks.onStage(), unit, strengths.at(page.opened()))
        val last = drawn.last
        when {
            // With reduced motion, and until something is drawn, it is there at once.
            duration == 0 || last == null -> next
            // The page has just turned and its ease has yet to start.
            page.shade.turns != turns -> last
            from == null -> next
            else -> lerp(from, next, ease.value)
        }
    }
}

// The scrim behind the words as last drawn, which the next ease starts from.
internal class DrawnScrim(var last: WordsScrim? = null)
