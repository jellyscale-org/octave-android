package dev.octave.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.tv.home.captionGap
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.capHeightCanvas
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusLift
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Every block still to come carries a tag of its own, so a test can ask where it stood before its titles arrived: a
// picture's place is a picture's to ask about, a control's its own, and a row's heading and a lead's title apart.
internal const val LOADING_PICTURE_TAG = "loading-picture"
internal const val LOADING_CONTROL_TAG = "loading-control"
internal const val LOADING_TITLE_TAG = "loading-title"
internal const val LOADING_HEADING_TAG = "loading-heading"
internal const val LOADING_SORT_TAG = "loading-sort"

// As wide as a caption's title and its year are drawn on the boards, in canvas pixels.
private const val CAPTION_TITLE_WIDTH = 160
private const val CAPTION_META_WIDTH = 70

// The design's placeholder tone: the words' own tone at 6%, drawn over whatever the block stands on.
private const val PLACEHOLDER_INK = 0.06f

private val PLACEHOLDER_CORNER = cornerShape(OctaveCorners.small)

// Nothing shows for `patience`, then the blocks standing in for what is coming: a quick answer never flashes them.
// They never shimmer and carry no words; a screen reader hears one "Loading…" for the lot. `loading` is what the list
// is doing now: once it has an answer, the blocks never come, whatever the wait would have done.
@Composable
internal fun Placeholders(loading: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val waited = rememberPatienceElapsed()
    if (!loading || !waited) return
    val loadingWords = sharedWords(SharedR.string.state_loading)
    Column(modifier.semantics { contentDescription = loadingWords }, content = content)
}

// Whether the blocks inside are drawn yet: until then each holds its place, empty.
internal val LocalBlocksDrawn = compositionLocalOf { true }

// Placeholders around a `FocusPlace`, which is drawn at once: the blocks hold their places from the start, so that it
// stands where it will stay, and are drawn after `patience`. They say nothing: the place with focus says it is loading.
@Composable
internal fun PlaceholdersAroundFocus(content: @Composable ColumnScope.() -> Unit) {
    CompositionLocalProvider(LocalBlocksDrawn provides rememberPatienceElapsed()) {
        Column(Modifier.fillMaxSize(), content = content)
    }
}

// Whether focus is on its way to what is drawn, with nothing else holding it: to a `FocusPlace` as a screen starts to
// load, and to what replaces it. Until focus gets there, that draws the ring and the lift as if it had: without it the
// ring would be missing for a frame, and then lift with no key pressed.
internal val LocalTakesOver = compositionLocalOf { false }

// The place of what will take focus once it comes, with the ring and the lift that will have, as `requester` puts focus
// there. Select on it does nothing. `modifier` sets its size.
@Composable
internal fun FocusPlace(
    requester: FocusRequester,
    name: String,
    tone: Color,
    corner: Dp,
    lift: Float,
    modifier: Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    val ringed = focused || LocalTakesOver.current
    Box(
        modifier
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused }
            .semantics {
                contentDescription = name
                disabled()
            }
            .focusable()
            .focusLift(ringed, lift)
            .focusRing(ringed, OctaveColors.focusRing, corner = corner)
            .background(tone, cornerShape(corner)),
    )
}

// Whether the patience before placeholders show has gone by since this was first composed.
@Composable
internal fun rememberPatienceElapsed(): Boolean {
    var waited by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(Tokens.sysMotionDurationPatience.toLong())
        waited = true
    }
    return waited
}

// A placeholder block drawn at `topLeft` in the corner placeholders have.
internal fun DrawScope.drawPlaceholder(tone: Color, topLeft: Offset, size: Size) {
    translate(topLeft.x, topLeft.y) {
        drawOutline(PLACEHOLDER_CORNER.createOutline(size, layoutDirection, this), tone)
    }
}

// The placeholder tone under what is drawn on it.
@Composable
internal fun placeholderTone() = OctaveColors.textPrimary.copy(alpha = PLACEHOLDER_INK)

@Composable
private fun blockLook(shape: Shape, tag: String?): Modifier {
    if (!LocalBlocksDrawn.current) return Modifier
    val look = Modifier.background(placeholderTone(), shape)
    return if (tag == null) look else look.semantics { testTag = tag }
}

// A picture still to come, in the place, the size and the shape it will take.
@Composable
internal fun PictureBlock(
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = PLACEHOLDER_CORNER,
    tag: String = LOADING_PICTURE_TAG,
) {
    Box(
        modifier
            .size(width, height)
            .then(blockLook(shape, tag)),
    )
}

// Words still to come: `gap` under the line above, as the role's cap line sits, then a block as tall as those lines
// reach from their cap line to their last baseline, so that the words take the same room when they arrive.
@Composable
internal fun WordsBlock(
    style: TextStyle,
    width: Dp,
    gap: Dp = 0.dp,
    lines: Int = 1,
    modifier: Modifier = Modifier,
    tag: String? = null,
) {
    val density = LocalDensity.current
    val cap = density.capHeightCanvas(style)
    val lineBox = (style.fontSize.value * 2f * style.lineHeight.value * density.fontScale).roundToInt()
    val height = (cap + (lines - 1) * lineBox).tvDp
    Box(
        modifier
            .padding(top = gap)
            .size(width, height)
            .then(blockLook(PLACEHOLDER_CORNER, tag)),
    )
}

// A card's caption still to come: the title's line, then the year's, on the gaps a caption takes.
@Composable
internal fun CaptionBlocks(pictureHeight: Dp) {
    Column {
        WordsBlock(OctaveType.cardTitle, CAPTION_TITLE_WIDTH.tvDp, gap = captionGap(pictureHeight).tvDp)
        WordsBlock(OctaveType.meta, CAPTION_META_WIDTH.tvDp, gap = Tokens.sysSpaceS.tvDp)
    }
}
