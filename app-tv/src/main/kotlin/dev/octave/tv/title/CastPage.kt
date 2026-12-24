package dev.octave.tv.title

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.CONTENT_START
import dev.octave.tv.sample.SampleFacts
import dev.octave.tv.title.stage.STAGE_WIDTH
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.hangsOut
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.isScreenReaderOn
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens

// The cast and details on the 1920 by 1080 canvas: the title at 72 from y 180, or from the safe area's top at large
// text, then each section with room for its ring round it, that room hanging out so the words line up with the title.
private const val CAST_TOP = 180
private val CAST_TITLE_STEPS = listOf(72)
private const val CAST_TITLE_LINES = 2
private const val TITLE_TO_SECTIONS = 48
internal val CAST_WIDTH = STAGE_WIDTH - Tokens.sysSpaceInsetX - CONTENT_START
private const val SECTION_ROOM = 24

// At its sides less, so the ring stays inside the safe area, clear of the side menu.
private const val SECTION_SIDES = 16

// One press scrolls on by half of what the safe area shows, so nothing passes unread.
private const val PRESS_SHARE = 0.45f
private const val SAFE_FOOT = 0.95f

// The parts of a title's cast and details, each only where the server gives it; the footnote whenever it gives any.
internal enum class CastPart { People, Details, Footnote }

// The cast and details, one screen under a title's page. It is one stop with nothing to press, and the remote scrolls
// it where it is taller than the screen. With a screen reader on, each part is a stop.
internal class CastScreen(val facts: SampleFacts?) {
    val parts: List<CastPart> = if (facts == null) emptyList() else listOfNotNull(
        CastPart.People.takeIf { facts.people.isNotEmpty() },
        CastPart.Details.takeIf { hasDetails(facts) },
        CastPart.Footnote,
    )
    val any: Boolean get() = parts.isNotEmpty()
    val stops = List(parts.size) { FocusRequester() }

    // Where each part ends, in pixels down the column.
    val feet = IntArray(parts.size)

    val scroll = ScrollState(0)
    val glide = Glide(scroll)
    var steps = false

    private var at by mutableIntStateOf(0)

    fun start() {
        at = 0
        scroll.dispatchRawDelta(-scroll.value.toFloat())
    }

    fun focused(index: Int) {
        at = index
    }

    fun focusLast() {
        stops[at].requestFocus()
    }

    // Answers whether the press had anywhere to go on this screen.
    fun moves(down: Boolean): Boolean {
        val step = (scroll.viewportSize * PRESS_SHARE).roundToInt()
        if (!steps) return glide.to(glide.at + if (down) step else -step)
        // A part taller than the screen scrolls on to its foot before the next takes focus.
        val hidden = feet[at] - (scroll.viewportSize * SAFE_FOOT).toInt() - glide.at
        if (down && hidden > 0 && glide.to(glide.at + minOf(step, hidden))) return true
        val beside = stops.getOrNull(at + if (down) 1 else -1) ?: return false
        beside.requestFocus()
        return true
    }
}

// The cast and details over the page that leaves as they come.
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun CastLayer(title: String, rows: PageRows, moved: () -> Float) {
    val cast = rows.cast
    val facts = cast.facts ?: return
    val shows by remember(rows, moved) { derivedStateOf { rows.castShown || moved() > 0f } }
    if (!shows) return
    val reader = isScreenReaderOn()
    SideEffect { cast.steps = reader }
    Glides(cast.glide)
    val inset = Tokens.sysSpaceInsetY.tvDp
    val insetPixels = with(LocalDensity.current) { inset.roundToPx() }
    val area = remember { ShownArea() }
    val top = if (isLargeText()) Tokens.sysSpaceInsetY else CAST_TOP
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberRingInView(inset), LocalShownArea provides area) {
        Column(
            Modifier
                .then(if (rows.castShown) Modifier else Modifier.clearAndSetSemantics {})
                .arriving(moved)
                .fillMaxSize()
                .showsItemsIn(area, insetPixels)
                .verticalScroll(cast.scroll)
                .padding(
                    start = CONTENT_START.tvDp,
                    end = Tokens.sysSpaceInsetX.tvDp,
                    top = top.tvDp,
                    bottom = Tokens.sysSpaceInsetY.tvDp,
                ),
        ) {
            val set = rememberStageTitle(title, CAST_WIDTH, isLargeText(), CAST_TITLE_STEPS, CAST_TITLE_LINES)
            StageTitle(title, Modifier.drawnOnlyWhole(), set, CAST_WIDTH)
            Column(Modifier.padding(top = TITLE_TO_SECTIONS.tvDp).hangsOut(SECTION_SIDES.tvDp)) {
                cast.parts.forEachIndexed { index, part ->
                    CastStop(cast, index, ringed = reader) {
                        when (part) {
                            CastPart.People -> CastAndCrew(facts.people)
                            CastPart.Details -> DetailsStrip(facts)
                            CastPart.Footnote -> SourcesNote(facts.from)
                        }
                    }
                }
            }
        }
    }
}

// One part, which can hold focus; its ring shows only where a screen reader stops at it.
@Composable
private fun CastStop(cast: CastScreen, index: Int, ringed: Boolean, content: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .onGloballyPositioned { cast.feet[index] = (it.positionInRoot().y + it.size.height).toInt() + cast.scroll.value }
            .focusRequester(cast.stops[index])
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) cast.focused(index)
            }
            .semantics(mergeDescendants = true) {}
            .focusable()
            .focusRing(focused && ringed, OctaveColors.focusRing, OctaveCorners.poster)
            .padding(horizontal = SECTION_SIDES.tvDp, vertical = SECTION_ROOM.tvDp),
    ) { content() }
}
