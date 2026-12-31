package dev.octave.tv.title.stage

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import dev.octave.design.TvDarkTokens
import dev.octave.tv.ui.theme.AmbientRow
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.ui.theme.ambientRow
import dev.octave.tv.ui.theme.isHigherContrast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext

// The scrim's strength rule from the approved title design: it keeps 94% when it can't do better, which
// holds over a white picture; never lighter than 40%, so every title keeps the stage's look; and the picture's pixels
// are read within 2 s or the scrim stays at 94%.
internal const val SAFE_STRENGTH = 0.94f
private const val LEAST_STRENGTH = 0.40f
internal const val READ_LIMIT_NANOS = 2_000_000_000L

private const val HUE_BINS = 24

// The brightest any title's tones can be, each channel at its brightest over every ambient row: the scrim's ground;
// the page behind the picture's faded foot, ground or wash; and a control's fill, control or raised. So the scrim
// holds whatever the title's color turns out to be.
internal class ToneBounds(val scrim: Rgb, val backdrop: Rgb, val control: Rgb)

internal fun toneBounds(tokens: TvDarkTokens): ToneBounds {
    val hues = (0 until HUE_BINS).map { ambientRow(tokens, TitleColour.Hue(it)) }
    val rows = hues + ambientRow(tokens, TitleColour.Neutral)
    fun brightest(tones: (AmbientRow) -> List<Color>): Rgb =
        rows.flatMap(tones).map(Rgb::of).fold(Rgb.BLACK, ::brighter)
    return ToneBounds(
        scrim = brightest { listOf(it.ground) },
        backdrop = brightest { listOf(it.ground, it.wash) },
        control = brightest { listOf(it.control, it.raised) },
    )
}

// The least strength the picture under the marks allows, reading its source at its own pixels; 94% where it can't be
// read before `deadline` (System.nanoTime). `fades` are the drawn stage's, for the picture's share under each mark.
internal suspend fun strengthFor(
    source: StageSource,
    marks: List<Mark>,
    tones: ToneBounds,
    fades: StageFades,
    deadline: Long,
): Float = strengthsFor(source, listOf(marks), tones, fades, deadline).single()

// The same for each group of marks, from one read of the picture; 94% for a group with none.
internal suspend fun strengthsFor(
    source: StageSource,
    groups: List<List<Mark>>,
    tones: ToneBounds,
    fades: StageFades,
    deadline: Long,
): List<Float> {
    val marks = groups.flatten()
    val boxes = marks.map { source.under(it.box) }
    val brightest = source.bytes()?.let { readBrightest(it, boxes, deadline) } ?: return groups.map { SAFE_STRENGTH }
    val needs = marks.mapIndexed { index, mark ->
        val share = pictureShare(mark.box.top, fades.height, fades.unit, fades.fadeIn, fades.fadeOut)
        // The picture fades onto the page's tone at the stage's foot; with none of it under the mark, the tone alone.
        val under = brightest.brightest(index)?.let { brighter(over(it, tones.backdrop, share), tones.backdrop) }
        // A see-through fill takes the title's control tone once its color arrives: taken at its brightest.
        val fill = mark.fill?.let { it.copy(color = brighter(it.color, tones.control)) }
        Need(under ?: tones.backdrop, mark.color, mark.ratio, fill)
    }
    val starts = groups.runningFold(0) { start, group -> start + group.size }
    return groups.mapIndexed { index, group ->
        if (group.isEmpty()) return@mapIndexed SAFE_STRENGTH
        leastStrength(needs.subList(starts[index], starts[index + 1]), tones.scrim, LEAST_STRENGTH, SAFE_STRENGTH)
    }
}

// The scrim's strength over Home's wide picture: 94% until the picture is read, then eased down to what the marks need.
// When the marks move, it rises to 94% at once and is read again once they have held still for `duration.dwell`.
// With more contrast, and while there is nothing to read, it stays at 94%. With reduced motion it jumps.
@Composable
internal fun scrimStrength(
    source: StageSource?,
    marks: StageMarks,
    fades: StageFades,
): Float {
    val strength = remember { Animatable(SAFE_STRENGTH) }
    val tokens = OctaveTokens
    val tones = remember(tokens) { toneBounds(tokens) }
    val higherContrast = isHigherContrast()
    LaunchedEffect(source, higherContrast, tokens, fades) {
        strength.snapTo(SAFE_STRENGTH)
        if (source == null || higherContrast) return@LaunchedEffect
        snapshotFlow { marks.onStage() }
            .distinctUntilChanged()
            .collectLatest { placed ->
                strength.snapTo(SAFE_STRENGTH)
                if (placed.isEmpty()) return@collectLatest
                delay(tokens.sysMotionDurationDwell.toLong())
                val deadline = System.nanoTime() + READ_LIMIT_NANOS
                val target = withContext(Dispatchers.Default) {
                    strengthFor(source, placed, tones, fades, deadline)
                }
                strength.animateTo(target, tween(tokens.sysMotionDurationCrossfade, easing = standardEasing(tokens)))
            }
    }
    return strength.value
}

internal fun standardEasing(tokens: TvDarkTokens): CubicBezierEasing {
    val curve = tokens.sysMotionEasingStandard
    return CubicBezierEasing(curve[0], curve[1], curve[2], curve[3])
}
