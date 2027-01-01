package dev.octave.tv.title

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.semantics
import dev.octave.design.TvDarkTokens
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.PICTURE_WAIT_BEFORE_CARD_MS
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.fetchPatiently
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.ui.theme.AmbientRow
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.ui.theme.TitleRowTheme
import dev.octave.tv.ui.theme.ambientRow
import dev.octave.tv.ui.theme.isHigherContrast
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.nameColour

// The title a screen shows: its name and its pictures.
internal data class TitleSubject(val name: String, val art: SampleArt)

// The color a title's page shows, and how far it has come in from the row it showed before, for a test to read.
internal data class ShownColor(val color: TitleColour, val share: Float)

internal val PageColor = SemanticsPropertyKey<ShownColor>("PageColor")
internal var SemanticsPropertyReceiver.pageColor by PageColor

// A screen whose subject is one title: the row it shows, and its color with how far in it has come.
internal data class ScreenRow(val row: AmbientRow, val shown: ShownColor)

// A screen whose subject is one title takes its title's color: the row's ground, raised and
// control tones in place of the neutral ones. The color comes from the poster, else the wide picture, else the name.
// It is taken where it is known as the screen opens; else it comes in when the picture has loaded, in one crossfade in
// linear light. A plate's color follows its plate, from the row it showed to the new one. With reduced motion it
// changes at once; with more contrast the row is neutral.
@Composable
internal fun screenRow(subject: TitleSubject?): ScreenRow {
    val color = subjectColor(subject)
    val tokens = OctaveTokens
    val neutral = remember(tokens) { ambientRow(tokens, TitleColour.Neutral) }
    val contrast = isHigherContrast()
    val target = if (contrast) neutral else ambientRow(tokens, color.value)
    val shown = remember { mutableStateOf(if (color.knownAtOpen) target else neutral) }
    val share = remember { Animatable(if (color.knownAtOpen) 1f else 0f) }
    val reduced = isReducedMotion()
    LaunchedEffect(target) {
        val from = shown.value
        if (from == target) return@LaunchedEffect
        if (reduced) {
            shown.value = target
            share.snapTo(1f)
            return@LaunchedEffect
        }
        val curve = tokens.sysMotionEasingStandard
        val easing = CubicBezierEasing(curve[0], curve[1], curve[2], curve[3])
        share.snapTo(0f)
        share.animateTo(1f, tween(tokens.sysMotionDurationCrossfade, easing = easing)) {
            shown.value = rowBetween(from, target, value)
        }
    }
    val reported = if (contrast) ShownColor(TitleColour.Neutral, 1f) else ShownColor(color.value, share.value)
    return ScreenRow(shown.value, reported)
}

// The wash from the screen's top to its ground at the screen's foot, on the row its subject gives.
@Composable
internal fun TitleColored(subject: TitleSubject?, content: @Composable () -> Unit) {
    val screen = screenRow(subject)
    TitleRowTheme(screen.row) {
        val colors = OctaveColors
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(colors.wash, colors.ground)))
                .semantics { pageColor = screen.shown },
        ) { content() }
    }
}

// Same ambient wash/theme driven directly by a known TitleColour (e.g., Home's settled backdrop controller, which
// resolves the color alongside the picture before crossfading so both change in lockstep).
@Composable
internal fun TitleColoredFor(color: TitleColour, content: @Composable () -> Unit) {
    val tokens = OctaveTokens
    val neutral = remember(tokens) { ambientRow(tokens, TitleColour.Neutral) }
    val contrast = isHigherContrast()
    val target = if (contrast) neutral else ambientRow(tokens, color)
    val shown = remember { mutableStateOf(target) }
    val share = remember { Animatable(1f) }
    val reduced = isReducedMotion()
    LaunchedEffect(target) {
        val from = shown.value
        if (from == target) return@LaunchedEffect
        if (reduced) {
            shown.value = target
            share.snapTo(1f)
            return@LaunchedEffect
        }
        val curve = tokens.sysMotionEasingStandard
        val easing = CubicBezierEasing(curve[0], curve[1], curve[2], curve[3])
        share.snapTo(0f)
        share.animateTo(1f, tween(tokens.sysMotionDurationCrossfade, easing = easing)) {
            shown.value = rowBetween(from, target, value)
        }
    }
    val reported = if (contrast) ShownColor(TitleColour.Neutral, 1f) else ShownColor(color, share.value)
    TitleRowTheme(shown.value) {
        val colors = OctaveColors
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(colors.wash, colors.ground)))
                .semantics { pageColor = reported },
        ) { content() }
    }
}

// Whether the color is known as the screen opens, and the color itself: the name's at once where there is no picture,
// else the picture's if it is kept; otherwise none yet, and the picture is read for it.
private class SubjectColor(val value: TitleColour, val knownAtOpen: Boolean)

@Composable
private fun subjectColor(subject: TitleSubject?): SubjectColor {
    val source = LocalPictureSource.current
    val picture = subject?.let { it.art.poster ?: it.art.wide }
    val opened = remember(subject) { subject?.let { openingColor(source, it.name, picture) } }
    var arrived by remember(subject) { mutableStateOf(opened) }
    LaunchedEffect(subject) {
        if (arrived != null || subject == null || picture == null) return@LaunchedEffect
        val fallbackName = nameColour(subject.name)
        val waitTimer = launch {
            delay(PICTURE_WAIT_BEFORE_CARD_MS)
            if (arrived == null) arrived = fallbackName
        }
        try {
            val loaded = KeptColours.load(source.server, picture) { name ->
                fetchPatiently(source, name) {
                    waitTimer.cancel()
                    if (arrived == null) arrived = fallbackName
                }
            }
            arrived = loaded ?: fallbackName
        } finally {
            waitTimer.cancel()
        }
    }
    return SubjectColor(arrived ?: TitleColour.Neutral, opened != null)
}

// Known as the screen opens: the name's at once where there is no picture, else the picture's if it is kept.
private fun openingColor(source: PictureSource, name: String, picture: String?): TitleColour? {
    if (picture == null) return nameColour(name)
    return KeptColours.kept(source.server, picture)
}

// The row moved `share` of the way from one to another, in linear light.
private fun rowBetween(from: AmbientRow, to: AmbientRow, share: Float): AmbientRow {
    fun mixed(role: (AmbientRow) -> Color) = mixLinear(role(from), role(to), share)
    return AmbientRow(
        ground = mixed { it.ground },
        wash = mixed { it.wash },
        control = mixed { it.control },
        raised = mixed { it.raised },
        scrim = mixed { it.scrim },
        stage = mixed { it.stage },
        band = mixed { it.band },
    )
}

private fun mixLinear(from: Color, to: Color, share: Float): Color {
    if (share >= 1f) return to
    if (share <= 0f) return from
    val start = from.convert(ColorSpaces.LinearSrgb)
    val end = to.convert(ColorSpaces.LinearSrgb)
    fun between(first: Float, second: Float) = first + (second - first) * share
    return Color(
        between(start.red, end.red),
        between(start.green, end.green),
        between(start.blue, end.blue),
        between(start.alpha, end.alpha),
        ColorSpaces.LinearSrgb,
    ).convert(ColorSpaces.Srgb)
}
