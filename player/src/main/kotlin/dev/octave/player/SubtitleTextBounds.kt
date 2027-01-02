package dev.octave.player

import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import kotlin.math.ceil
import kotlin.math.roundToInt

// Matches Media3's SubtitlePainter.INNER_PADDING_RATIO.
private const val INNER_PADDING_RATIO = 0.125f

// Computes where Media3's CanvasSubtitleOutput draws each text cue inside a view `parentWidth` x `parentHeight`
// sitting at the top of a `pictureWidth` x `pictureHeight` picture, returned as shares of the picture.
@OptIn(UnstableApi::class)
internal fun measureTextBounds(
    cues: List<Cue>,
    pictureWidth: Int,
    pictureHeight: Int,
    parentHeight: Int,
    textSizePx: Float,
    typeface: Typeface?,
): List<SubtitleTextBounds> {
    if (cues.isEmpty() || pictureWidth <= 0 || pictureHeight <= 0 || parentHeight <= 0 || textSizePx <= 0f) {
        return emptyList()
    }
    val paint = TextPaint().apply {
        textSize = textSizePx
        if (typeface != null) this.typeface = typeface
    }
    return cues.mapNotNull { cue ->
        cueBounds(cue, paint, pictureWidth, pictureHeight, parentHeight)
    }
}

@OptIn(UnstableApi::class)
private fun cueBounds(
    rawCue: Cue,
    paint: TextPaint,
    pictureWidth: Int,
    pictureHeight: Int,
    parentHeight: Int,
): SubtitleTextBounds? {
    if (rawCue.bitmap != null) return null
    val text = rawCue.text ?: return null
    if (text.isBlank()) return null
    val cue = if (rawCue.verticalType != Cue.TYPE_UNSET) repositionVerticalCue(rawCue) else rawCue
    val paddingX = (paint.textSize * INNER_PADDING_RATIO + 0.5f).toInt()
    val maxWidth = pictureWidth - paddingX * 2
    val availableWidth = if (cue.size != Cue.DIMEN_UNSET) (maxWidth * cue.size).toInt() else maxWidth
    if (availableWidth <= 0) return null

    val alignment = cue.textAlignment ?: Layout.Alignment.ALIGN_CENTER
    val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, availableWidth)
        .setAlignment(alignment)
        .setLineSpacing(0f, 1f)
        .setIncludePad(true)
        .build()

    val measuredWidth = maxLineWidth(layout)
    val contentWidth = if (cue.size != Cue.DIMEN_UNSET && measuredWidth < availableWidth) availableWidth else measuredWidth
    val textWidth = contentWidth + paddingX * 2
    val left = resolveLeft(cue, textWidth, pictureWidth)
    val right = (left + textWidth).coerceAtMost(pictureWidth)
    if (right <= left) return null

    val textHeight = layout.height
    val top = resolveTop(cue, layout, textHeight, parentHeight)
    return SubtitleTextBounds(
        left = left / pictureWidth.toFloat(),
        top = top / pictureHeight.toFloat(),
        right = right / pictureWidth.toFloat(),
        bottom = (top + textHeight) / pictureHeight.toFloat(),
    )
}

private fun maxLineWidth(layout: StaticLayout): Int {
    var widest = 0
    for (line in 0 until layout.lineCount) {
        widest = maxOf(widest, ceil(layout.getLineWidth(line).toDouble()).toInt())
    }
    return widest
}

@OptIn(UnstableApi::class)
private fun resolveLeft(cue: Cue, textWidth: Int, parentWidth: Int): Int {
    if (cue.position == Cue.DIMEN_UNSET) return (parentWidth - textWidth) / 2
    val raw = resolveAnchorOffset(cue.position, cue.positionAnchor, textWidth, parentWidth).roundToInt()
    return raw.coerceAtLeast(0)
}

@OptIn(UnstableApi::class)
private fun resolveTop(cue: Cue, layout: StaticLayout, textHeight: Int, parentHeight: Int): Int {
    if (cue.line == Cue.DIMEN_UNSET) {
        val bottomPadding = (parentHeight * SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION).toInt()
        return parentHeight - textHeight - bottomPadding
    }
    val raw = if (cue.lineType == Cue.LINE_TYPE_FRACTION) {
        resolveAnchorOffset(cue.line, cue.lineAnchor, textHeight, parentHeight).roundToInt()
    } else {
        val firstLineHeight = layout.getLineBottom(0) - layout.getLineTop(0)
        if (cue.line >= 0f) {
            (cue.line * firstLineHeight).roundToInt()
        } else {
            ((cue.line + 1f) * firstLineHeight).roundToInt() + parentHeight - textHeight
        }
    }
    return when {
        raw + textHeight > parentHeight -> parentHeight - textHeight
        raw < 0 -> 0
        else -> raw
    }
}

@OptIn(UnstableApi::class)
private fun resolveAnchorOffset(anchorFraction: Float, anchorType: Int, contentSize: Int, containerSize: Int): Float {
    val position = containerSize * anchorFraction
    return when (anchorType) {
        Cue.ANCHOR_TYPE_MIDDLE -> position - contentSize / 2f
        Cue.ANCHOR_TYPE_END -> position - contentSize
        else -> position
    }
}

// Mirrors Media3's CanvasSubtitleOutput.repositionVerticalCue so vertical lines report where they are drawn.
@OptIn(UnstableApi::class)
private fun repositionVerticalCue(cue: Cue): Cue {
    val builder = cue.buildUpon()
        .setPosition(Cue.DIMEN_UNSET)
        .setPositionAnchor(Cue.TYPE_UNSET)
        .setTextAlignment(null)
    if (cue.lineType == Cue.LINE_TYPE_FRACTION) {
        builder.setLine(1f - cue.line, Cue.LINE_TYPE_FRACTION)
    } else {
        builder.setLine(-cue.line - 1f, Cue.LINE_TYPE_NUMBER)
    }
    when (cue.lineAnchor) {
        Cue.ANCHOR_TYPE_END -> builder.setLineAnchor(Cue.ANCHOR_TYPE_START)
        Cue.ANCHOR_TYPE_START -> builder.setLineAnchor(Cue.ANCHOR_TYPE_END)
        else -> Unit
    }
    return builder.build()
}
