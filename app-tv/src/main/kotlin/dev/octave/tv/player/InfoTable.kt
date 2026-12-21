package dev.octave.tv.player

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.tvDp

private val SCROLL_FADE = 24.tvDp

// A label never wraps or breaks: its column is as wide as the longest label at the current text size (never narrower
// than the usual column). When that would take more than a third of the panel, each label sits above its values.
internal class InfoColumns(val label: Dp, val stacked: Boolean)

@Composable
internal fun InfoTable(labels: List<String>, content: @Composable (InfoColumns) -> Unit) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val longest = remember(labels, measurer, density) {
            with(density) {
                labels.maxOfOrNull { measurer.measure(it, HOW_TABLE_LABEL, softWrap = false, maxLines = 1).size.width }
                    ?.toDp()
                    ?.plus(1.dp) ?: 0.dp
            }
        }
        val columns = InfoColumns(maxOf(HOW_PART_WIDTH, longest), stacked = longest > maxWidth / 3)
        Column(Modifier.fillMaxWidth()) { content(columns) }
    }
}

@Composable
internal fun InfoTableHeader(columns: InfoColumns, left: String, right: String) {
    val colors = OctaveColors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = HOW_HEADER_BOTTOM),
        horizontalArrangement = Arrangement.spacedBy(HOW_COL_GAP),
    ) {
        if (!columns.stacked) Spacer(Modifier.width(columns.label))
        TightText(left, HOW_TABLE_LABEL, Modifier.width(HOW_FILM_WIDTH), color = colors.textSecondary)
        TightText(right, HOW_TABLE_LABEL, Modifier.weight(1f), color = colors.textSecondary)
    }
}

// The label, then its values: beside each other, or the label above them when the table is stacked.
@Composable
internal fun InfoTableRow(
    columns: InfoColumns,
    label: String,
    modifier: Modifier = Modifier,
    values: @Composable RowScope.() -> Unit,
) {
    if (columns.stacked) {
        Column(modifier.fillMaxWidth().padding(vertical = HOW_ROW_PADDING_Y)) {
            RowLabel(label, Modifier.padding(bottom = HOW_WHY_TOP))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(HOW_COL_GAP), content = values)
        }
    } else {
        Row(
            modifier.fillMaxWidth().padding(vertical = HOW_ROW_PADDING_Y),
            horizontalArrangement = Arrangement.spacedBy(HOW_COL_GAP),
        ) {
            RowLabel(label, Modifier.width(columns.label).alignByBaseline())
            values()
        }
    }
}

@Composable
private fun RowLabel(label: String, modifier: Modifier) =
    TightText(label, HOW_TABLE_LABEL, modifier, color = OctaveColors.textSecondary)

// Tall content scrolls under a soft fade: at the foot while more is below, at the top once scrolled.
internal fun Modifier.scrollEdgeFade(state: ScrollState): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val fade = minOf(SCROLL_FADE.toPx(), size.height / 2)
        if (state.value > 0) {
            drawRect(
                Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = fade),
                size = Size(size.width, fade),
                blendMode = BlendMode.DstIn,
            )
        }
        if (state.canScrollForward) {
            drawRect(
                Brush.verticalGradient(
                    listOf(Color.Black, Color.Transparent),
                    startY = size.height - fade,
                    endY = size.height,
                ),
                topLeft = Offset(0f, size.height - fade),
                size = Size(size.width, fade),
                blendMode = BlendMode.DstIn,
            )
        }
    }
