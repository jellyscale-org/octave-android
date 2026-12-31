package dev.octave.tv.player

import android.graphics.BlurMaskFilter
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.asAndroidPath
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
import androidx.compose.ui.unit.sp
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

// Arc geometry for the circular arrow (clockwise for forward, mirrored for backward).
// Starts just left of 12 o'clock and sweeps clockwise to about 10:30, where the arrowhead finishes the turn.
private const val ARC_START_DEG = -98f
private const val ARC_SWEEP_DEG = 304f
private const val ARROW_HEAD_LENGTH_PX = 34
private const val ARROW_HEAD_HALF_WIDTH_PX = 22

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
    val canvasSide = ((RING_RADIUS_PX + ARROW_HEAD_HALF_WIDTH_PX + EDGE_PX + SHADOW_BLUR_PX * 2) * 2).toInt().tvDp
    val ringRadius = with(density) { RING_RADIUS_PX.tvDp.toPx() }
    val ringStroke = with(density) { RING_STROKE_PX.tvDp.toPx() }
    val edgeWidth = with(density) { (EDGE_PX * 2).toInt().tvDp.toPx() }
    val shadowBlur = with(density) { SHADOW_BLUR_PX.tvDp.toPx() }
    val shadowDrop = with(density) { SHADOW_OFFSET_Y_PX.tvDp.toPx() }
    val headLength = with(density) { ARROW_HEAD_LENGTH_PX.tvDp.toPx() }
    val headHalfWidth = with(density) { ARROW_HEAD_HALF_WIDTH_PX.tvDp.toPx() }

    val shadowPaint = remember(shadowBlur) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = SHADOW_COLOR.toArgb()
            maskFilter = BlurMaskFilter(shadowBlur, BlurMaskFilter.Blur.NORMAL)
        }
    }

    val arrowColor = if (snapshot.rose) colors.playerFill else colors.playerTextPrimary
    val durationMs = controls.lengthMs ?: 0L
    val numberText = formatSkipDistance(snapshot.distanceMs)
    val numberSp = (skipNumberSizePx(snapshot.distanceMs) / 2f).sp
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
                            radius = ringRadius,
                            strokeWidth = ringStroke,
                            edgeWidth = edgeWidth,
                            headLength = headLength,
                            headHalfWidth = headHalfWidth,
                            fill = arrowColor,
                            shadowPaint = shadowPaint,
                            shadowDrop = shadowDrop,
                        )
                    }
                }
            }
            // Dark outline behind fill keeps the number crisp on bright snow without touching the ring.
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

private fun DrawScope.drawSkipArrow(
    center: Offset,
    radius: Float,
    strokeWidth: Float,
    edgeWidth: Float,
    headLength: Float,
    headHalfWidth: Float,
    fill: Color,
    shadowPaint: android.graphics.Paint,
    shadowDrop: Float,
) {
    val endAngleDeg = ARC_START_DEG + ARC_SWEEP_DEG
    val endRad = endAngleDeg * (PI / 180.0)
    // Position the arrowhead at the arc's end, pointing along the forward tangent with a slight inward curve.
    val endPoint = Offset(
        center.x + (radius * cos(endRad)).toFloat(),
        center.y + (radius * sin(endRad)).toFloat(),
    )
    val tangentAngleDeg = endAngleDeg + 90f - 8f
    val tangentRad = tangentAngleDeg * (PI / 180.0)
    val dir = Offset(cos(tangentRad).toFloat(), sin(tangentRad).toFloat())
    val normal = Offset(-dir.y, dir.x)

    // Base slightly overlaps the arc end so the ring and arrowhead join seamlessly with no gap.
    val base = endPoint - dir * (headLength * 0.25f)
    val tip = base + dir * headLength
    val leftWing = base + normal * headHalfWidth
    val rightWing = base - normal * headHalfWidth
    val arrowHead = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(leftWing.x, leftWing.y)
        lineTo(rightWing.x, rightWing.y)
        close()
    }

    val arcTopLeft = Offset(center.x - radius, center.y - radius)
    val arcSize = Size(radius * 2, radius * 2)

    // 1. Soft shadow behind ring + arrowhead.
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        native.save()
        native.translate(0f, shadowDrop)
        shadowPaint.style = android.graphics.Paint.Style.STROKE
        shadowPaint.strokeWidth = strokeWidth + edgeWidth
        shadowPaint.strokeCap = android.graphics.Paint.Cap.ROUND
        native.drawArc(
            arcTopLeft.x,
            arcTopLeft.y,
            arcTopLeft.x + arcSize.width,
            arcTopLeft.y + arcSize.height,
            ARC_START_DEG,
            ARC_SWEEP_DEG,
            false,
            shadowPaint,
        )
        shadowPaint.style = android.graphics.Paint.Style.FILL_AND_STROKE
        shadowPaint.strokeWidth = edgeWidth
        shadowPaint.strokeJoin = android.graphics.Paint.Join.ROUND
        native.drawPath(arrowHead.asAndroidPath(), shadowPaint)
        native.restore()
    }

    // 2. Dark edge outline behind both shapes so no outline seam shows where the arrowhead meets the ring.
    drawArc(
        color = OUTLINE_COLOR,
        startAngle = ARC_START_DEG,
        sweepAngle = ARC_SWEEP_DEG,
        useCenter = false,
        topLeft = arcTopLeft,
        size = arcSize,
        style = Stroke(width = strokeWidth + edgeWidth, cap = StrokeCap.Round),
    )
    drawPath(
        path = arrowHead,
        color = OUTLINE_COLOR,
        style = Stroke(width = edgeWidth, join = StrokeJoin.Round),
    )

    // 3. Solid fill on top.
    drawArc(
        color = fill,
        startAngle = ARC_START_DEG,
        sweepAngle = ARC_SWEEP_DEG,
        useCenter = false,
        topLeft = arcTopLeft,
        size = arcSize,
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
    )
    drawPath(path = arrowHead, color = fill)
}
