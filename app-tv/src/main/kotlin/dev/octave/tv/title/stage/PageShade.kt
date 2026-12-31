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
import dev.octave.tv.CONTENT_START
import dev.octave.tv.title.PageDescription
import dev.octave.tv.title.TITLE_COLUMN
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.isHigherContrast
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import dev.octave.design.OctaveTokensTvDark as Tokens

// The furthest a still card scrolls the page, in canvas pixels: the tallest one, its name and description on two lines
// each in the largest text the picture shows with, brought whole above the screen's foot.
internal const val MOST_RISE = 410

// How far a text-tile show can scroll its words up at `fontScale`, in canvas pixels, to keep its lifted tile inside
// the safe area. Uses the scroll check's own ring reach so 100% text (which fits without scrolling) stays at 0.
private const val TILE_ROW_TOP = 862f
private const val TILE_BASE_HEIGHT = 152f
private const val TILE_SCROLL_SLACK = 24

internal fun tileRise(fontScale: Float, stageHeight: Float): Int {
    val tileHeight = TILE_BASE_HEIGHT * fontScale
    val ring = (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth) * BUTTON_LIFT
    val liftedBottom = TILE_ROW_TOP + tileHeight + tileHeight * (BUTTON_LIFT - 1f) / 2f + ring
    val overflow = (liftedBottom - (stageHeight - Tokens.sysSpaceInsetY)).toInt()
    return if (overflow > 0) overflow + TILE_SCROLL_SLACK else 0
}

// How strong the scrim behind a title page's words is: behind the title, behind the rest under it, behind season tabs
// past them, and behind the episode row.
internal data class Strengths(val title: Float, val rest: Float, val tabs: Float, val episodes: Float)

private val SAFE = Strengths(SAFE_STRENGTH, SAFE_STRENGTH, SAFE_STRENGTH, SAFE_STRENGTH)

// The strengths a page needs at rest and with its description open, never less than at rest.
internal data class PageStrengths(val atRest: Strengths, val open: Strengths) {
    fun at(opened: Float) = Strengths(
        lerp(atRest.title, open.title, opened),
        lerp(atRest.rest, open.rest, opened),
        lerp(atRest.tabs, open.tabs, opened),
        lerp(atRest.episodes, open.episodes, opened),
    )
}

private val ALL_SAFE = PageStrengths(SAFE, SAFE)

// The shade over a title page's picture, worked out once for the page and kept with it, so it is the same after the
// player. `wordsRise` says the page scrolls its words up over the picture as a show with stills does; `tileScroll`
// says a show with text tiles can scroll up at larger text sizes.
// Never worked out again: a page keeps its title and picture, and a new text size, density or direction rebuilds it.
internal class PageShade(val wordsRise: Boolean = false, val tileScroll: Boolean = false) {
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

// Reads the picture once under the words of the page at rest, and in the same reading where they go once the
// description opens. Reads immediately without waiting on the dwell timer so the picture and its final shade appear
// together from the first frame the picture is shown. A page whose words rise is read everywhere they pass and come to
// rest, so no focus stop needs more. Every word, tab, episode name and ring on the screen is measured.
@Composable
internal fun ReadPageShade(source: StageSource?, words: () -> Rect, marks: StageMarks, fades: StageFades, page: PageStand) {
    val tokens = OctaveTokens
    val tones = remember(tokens) { toneBounds(tokens) }
    val higherContrast = isHigherContrast()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val fontScale = LocalDensity.current.fontScale
    val shade = page.shade
    val rise = when {
        shade.wordsRise -> MOST_RISE
        shade.tileScroll -> tileRise(fontScale, fades.height / fades.unit)
        else -> 0
    }
    val atRest = !page.cast && page.description?.open != true
    LaunchedEffect(source, higherContrast, tokens, fades, atRest, shade) {
        if (source == null || higherContrast || !atRest) return@LaunchedEffect
        // Wait until the description finishes closing (`opened() == 0f`) before reading so closing frames never
        // launch redundant bitmap reads on Dispatchers.Default or measure marks mid-transition.
        snapshotFlow {
            if (page.opened() > 0f) emptyList() else marks.onStage().map { it.movedDown(page.scroll.value) }
        }
            .distinctUntilChanged()
            .collectLatest { resting ->
                if (resting.isEmpty() || shade.strengths != null) return@collectLatest
                val right = words().right
                val byWords = resting.filterNot { it.episode }.mapNotNull { it.byTheWords(fades.unit) }
                val episodes = resting.filter { it.episode }
                val groups = listOf(ofTitle(byWords), underTitle(byWords), tabsPastTheWords(resting, fades.unit), episodes)
                val rights = listOf(right, right, STAGE_WIDTH.toFloat(), STAGE_WIDTH.toFloat())
                val places = groups.zip(rights) { group, to ->
                    group.passed(rise, fades.unit, fades.height).within(to, fades.unit, rtl)
                }
                val openRight = (page.description?.openRight ?: 0) / fades.unit
                val openPlaces = page.description?.whenOpen?.let { opened ->
                    groups.zip(rights) { group, to ->
                        group.map(opened).onScreenAll(fades.height).within(maxOf(to, openRight), fades.unit, rtl)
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

// The title's strength, the rest's, the tabs' and the episodes' at rest, then, where the description opens, each again
// with it open.
private fun pageStrengths(read: List<Float>): PageStrengths {
    val atRest = Strengths(read[0], read[1], read[2], read[3])
    if (read.size == 4) return PageStrengths(atRest, atRest)
    val open = Strengths(
        maxOf(atRest.title, read[4]),
        maxOf(atRest.rest, read[5]),
        maxOf(atRest.tabs, read[6]),
        maxOf(atRest.episodes, read[7]),
    )
    return PageStrengths(atRest, open)
}

private fun Mark.movedDown(by: Int): Mark = copy(box = box.translate(Offset(0f, by.toFloat())))

// Every place the marks pass as a page scrolls its words up by `rise` canvas pixels, inside the safe area and the screen.
private fun List<Mark>.passed(rise: Int, unit: Float, height: Float): List<Mark> {
    if (rise <= 0) return onScreenAll(height)
    val safeTop = Tokens.sysSpaceInsetY * unit
    return mapNotNull {
        val top = maxOf(it.box.top - rise * unit, safeTop)
        it.copy(box = it.box.copy(top = minOf(it.box.top, top))).onScreen(height)
    }
}

private fun List<Mark>.onScreenAll(height: Float): List<Mark> = mapNotNull { it.onScreen(height) }

private fun Mark.onScreen(height: Float): Mark? {
    val bottom = minOf(box.bottom, height)
    return if (box.top < bottom) copy(box = box.copy(bottom = bottom)) else null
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

// The words' column on the canvas, with room for the ring of a tab that ends in it.
private val COLUMN_RIGHT = CONTENT_START + TITLE_COLUMN + Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth

// What of a mark the words' own scrim holds: all of it, but a tab's only as far as their column runs.
private fun Mark.byTheWords(unit: Float): Mark? = if (tab) between(0f, COLUMN_RIGHT * unit) else this

private fun tabsPastTheWords(marks: List<Mark>, unit: Float): List<Mark> =
    marks.filter { it.tab }.mapNotNull { it.between(COLUMN_RIGHT * unit, STAGE_WIDTH * unit) }

// A region behind a row of season tabs past the words' column or behind the episode row, in pixels from the stage's
// top left: at `strength` from `top` down, across the stage to `right`.
internal data class BandScrim(val top: Float, val right: Float, val strength: Float)

private fun tabsScrim(marks: List<Mark>, unit: Float, strength: Float): BandScrim? {
    val past = tabsPastTheWords(marks, unit)
    if (past.isEmpty()) return null
    return BandScrim(past.minOf { it.box.top }, past.maxOf { it.box.right }, strength)
}

private fun episodesScrim(marks: List<Mark>, unit: Float, strength: Float): BandScrim? {
    val row = marks.filter { it.episode }
    if (row.isEmpty()) return null
    return BandScrim(row.minOf { it.box.top }, STAGE_WIDTH * unit, strength)
}

private fun lerpStrength(from: Float, to: Float, at: Float): Float = if (from == to) from else lerp(from, to, at)

private fun lerp(from: BandScrim?, to: BandScrim?, at: Float): BandScrim? {
    if (from == null || to == null) return to
    return BandScrim(lerp(from.top, to.top, at), lerp(from.right, to.right, at), lerpStrength(from.strength, to.strength, at))
}

// The scrim behind a title page's words as drawn, in pixels from the stage's top left: at `titleStrength` from `top`
// to `titleTo`, at `restStrength` from `restFrom` down, and clear past `right`; and the ones behind `tabs` past them
// and the `episodes` row.
internal data class WordsScrim(
    val top: Float,
    val titleTo: Float,
    val restFrom: Float,
    val right: Float,
    val titleStrength: Float,
    val restStrength: Float,
    val tabs: BandScrim?,
    val episodes: BandScrim?,
) {
    fun patches(unit: Float): List<ShadePatch> {
        val fullStage = top <= 0f && restFrom <= 0f && right >= STAGE_WIDTH * unit && titleStrength == restStrength
        val ease = EASE_UNDER_TITLE * unit
        val easeTo = if (titleStrength > restStrength) titleTo + ease else restFrom
        val easeFrom = easeTo - ease
        val wordsPatch = ShadePatch(
            top = top,
            right = right,
            strength = restStrength,
            fadeAbove = if (fullStage) 0f else FADE_ABOVE * unit,
            fadeAcross = if (fullStage) 0f else FADE_ACROSS * unit,
            topStrength = titleStrength,
            easeFrom = easeFrom,
            easeTo = easeTo,
        )
        val tabsPatch = tabs?.let {
            ShadePatch(
                top = it.top,
                right = it.right,
                strength = it.strength,
                fadeAbove = FADE_ABOVE_TABS * unit,
                fadeAcross = FADE_ACROSS * unit,
            )
        }
        val episodesPatch = episodes?.let {
            ShadePatch(
                top = it.top,
                right = it.right,
                strength = it.strength,
                fadeAbove = FADE_ABOVE_EPISODES * unit,
                fadeAcross = 0f,
            )
        }
        return listOfNotNull(wordsPatch, tabsPatch, episodesPatch)
    }
}

private fun wordsScrim(words: Rect, marks: List<Mark>, unit: Float, strengths: Strengths): WordsScrim {
    val byWords = marks.filterNot { it.episode }
    val restFrom = firstWordsTop(byWords) ?: (words.top * unit)
    val top = minOf(words.top * unit, restFrom)
    val titleTo = ofTitle(byWords).maxOfOrNull { it.box.bottom } ?: restFrom
    return WordsScrim(
        top,
        titleTo.coerceIn(top, restFrom),
        restFrom,
        words.right * unit,
        strengths.title,
        strengths.rest,
        tabsScrim(marks, unit, strengths.tabs),
        episodesScrim(marks, unit, strengths.episodes),
    )
}

// Behind the cast and details, which lie all over the picture.
private fun wholeStage(marks: List<Mark>, unit: Float): WordsScrim {
    val across = STAGE_WIDTH * unit
    val tabs = tabsScrim(marks, unit, SAFE_STRENGTH)?.copy(top = 0f, right = across)
    val episodes = episodesScrim(marks, unit, SAFE_STRENGTH)?.copy(top = 0f, right = across)
    return WordsScrim(0f, 0f, 0f, across, SAFE_STRENGTH, SAFE_STRENGTH, tabs, episodes)
}

private fun lerp(from: WordsScrim, to: WordsScrim, at: Float) = WordsScrim(
    lerp(from.top, to.top, at),
    lerp(from.titleTo, to.titleTo, at),
    lerp(from.restFrom, to.restFrom, at),
    lerp(from.right, to.right, at),
    lerpStrength(from.titleStrength, to.titleStrength, at),
    lerpStrength(from.restStrength, to.restStrength, at),
    lerp(from.tabs, to.tabs, at),
    lerp(from.episodes, to.episodes, at),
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
        val placed = marks.onStage()
        val next = if (page.cast) wholeStage(placed, unit) else wordsScrim(words(), placed, unit, strengths.at(page.opened()))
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
