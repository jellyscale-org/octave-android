package dev.octave.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.capHeightCanvas
import dev.octave.tv.ui.theme.cornerShape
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
            .background(placeholderTone(), shape)
            .semantics { testTag = tag },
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
            .background(placeholderTone(), PLACEHOLDER_CORNER)
            .then(if (tag == null) Modifier else Modifier.semantics { testTag = tag }),
    )
}

// A card's caption still to come: the title's line, then the year's, on the gaps a caption takes.
@Composable
internal fun CaptionBlocks() {
    Column {
        WordsBlock(OctaveType.cardTitle, CAPTION_TITLE_WIDTH.tvDp, gap = Tokens.sysSpaceL.tvDp)
        WordsBlock(OctaveType.meta, CAPTION_META_WIDTH.tvDp, gap = Tokens.sysSpaceS.tvDp)
    }
}
