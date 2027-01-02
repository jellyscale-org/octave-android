package dev.octave.tv.title

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import dev.octave.tv.CONTENT_START
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.title.stage.OnStage
import dev.octave.tv.title.stage.PageStand
import dev.octave.tv.title.stage.STAGE_WIDTH
import dev.octave.tv.title.stage.Stage
import dev.octave.tv.title.stage.StageForm
import dev.octave.tv.title.stage.StageMarks
import dev.octave.tv.title.stage.StageShape
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens

// A title's page on the 1920 by 1080 canvas: the picture first, its words one column from x 120 at the foot, growing
// upward from 96 above the screen's foot: the title at 112 in two lines at most, the meta line, the description in two
// lines at most, then the buttons. On a show the words end 64 above the seasons and episodes, which keep their place.
// The cast and details take the page's place on their own screen. From 130% the picture gives way to the title's ground
// and the words start higher and run wider.
internal const val REST_FOOT = 984
private const val LARGE_TOP = 150
internal const val LARGE_WORDS_WIDTH = 1704

// The gaps between the words, in canvas pixels, as the boards draw them.
private const val WORDS_TO_BUTTONS = 40
private const val WORDS_TO_BELOW = 48

// The whole picture behind the page, with no fade at the foot; a lone poster stands at the trailing safe edge.
private const val POSTER_WIDTH = 569
private val PAGE_PICTURE = StageShape(1080, fadeIn = 0, POSTER_WIDTH, posterHeight = 854, Tokens.sysSpaceInsetY, fadeOut = false)

// The words' column ends `gutter`-and-more short of a lone poster's place, so nothing reaches it.
private const val POSTER_GAP = 48
private val REST_WORDS_WIDTH = STAGE_WIDTH - Tokens.sysSpaceInsetX - POSTER_WIDTH - POSTER_GAP - CONTENT_START

// The widest an open description runs over the picture.
private const val OPEN_WIDTH = 1160

// Where the words start at large text, in canvas pixels, higher as it grows.
private fun largeTop(fontScale: Float): Int = if (fontScale >= LARGEST_TEXT) Tokens.sysSpaceInsetY else LARGE_TOP

// The page's picture and its words over it, then its cast and details in their place. Below 130% the title's wide
// picture fills the screen under a scrim at the foot and one shaped to the words; from 130% it gives way to the title's
// ground. `words` run from x 120, ending at y `footAt` on the canvas at rest, and hear how wide an open description may
// run and how far it has opened; then `below` across the whole screen, starting at y `belowAt` on the canvas at rest
// where the words leave room. `lettering` is none unless the wide picture carries the title's own.
@Composable
internal fun TitleBackdrop(
    title: String,
    // Neither while the page loads: the ground stays neutral until the picture and its color come.
    art: SampleArt?,
    rows: PageRows?,
    footAt: Int = REST_FOOT,
    belowAt: Int? = null,
    below: @Composable () -> Unit = {},
    words: @Composable (widest: Int, opened: () -> Float, lettering: TitleLettering?) -> Unit,
) {
    var placed by remember { mutableStateOf(Rect(0f, 0f, STAGE_WIDTH / 2f, 0f)) }
    var form by remember { mutableStateOf(StageForm.Wide) }
    var pictureShown by remember { mutableStateOf({ 0f }) }
    val marks = remember { StageMarks() }
    val castShown = rows?.castShown == true
    val moved = rememberMove(castShown)
    val opened = rememberMove(rows?.description?.open == true)
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    val widest = if (form == StageForm.Poster) REST_WORDS_WIDTH else OPEN_WIDTH
    val lettering = if (art?.lettered == true && !isLargeText()) {
        TitleLettering(onPicture = form == StageForm.Wide, printed = { 1f - pictureShown() })
    } else {
        null
    }
    val column = if (isLargeText()) LARGE_WORDS_WIDTH else maxOf(REST_WORDS_WIDTH, widest)
    Box(Modifier.fillMaxSize().onFocusChanged { rows?.hasFocus = it.hasFocus }) {
        if (art != null && rows != null && !isLargeText()) {
            // The scrim behind the words reaches the title's column, or past it where the words run wider. It is where
            // the page has scrolled the words as it is drawn, never a frame behind them.
            val scrimmed = {
                val right = maxOf(placed.right, (CONTENT_START + TITLE_COLUMN).toFloat())
                placed.translate(0f, -rows.scroll.value / unit).copy(right = right)
            }
            val stand = PageStand(rows.shade, rows.scroll, castShown, moved, opened, rows.description)
            Stage(title, art, scrimmed, marks, PAGE_PICTURE, stand, onForm = { form = it }, onPictureShown = { pictureShown = it })
        }
        OnStage(marks) {
            PageColumn(
                rows,
                footAt,
                belowAt,
                Modifier.leaving(rows?.castTold != true, moved),
                words = {
                    Column(
                        Modifier
                            .padding(start = CONTENT_START.tvDp)
                            .widthIn(max = column.tvDp)
                            .placedOnCanvas { placed = it },
                    ) { words(widest, opened, lettering) }
                },
                below = { Column { below() } },
            )
        }
        if (rows != null) CastLayer(title, rows, moved)
    }
}

// The column the page scrolls. At rest its words end at their foot, wherever they start; at large text they start at its
// top. An open description grows upward from there, its foot and all under it in their places; only where it needs more
// than the room above does it push them down, until it closes.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PageColumn(
    rows: PageRows?,
    footAt: Int,
    belowAt: Int?,
    modifier: Modifier,
    words: @Composable () -> Unit,
    below: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val description = rows?.description
    // Scrolled at large text, the page draws only the items wholly inside the safe area, never one cut mid-line.
    val shown = remember { ShownArea() }
    val safeTop = with(density) { Tokens.sysSpaceInsetY.tvDp.roundToPx() }
    val largeTop = if (isLargeText()) with(density) { largeTop(fontScale).tvDp.roundToPx() } else null
    // Focus scrolls the page only as far as it must to show what has focus, its lifted ring whole, inside the safe
    // area.
    val ringInView = rememberLiftedRingInView(settling = { description?.settling ?: 0 })
    CompositionLocalProvider(LocalBringIntoViewSpec provides ringInView, LocalShownArea provides shown) {
        Layout(
            contents = listOf(words, below),
            modifier = modifier
                .fillMaxSize()
                .showsItemsIn(shown, inset = safeTop)
                .verticalScroll(rows?.scroll ?: remember { ScrollState(0) })
                // Room at the foot for the last item's lifted ring inside the safe area.
                .padding(bottom = (Tokens.sysSpaceInsetY + Tokens.sysSpaceS).tvDp),
        ) { (wordsPart, belowPart), constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val placedWords = wordsPart.single().measure(loose)
            val placedBelow = belowPart.single().measure(loose)
            val closedHeight = placedWords.height - (description?.grown ?: 0)
            val closedTop = largeTop ?: maxOf(footAt.tvDp.roundToPx() - closedHeight, safeTop)
            val foot = closedTop + closedHeight
            val wordsTop = maxOf(foot - placedWords.height, safeTop)
            val pushed = wordsTop + placedWords.height - foot
            description?.placed(room = closedTop - safeTop, pushed, safeTop)
            val belowTop = belowAt?.takeIf { largeTop == null }?.tvDp?.roundToPx() ?: 0
            val belowY = maxOf(foot + WORDS_TO_BELOW.tvDp.roundToPx(), belowTop) + pushed
            val content = if (placedBelow.height == 0) foot + pushed else belowY + placedBelow.height
            // At least the room it is given, so a short page starts at the top rather than being centered.
            layout(constraints.maxWidth, maxOf(content, constraints.minHeight)) {
                placedWords.place(0, wordsTop)
                placedBelow.place(0, belowY)
            }
        }
    }
}

@Composable
internal fun wordsWidth(): Int = if (isLargeText()) LARGE_WORDS_WIDTH else REST_WORDS_WIDTH

// Play, then More where it shows, side by side, their lifted rings and outer edges clear of each other. Nothing moves
// with focus. At large text, Play grows wider and lifts further, so the gap widens to match.
@Composable
internal fun PageButtons(content: @Composable () -> Unit) {
    val gap = if (isLargeText()) Tokens.sysSpaceL.tvDp else Tokens.sysSpaceGutter.tvDp
    Row(
        Modifier
            .padding(top = WORDS_TO_BUTTONS.tvDp)
            .drawnOnlyWhole(),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

// Scrolls what has focus into view by as little as it takes for it, lifted, and its ring to be whole inside the safe
// area: the lift grows a standalone button or tile by 2% of its size each way, and its ring, drawn with it, as much.
// What has focus is still to rise by `settling` pixels.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberLiftedRingInView(settling: () -> Int): BringIntoViewSpec {
    val density = LocalDensity.current
    val inset = with(density) { Tokens.sysSpaceInsetY.tvDp.toPx() }
    val ring = with(density) { (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp.toPx() }
    return remember(inset, ring, settling) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val room = inset + (size / 2f + ring) * BUTTON_LIFT - size / 2f
                val settled = offset - settling()
                val above = settled - room
                val below = settled + size + room - containerSize
                if (above < 0f) return above
                if (below > 0f) return below.coerceAtMost(above)
                return 0f
            }
        }
    }
}
