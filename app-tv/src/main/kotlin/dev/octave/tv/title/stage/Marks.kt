package dev.octave.tv.title.stage

import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt

// Room round a word's box for anti-aliasing, in canvas pixels.
private const val WORD_ROOM = 2

// One word, icon, edge or focus ring that must stay legible over the stage's picture: its box in pixels from the
// stage's top left, its color, the ratio it needs, any see-through fill of its own between it and the scrim, whether
// it is a tab's, which has a scrim of its own past the words, and whether it is an episode row's.
internal data class Mark(
    val box: Rect,
    val color: Rgb,
    val ratio: Float,
    val fill: Fill?,
    val tab: Boolean = false,
    val episode: Boolean = false,
)

// Every mark laid over a stage, where each rests. A page holds one for its stage; the words on the stage report
// themselves to it as they are placed.
internal class StageMarks {
    private val placed = mutableStateMapOf<Any, Mark>()
    private var stageAt by mutableStateOf(Offset.Unspecified)

    fun stageAt(rootPosition: Offset) {
        stageAt = rootPosition
    }

    fun place(key: Any, mark: Mark) {
        if (placed[key] != mark) placed[key] = mark
    }

    fun remove(key: Any) {
        placed.remove(key)
    }

    // The marks from the stage's top left, in whole pixels, so moving the page with its stage changes nothing.
    fun onStage(): List<Mark> {
        val origin = stageAt
        if (!origin.isSpecified) return emptyList()
        return placed.values.map { it.copy(box = wholePixels(it.box.translate(-origin))) }
    }
}

private fun wholePixels(box: Rect) = Rect(
    box.left.roundToInt().toFloat(),
    box.top.roundToInt().toFloat(),
    box.right.roundToInt().toFloat(),
    box.bottom.roundToInt().toFloat(),
)

// Where marks report to, the fill they lie on, and the row of tabs they are in. Null where nothing is over a picture, or
// inside an opaque fill.
internal class MarkScope(val marks: StageMarks, val fill: Fill?, val tabs: ScrollState? = null)

internal val LocalStageMarks = staticCompositionLocalOf<MarkScope?> { null }

// The words in `content` lie on the stage, straight on the scrim.
@Composable
internal fun OnStage(marks: StageMarks, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalStageMarks provides MarkScope(marks, fill = null), content = content)

// The words and rings in `content` are a row of tabs', which `row` slides along. Each reports every place the row takes it
// to, so sliding changes nothing.
@Composable
internal fun InTabs(row: ScrollState, content: @Composable () -> Unit) {
    val scope = LocalStageMarks.current
    val inside = remember(scope, row) { scope?.let { MarkScope(it.marks, it.fill, row) } }
    CompositionLocalProvider(LocalStageMarks provides inside, content = content)
}

private fun Rect.whereverSlid(row: ScrollState) = copy(left = left - (row.maxValue - row.value), right = right + row.value)

// What `content` draws reports no mark: it shows only with focus, and what has focus is never under the scrim.
@Composable
internal fun WithoutMarks(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalStageMarks provides null, content = content)

// The words in `content` lie on a control's own fill: see-through, they count it; opaque, they need nothing of the
// scrim.
@Composable
internal fun OnFill(color: Color, content: @Composable () -> Unit) {
    val scope = LocalStageMarks.current
    val fill = Fill(Rgb.of(color), color.alpha)
    val inside = scope?.takeIf { color.alpha < 1f }?.let { MarkScope(it.marks, fill) }
    CompositionLocalProvider(LocalStageMarks provides inside, content = content)
}

// Words in `color`, held to `ratio` (4.5:1 unless large) over the picture where they lie on a stage. Elsewhere it does
// nothing.
internal fun Modifier.wordsMark(color: Color, ratio: Float = WORDS_RATIO): Modifier = stageMark(color, ratio, WORD_ROOM.tvDp)

// A mark of `color` needing `ratio`, its box grown by `outset` (a ring lies outside its control).
internal fun Modifier.stageMark(color: Color, ratio: Float, outset: Dp = 0.dp): Modifier =
    this then StageMarkElement(color, ratio, outset, topOffset = 0.dp, bottomOffset = 0.dp, episode = false)

// An episode row's mark of `color` needing `ratio`, spanning the node's width from `topOffset` below its top to
// `bottomOffset` below its top (negative offsets reach above the row, e.g. for a lifted ring).
internal fun Modifier.episodeMark(
    color: Color,
    ratio: Float,
    topOffset: Dp,
    bottomOffset: Dp,
): Modifier = this then StageMarkElement(color, ratio, outset = 0.dp, topOffset, bottomOffset, episode = true)

private data class StageMarkElement(
    val color: Color,
    val ratio: Float,
    val outset: Dp,
    val topOffset: Dp,
    val bottomOffset: Dp,
    val episode: Boolean,
) : ModifierNodeElement<StageMarkNode>() {
    override fun create() = StageMarkNode(color, ratio, outset, topOffset, bottomOffset, episode)

    override fun update(node: StageMarkNode) {
        node.color = color
        node.ratio = ratio
        node.outset = outset
        node.topOffset = topOffset
        node.bottomOffset = bottomOffset
        node.episode = episode
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "stageMark"
    }
}

private class StageMarkNode(
    var color: Color,
    var ratio: Float,
    var outset: Dp,
    var topOffset: Dp,
    var bottomOffset: Dp,
    var episode: Boolean,
) :
    Modifier.Node(),
    CompositionLocalConsumerModifierNode,
    GlobalPositionAwareModifierNode {
    private var reportedTo: StageMarks? = null

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val scope = currentValueOf(LocalStageMarks) ?: return
        val density = currentValueOf(LocalDensity).density
        val grow = outset.value * density
        val at = coordinates.positionInRoot()
        val box = if (episode) {
            Rect(
                at.x,
                at.y + topOffset.value * density,
                at.x + coordinates.size.width,
                at.y + bottomOffset.value * density,
            )
        } else {
            Rect(
                at.x - grow,
                at.y - grow,
                at.x + coordinates.size.width + grow,
                at.y + coordinates.size.height + grow,
            )
        }
        reportedTo = scope.marks
        val places = scope.tabs?.let(box::whereverSlid) ?: box
        scope.marks.place(this, Mark(places, Rgb.of(color), ratio, scope.fill, tab = scope.tabs != null, episode = episode))
    }

    override fun onDetach() {
        reportedTo?.remove(this)
        reportedTo = null
    }
}
