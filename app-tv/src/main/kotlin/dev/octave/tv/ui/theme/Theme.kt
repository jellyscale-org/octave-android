package dev.octave.tv.ui.theme

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.ceil
import kotlin.math.min
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.octave.design.OctaveTokensTvDarkMoreContrast
import dev.octave.design.OctaveTokensTvDarkMoreContrastReducedMotion
import dev.octave.design.OctaveTokensTvDarkReducedMotion
import dev.octave.design.TvDarkTokens
import dev.octave.tv.title.stage.EDGE_RATIO
import dev.octave.tv.title.stage.WORDS_RATIO
import dev.octave.tv.title.stage.stageMark
import dev.octave.tv.title.stage.wordsMark
import dev.octave.design.OctaveTokensTvDark as Tokens

// A token `px` is a pixel of the 1920x1080 canvas: half a dp on Android TV.
val Int.tvDp: Dp get() = (this / 2f).dp

internal fun tokenColor(hex: String, alpha: Double = 1.0): Color =
    Color(android.graphics.Color.parseColor(hex)).copy(alpha = alpha.toFloat())

// Secondary text on a blue ground, where the neutral warm gray would sit wrong against the blue.
private val BLUE_SECONDARY = Color(0xFFC9D2DD)

// Whether a ground's hue is blue, by its RGB: hue between 190 and 260 degrees with some saturation.
private fun isBlueGround(ground: Color): Boolean {
    val red = ground.red
    val green = ground.green
    val blue = ground.blue
    val largest = maxOf(red, green, blue)
    val smallest = minOf(red, green, blue)
    val spread = largest - smallest
    if (spread < 0.02f) return false
    val hue = when (largest) {
        red -> (60f * ((green - blue) / spread) + 360f) % 360f
        green -> 60f * ((blue - red) / spread) + 120f
        else -> 60f * ((red - green) / spread) + 240f
    }
    return hue in 190f..260f
}

// The colors of one variant of the design. On a title's screens `row` stands in for the neutral ground, raised and
// control tones. Secondary text takes the blue tone on a blue ground, unless the device asks for more contrast.
class OctavePalette(tokens: TvDarkTokens, row: AmbientRow? = null, higherContrast: Boolean = false) {
    val ground = row?.ground ?: tokenColor(tokens.sysColorGround)
    val wash = row?.wash ?: tokenColor(tokens.refColorAmbientNeutralWash)
    val textPrimary = tokenColor(tokens.sysColorTextPrimary)
    val textSecondary = if (!higherContrast && row != null && isBlueGround(row.ground)) {
        BLUE_SECONDARY
    } else {
        tokenColor(tokens.sysColorTextSecondary)
    }
    // The neutral warm gray on every ground, blue or not: a title page's meta line keeps it.
    val textSecondaryNeutral = tokenColor(tokens.sysColorTextSecondary)
    val textDisplay = tokenColor(tokens.sysColorTextDisplay)
    val focusRing = tokenColor(tokens.sysColorFocusRing)
    val placeholder = row?.raised ?: tokenColor(tokens.sysColorSurfacePlaceholder)
    val surfaceControl = row?.control ?: tokenColor(tokens.sysColorSurfaceControl)
    val tabTextRest = tokenColor(tokens.compTabTextRest)
    val tabTextSelected = tokenColor(tokens.compTabTextSelected)
    val tabIndicator = tokenColor(tokens.compTabIndicator)
    val progressTrack = tokenColor(tokens.compProgressTrack)
    val progressFill = tokenColor(tokens.compProgressFill)
    val playMarkDisc = tokenColor(tokens.sysColorPlayMarkDisc, tokens.sysColorPlayMarkDiscAlpha)
    val playMarkSymbol = tokenColor(tokens.sysColorPlayMarkSymbol)
    val typeCardTint = tokenColor(tokens.sysColorTypeCardTint)
    val typeCardInitial = tokenColor(tokens.sysColorTypeCardInitial)
    val textAccent = tokenColor(tokens.sysColorTextAccent)
    val textDisabled = tokenColor(tokens.sysColorTextDisabled)
    val accentMark = tokenColor(tokens.sysColorAccentMark)
    val accentTint = tokenColor(tokens.sysColorAccentTint)
    val accentFill = tokenColor(tokens.sysColorAccentFill)
    val lineStrong = tokenColor(tokens.sysColorLineStrong)
    val lineSubtle = tokenColor(tokens.sysColorLineSubtle)
    val lineHairline = tokenColor(tokens.sysColorLineHairline, tokens.sysColorLineHairlineAlpha)
    val sheetFill = row?.raised ?: tokenColor(tokens.compSheetFill)
    val rowFillCurrent = row?.control ?: tokenColor(tokens.compRowFillCurrent)
    val scrim = row?.scrim ?: tokenColor(tokens.compSheetScrim, tokens.compSheetScrimAlpha)
    val playerBand = row?.band ?: tokenColor(tokens.sysColorPlayerBand, tokens.sysColorPlayerBandAlpha)
    val playerFill = tokenColor(tokens.sysColorPlayerFill)
    val playerTextPrimary = tokenColor(tokens.sysColorPlayerTextPrimary)
    val playerTextSecondary = tokenColor(tokens.sysColorPlayerTextSecondary)
    val scrubberThumb = tokenColor(tokens.compScrubberThumb)
    val stateDanger = tokenColor(tokens.sysColorStateDanger)
    val textOnAccent = tokenColor(tokens.sysColorTextOnAccent)
    val surfaceRaised = row?.raised ?: tokenColor(tokens.sysColorSurfaceRaised)
    val fieldFill = tokenColor(tokens.compFieldFill)
    val fieldRule = tokenColor(tokens.compFieldRule)
    val fieldRuleError = tokenColor(tokens.compFieldRuleError)
}

// The design's variant for the device's contrast and motion settings, on a title's ambient `row` where one is given.
internal class ThemeVariant(
    val tokens: TvDarkTokens,
    val reducedMotion: Boolean,
    val higherContrast: Boolean,
    row: AmbientRow? = null,
) {
    val colors = OctavePalette(tokens, row, higherContrast)
}

private fun tokensFor(higherContrast: Boolean, reducedMotion: Boolean): TvDarkTokens = when {
    higherContrast && reducedMotion -> OctaveTokensTvDarkMoreContrastReducedMotion
    higherContrast -> OctaveTokensTvDarkMoreContrast
    reducedMotion -> OctaveTokensTvDarkReducedMotion
    else -> Tokens
}

private val LocalOctaveTheme = staticCompositionLocalOf {
    ThemeVariant(Tokens, reducedMotion = false, higherContrast = false)
}

@Composable
internal fun OctaveTheme(higherContrast: Boolean, reducedMotion: Boolean, content: @Composable () -> Unit) {
    val theme = remember(higherContrast, reducedMotion) {
        ThemeVariant(tokensFor(higherContrast, reducedMotion), reducedMotion, higherContrast)
    }
    CompositionLocalProvider(LocalOctaveTheme provides theme, content = content)
}

// `content` sits on a title's ambient row: its ground, raised and control tones stand in for the neutral ones.
@Composable
internal fun TitleRowTheme(row: AmbientRow, content: @Composable () -> Unit) {
    val theme = LocalOctaveTheme.current
    val titled = remember(theme, row) { ThemeVariant(theme.tokens, theme.reducedMotion, theme.higherContrast, row) }
    CompositionLocalProvider(LocalOctaveTheme provides titled, content = content)
}

private val LocalScreenReader = compositionLocalOf { false }

// Follows the device's settings for as long as it is shown.
@Composable
internal fun DeviceOctaveTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val settings = remember(context) { DeviceSettings(context) }
    DisposableEffect(settings) {
        val stop = settings.watch()
        onDispose { stop() }
    }
    CompositionLocalProvider(LocalScreenReader provides settings.screenReader) {
        OctaveTheme(settings.higherContrast, settings.reducedMotion, content)
    }
}

val OctaveColors: OctavePalette
    @Composable @ReadOnlyComposable get() = LocalOctaveTheme.current.colors

// The tokens of the variant in use: the colours and motion durations that differ by the device's settings.
internal val OctaveTokens: TvDarkTokens
    @Composable @ReadOnlyComposable get() = LocalOctaveTheme.current.tokens

// Scrolling jumps instead of gliding.
@Composable
@ReadOnlyComposable
internal fun isReducedMotion(): Boolean = LocalOctaveTheme.current.reducedMotion

// The device asks for more contrast.
@Composable
@ReadOnlyComposable
internal fun isHigherContrast(): Boolean = LocalOctaveTheme.current.higherContrast

// Whether a screen reader is on.
@Composable
@ReadOnlyComposable
internal fun isScreenReaderOn(): Boolean = LocalScreenReader.current

// Soft corners, sized to what they round. Pictures take `poster` (12 px); small is for what a ring defaults to.
object OctaveCorners {
    val small = Tokens.refRadiusSmall.tvDp
    val large = Tokens.refRadiusLarge.tvDp
    val poster = Tokens.refRadiusRow.tvDp
}

// Focus lift scales: pictures grow more than standalone buttons.
const val PICTURE_LIFT = 1.08f
const val BUTTON_LIFT = 1.04f

// How far a lifted shape's ring reaches past its edge, in canvas pixels, for a shape `sizeCanvasPx` across: the
// ring's own reach (offset plus width) grown by the lift, which moves the ring out by the lift's share of half
// the shape and the reach. Layouts that place a lifted item at the safe area's edge give it this much room, so
// the lifted shape and its whole ring stay inside and touch nothing.
fun liftedRingReach(sizeCanvasPx: Int, lift: Float): Int {
    val outset = Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth
    val grown = (sizeCanvasPx / 2f + outset) * (lift - 1f)
    return outset + grown.toInt() + if (grown > grown.toInt()) 1 else 0
}

// The same reach, in canvas pixels, for a shape laid out `size` across: a dp is two canvas pixels at any density,
// so a laid-out size never reaches the canvas helper as the device's own pixels.
fun liftedRingReach(size: Dp, lift: Float): Int = liftedRingReach(ceil(size.value * 2f).toInt(), lift)

// The lift that comes with focus: it scales from the center over the focus duration, which the reduced-motion
// tokens set to nothing, so the change is instant where the device asks for stillness. It scales the drawing only,
// so layout and the bounds a screen reader reports stay where they were laid out.
@Composable
fun Modifier.focusLift(focused: Boolean, scale: Float): Modifier {
    val lifted by animateFloatAsState(
        targetValue = if (focused) scale else 1f,
        animationSpec = tween(OctaveTokens.sysMotionDurationFocus),
        label = "focusLift",
    )
    return drawWithContent {
        val content = this
        scale(scaleX = lifted, scaleY = lifted, pivot = center) { with(content) { drawContent() } }
    }
}

fun cornerShape(corner: Dp) = RoundedCornerShape(corner)

// Android TV's settings offer up to 130%, where the large-text layouts start.
@Composable
fun isLargeText(): Boolean = LocalDensity.current.fontScale >= 1.3f

@Composable
fun OctaveText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = OctaveColors.textPrimary,
    maxLines: Int = Int.MAX_VALUE,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    BasicText(
        text = text,
        modifier = modifier.wordsMark(color),
        style = style.copy(color = color),
        onTextLayout = onTextLayout,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
fun OctaveText(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = OctaveColors.textPrimary,
    maxLines: Int = Int.MAX_VALUE,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    BasicText(
        text = text,
        modifier = modifier.wordsMark(color),
        style = style.copy(color = color),
        onTextLayout = onTextLayout,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

// A film's or show's title set large.
@Composable
fun TitleText(text: String, modifier: Modifier = Modifier, maxLines: Int = 2) =
    TightText(text, OctaveType.title, modifier, OctaveColors.textDisplay, maxLines)

// Words in a role whose line height is shorter than its face, which Android never sets a line shorter than: the box
// is trimmed to the line height, as on the web, the words centred in it.
@Composable
fun TightText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = OctaveColors.textPrimary,
    maxLines: Int = Int.MAX_VALUE,
    // The contrast the words keep over a stage's picture.
    ratio: Float = WORDS_RATIO,
    // How many opening characters are set SemiBold.
    semiBold: Int = 0,
    onLines: (Int) -> Unit = {},
) {
    val lineHeight = with(LocalDensity.current) { style.fontSize.toPx() * style.lineHeight.value }
    val lines = remember { intArrayOf(1) }
    BasicText(
        text = buildAnnotatedString {
            append(text)
            if (semiBold > 0) addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), 0, semiBold)
        },
        modifier = modifier.wordsMark(color, ratio).layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val height = min(placeable.height, ceil(lines[0] * lineHeight).toInt())
            layout(placeable.width, height) { placeable.place(0, (height - placeable.height) / 2) }
        },
        style = style.copy(color = color),
        onTextLayout = {
            lines[0] = it.lineCount
            onLines(it.lineCount)
        },
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

// The dark edge of the title's ground drawn outside the focus ring, in canvas pixels.
internal const val FOCUS_RING_EDGE = 3

// Total reach of the focus ring and its outer dark edge past the focused shape, in canvas pixels.
internal val FOCUS_RING_REACH = Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth + FOCUS_RING_EDGE

// The ring sits outside what has focus, past a gap of the ground, with a dark edge of the ground outside it too, so it
// reads over any picture; its corners are those of what it surrounds widened by the gap and the ring, so they stay
// concentric. `corner` is the radius of what it surrounds. On a stage, the ring's place is held to 3:1 over the picture
// whether or not it is drawn, so focus moving changes nothing under it. `gap` fills from the outer edge all the way
// behind what it surrounds, for opaque pictures so no hairline lets the picture through at fractional densities.
@Composable
fun Modifier.focusRing(
    focused: Boolean,
    color: Color,
    corner: Dp = OctaveCorners.small,
    gap: Color? = null,
): Modifier {
    val ground = OctaveColors.ground
    return this
        .stageMark(color, EDGE_RATIO, (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp)
        .drawBehind {
            if (!focused) return@drawBehind
            val width = Tokens.sysFocusRingWidth.tvDp.toPx()
            val offset = Tokens.sysFocusRingOffset.tvDp.toPx()
            val edge = FOCUS_RING_EDGE.tvDp.toPx()
            val baseCorner = corner.toPx().coerceAtMost(size.minDimension / 2f)
            val bandWidth = offset + width + edge
            if (gap != null) {
                val outerOutset = bandWidth
                val outerRadius = CornerRadius(baseCorner + outerOutset)
                drawRoundRect(
                    gap,
                    Offset(-outerOutset, -outerOutset),
                    Size(size.width + 2 * outerOutset, size.height + 2 * outerOutset),
                    outerRadius,
                )
            } else {
                val bandOutset = bandWidth / 2f
                val bandRadius = CornerRadius(baseCorner + bandOutset)
                drawRoundRect(
                    ground,
                    Offset(-bandOutset, -bandOutset),
                    Size(size.width + 2 * bandOutset, size.height + 2 * bandOutset),
                    bandRadius,
                    style = Stroke(bandWidth),
                )
            }
            val outset = offset + width / 2f
            val radius = CornerRadius(baseCorner + outset)
            drawRoundRect(
                color,
                Offset(-outset, -outset),
                Size(size.width + 2 * outset, size.height + 2 * outset),
                radius,
                style = Stroke(width),
            )
        }
}
