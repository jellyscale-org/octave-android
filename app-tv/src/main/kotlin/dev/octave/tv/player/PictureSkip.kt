package dev.octave.tv.player

import android.graphics.BlurMaskFilter
import android.graphics.CornerPathEffect
import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import dev.octave.design.R as SharedR

// Exact design dimensions in 1080p canvas px (converted via tvDp).
private const val RING_RADIUS_PX = 72
private const val RING_STROKE_PX = 10
private const val EDGE_PX = 3.5f
private const val SHADOW_BLUR_PX = 8
private const val SHADOW_OFFSET_Y_PX = 2
private const val LINE_HEIGHT_PX = 6

// Exact ring and arrowhead geometry measured clockwise from 12 o'clock (in 1080p canvas px).
private const val ARC_START_FROM_TOP_DEG = 20f
private const val ARC_END_FROM_TOP_DEG = 308f
private const val HEAD_BASE_FROM_TOP_DEG = 303f
private const val HEAD_OUTER_RADIUS_PX = 89
private const val HEAD_INNER_RADIUS_PX = 55
private const val HEAD_TIP_RADIUS_PX = 71
private const val HEAD_TIP_FROM_TOP_DEG = 345f
private const val HEAD_CORNER_RADIUS_PX = 3

private val OUTLINE_COLOR = Color.Black.copy(alpha = 0.80f)
private val SHADOW_COLOR = Color.Black.copy(alpha = 0.45f)

// Exposes the current skip arrow snapshot to tests without affecting screen readers.
internal val SkipArrow = SemanticsPropertyKey<SkipArrowSnapshot>("SkipArrow")
private var SemanticsPropertyReceiver.skipArrow by SkipArrow

// The skip arrow in the middle of the picture and the thin rose line on the bottom edge.
// Reads rotation and fade alpha inside the draw phase so the player never recomposes on animation frames.
@Composable
internal fun BoxScope.PictureSkipOverlay(
    controls: PlayerControls,
    loading: Boolean,
    openingDone: Boolean,
) {
    val skip = controls.pictureSkip
    val reducedMotion = isReducedMotion()
    val currentLoading by rememberUpdatedState(loading)
    val currentReducedMotion by rememberUpdatedState(reducedMotion)
    LaunchedEffect(skip, loading) {
        if (!loading) skip.handedOverToO = false
    }
    LaunchedEffect(skip, skip.visible, controls.failed) {
        if (!skip.visible || controls.failed) return@LaunchedEffect
        while (skip.visible && !controls.failed) {
            withInfiniteAnimationFrameMillis { atMs -> skip.frame(atMs, currentLoading, currentReducedMotion) }
        }
    }

    if (controls.failed || !openingDone || controls.shown != Shown.Nothing) return
    val snapshot = skip.snapshot ?: return

    val colors = OctaveColors
    val loadingWords = sharedWords(SharedR.string.state_loading)
    val density = LocalDensity.current
    val canvasSide = ((HEAD_OUTER_RADIUS_PX + EDGE_PX + SHADOW_BLUR_PX * 2) * 2).toInt().tvDp
    val ringRadius = with(density) { RING_RADIUS_PX.tvDp.toPx() }
    val ringStroke = with(density) { RING_STROKE_PX.tvDp.toPx() }
    val edgeWidth = with(density) { (EDGE_PX * 2).toInt().tvDp.toPx() }
    val shadowBlur = with(density) { SHADOW_BLUR_PX.tvDp.toPx() }
    val shadowDrop = with(density) { SHADOW_OFFSET_Y_PX.tvDp.toPx() }
    val headOuterRadius = with(density) { HEAD_OUTER_RADIUS_PX.tvDp.toPx() }
    val headInnerRadius = with(density) { HEAD_INNER_RADIUS_PX.tvDp.toPx() }
    val headTipRadius = with(density) { HEAD_TIP_RADIUS_PX.tvDp.toPx() }
    val headCornerRadius = with(density) { HEAD_CORNER_RADIUS_PX.tvDp.toPx() }

    val shadowPaint = remember(shadowBlur) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = SHADOW_COLOR.toArgb()
            maskFilter = BlurMaskFilter(shadowBlur, BlurMaskFilter.Blur.NORMAL)
        }
    }
    val headCornerEffect = remember(headCornerRadius) { CornerPathEffect(headCornerRadius) }
    val headFillPaint = remember(headCornerEffect) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
            pathEffect = headCornerEffect
        }
    }
    val headOutlinePaint = remember(edgeWidth, headCornerEffect) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = edgeWidth
            strokeJoin = android.graphics.Paint.Join.ROUND
            color = OUTLINE_COLOR.toArgb()
            pathEffect = headCornerEffect
        }
    }

    val arrowColor = if (snapshot.rose) colors.playerFill else colors.playerTextPrimary
    val durationMs = controls.lengthMs ?: 0L
    val numberText = formatSkipDistance(snapshot.distanceMs)
    // Fixed in canvas px so the number stays inside the ring at every TV text size (46 / 37 / 30 px).
    val numberSp = with(density) { skipNumberSizePx(snapshot.distanceMs).tvDp.toSp() }
    val numberStyle = OctaveType.time.copy(
        fontSize = numberSp,
        fontWeight = FontWeight.SemiBold,
        lineHeight = numberSp,
    )
    val numberOutlineStyle = numberStyle.copy(
        color = OUTLINE_COLOR,
        drawStyle = Stroke(width = edgeWidth, join = StrokeJoin.Round),
        shadow = Shadow(SHADOW_COLOR, Offset(0f, shadowDrop), shadowBlur),
    )
    val numberFillStyle = numberStyle.copy(color = colors.playerTextPrimary)

    Box(
        Modifier
            .matchParentSize()
            .graphicsLayer { alpha = skip.alpha }
            .semantics {
                skipArrow = snapshot
                if (snapshot.rose) {
                    contentDescription = loadingWords
                    liveRegion = LiveRegionMode.Polite
                }
            },
    ) {
        // Center arrow + upright number.
        Box(Modifier.align(Alignment.Center), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(canvasSide)) {
                val mirror = if (snapshot.forward) 1f else -1f
                scale(scaleX = mirror, scaleY = 1f, pivot = center) {
                    rotate(degrees = skip.angle, pivot = center) {
                        drawSkipArrow(
                            center = center,
                            ringRadius = ringRadius,
                            ringStroke = ringStroke,
                            edgeWidth = edgeWidth,
                            headOuterRadius = headOuterRadius,
                            headInnerRadius = headInnerRadius,
                            headTipRadius = headTipRadius,
                            fill = arrowColor,
                            shadowPaint = shadowPaint,
                            headFillPaint = headFillPaint,
                            headOutlinePaint = headOutlinePaint,
                            shadowDrop = shadowDrop,
                        )
                    }
                }
            }
            // Dark outline behind fill keeps the number crisp on bright pictures without touching the ring.
            BasicText(
                text = numberText,
                style = numberOutlineStyle,
                modifier = Modifier.clearAndSetSemantics {},
                maxLines = 1,
            )
            BasicText(
                text = numberText,
                style = numberFillStyle,
                maxLines = 1,
            )
        }

        // Thin rose line along the very bottom edge showing the place in the title.
        Canvas(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(LINE_HEIGHT_PX.tvDp),
        ) {
            if (durationMs <= 0L) return@Canvas
            val fraction = (snapshot.targetMs.toFloat() / durationMs).coerceIn(0f, 1f)
            drawRect(colors.playerFill, size = Size(size.width * fraction, size.height))
        }
    }
}

private fun polarFromTop(center: Offset, radius: Float, degreesFromTop: Float): Offset {
    val rad = (degreesFromTop - 90f) * (PI / 180.0)
    return Offset(
        center.x + (radius * cos(rad)).toFloat(),
        center.y + (radius * sin(rad)).toFloat(),
    )
}

private fun DrawScope.drawSkipArrow(
    center: Offset,
    ringRadius: Float,
    ringStroke: Float,
    edgeWidth: Float,
    headOuterRadius: Float,
    headInnerRadius: Float,
    headTipRadius: Float,
    fill: Color,
    shadowPaint: android.graphics.Paint,
    headFillPaint: android.graphics.Paint,
    headOutlinePaint: android.graphics.Paint,
    shadowDrop: Float,
) {
    val outer = polarFromTop(center, headOuterRadius, HEAD_BASE_FROM_TOP_DEG)
    val inner = polarFromTop(center, headInnerRadius, HEAD_BASE_FROM_TOP_DEG)
    val tip = polarFromTop(center, headTipRadius, HEAD_TIP_FROM_TOP_DEG)
    val arrowHead = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(outer.x, outer.y)
        lineTo(inner.x, inner.y)
        close()
    }
    val nativeHead = arrowHead.asAndroidPath()

    // Android drawArc measures 0 deg at 3 o'clock clockwise, so subtract 90 deg from top-based design angles.
    val arcStart = ARC_START_FROM_TOP_DEG - 90f
    val arcSweep = ARC_END_FROM_TOP_DEG - ARC_START_FROM_TOP_DEG
    val arcTopLeft = Offset(center.x - ringRadius, center.y - ringRadius)
    val arcSize = Size(ringRadius * 2, ringRadius * 2)

    // 1. Soft shadow behind ring + arrowhead.
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        native.save()
        native.translate(0f, shadowDrop)
        shadowPaint.style = android.graphics.Paint.Style.STROKE
        shadowPaint.strokeWidth = ringStroke + edgeWidth
        shadowPaint.strokeCap = android.graphics.Paint.Cap.ROUND
        native.drawArc(
            arcTopLeft.x,
            arcTopLeft.y,
            arcTopLeft.x + arcSize.width,
            arcTopLeft.y + arcSize.height,
            arcStart,
            arcSweep,
            false,
            shadowPaint,
        )
        shadowPaint.style = android.graphics.Paint.Style.FILL_AND_STROKE
        shadowPaint.strokeWidth = edgeWidth
        shadowPaint.strokeJoin = android.graphics.Paint.Join.ROUND
        native.drawPath(nativeHead, shadowPaint)
        native.restore()
    }

    // 2. Dark edge outline behind both shapes so no outline seam shows where the arrowhead meets the ring.
    drawArc(
        color = OUTLINE_COLOR,
        startAngle = arcStart,
        sweepAngle = arcSweep,
        useCenter = false,
        topLeft = arcTopLeft,
        size = arcSize,
        style = Stroke(width = ringStroke + edgeWidth, cap = StrokeCap.Round),
    )
    drawIntoCanvas { canvas -> canvas.nativeCanvas.drawPath(nativeHead, headOutlinePaint) }

    // 3. Solid fill on top with slightly rounded arrowhead corners.
    drawArc(
        color = fill,
        startAngle = arcStart,
        sweepAngle = arcSweep,
        useCenter = false,
        topLeft = arcTopLeft,
        size = arcSize,
        style = Stroke(width = ringStroke, cap = StrokeCap.Round),
    )
    headFillPaint.color = fill.toArgb()
    drawIntoCanvas { canvas -> canvas.nativeCanvas.drawPath(nativeHead, headFillPaint) }
}
