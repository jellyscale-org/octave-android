package dev.octave.tv.title.stage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.octave.tv.home.Artwork
import dev.octave.tv.home.TypeCard
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.title.leaving
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.isHigherContrast
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.max
import dev.octave.design.OctaveTokensTvDark as Tokens

// A title page's stage on the 1920 by 1080 canvas, from the screen's top.
internal const val STAGE_WIDTH = 1920
internal const val STAGE_HEIGHT = 908

// The picture's own fade at its foot: whole to 163 px above it, 40% at 64 px above it, clear at the foot.
private const val FADE_WHOLE_ABOVE_FOOT = 163f
private const val FADE_LIGHT_ABOVE_FOOT = 64f
private const val FADE_LIGHT_ALPHA = 0.4f

// How tall a stage is, how far its picture fades in from its top, whether it fades out at its foot, and where a lone
// poster sits in it: a 2:3 place against the trailing safe edge, its foot on the stage's. In canvas pixels.
internal data class StageShape(
    val height: Int,
    val fadeIn: Int,
    val posterWidth: Int,
    val posterHeight: Int,
    val posterTop: Int,
    val fadeOut: Boolean = true,
)

// A stage's height and the fade in at its top, in pixels, and the pixels in a canvas pixel: what the picture's share
// under a mark is read from.
internal data class StageFades(val height: Float, val unit: Float, val fadeIn: Float, val fadeOut: Boolean = true)

// A title's page: from the screen's top, a lone poster from the top safe edge to the stage's foot.
internal val PAGE_STAGE = StageShape(STAGE_HEIGHT, fadeIn = 0, posterWidth = 569, posterHeight = 854, Tokens.sysSpaceInsetY)

// The scrim's corner: full strength to 24 px past the words across and up, then easing to clear over the larger of
// 320 px and 45% of its reach across, and of 240 px and half its height upward, two eased ramps multiplied so the
// corner rounds itself; it eases out over `l` at the stage's foot. As the web's stage draws it.
private const val PAST_WORDS = 24
private const val LEAST_FADE_ACROSS = 320
private const val LEAST_FADE_UP = 240
private const val FADE_ACROSS_SHARE = 0.45f
private const val FADE_UP_SHARE = 0.5f
private val RAMP = listOf(0f to 1f, 0.15f to 0.93f, 0.35f to 0.72f, 0.55f to 0.45f, 0.75f to 0.2f, 0.9f to 0.06f, 1f to 0f)

// What a title's stage shows: its wide picture under the scrim; only a poster, the poster whole beside the words with
// no scrim; neither, its type card under the scrim.
internal enum class StageForm { Wide, Poster, TypeCard }

internal fun stageForm(art: SampleArt, wideAbsent: Boolean): StageForm = when {
    art.wide != null && !wideAbsent -> StageForm.Wide
    art.poster != null -> StageForm.Poster
    else -> StageForm.TypeCard
}

// The stage behind a title's words. `words` is where the words are, in canvas pixels from the stage's top left; the
// scrim reaches past them: one soft corner from the bottom leading corner, as Home's lead draws it, or, on a title's
// `page`, one at the foot and one shaped to the words. `marks` are the words, icons, edges and rings laid over it, whose
// contrast sets the scrim's strength over a wide picture. `overPicture` is drawn over a wide picture or a type card; a
// lone poster, on the ground alone, stays whole over everything. A wide picture sent late fades in over what stood in
// its place. Decorative to a screen reader: the page's heading names the title.
@Composable
internal fun Stage(
    title: String,
    art: SampleArt,
    words: () -> Rect,
    marks: StageMarks,
    shape: StageShape = PAGE_STAGE,
    page: PageStand? = null,
    // Hears what the stage shows, which changes where its wide picture can't be had.
    onForm: (StageForm) -> Unit = {},
    // Hears how much of the wide picture shows, from 0 to 1, to be read as the page is drawn.
    onPictureShown: (() -> Float) -> Unit = {},
    overPicture: @Composable () -> Unit = {},
) {
    val wide = art.wide
    val load = if (wide == null) StageLoad.Failed else rememberWidePicture(wide, shape.height)
    val shown = load as? StageLoad.Shown
    val higherContrast = isHigherContrast()
    val shadeReady = page == null || higherContrast || page.cast || page.shade.strengths != null
    val arrival = rememberArrival(shown, page) { shadeReady }
    val held = arrival.step == ArrivalStep.Waiting
    val form = stageForm(art, wideAbsent = load is StageLoad.Failed || load is StageLoad.Later || held)
    SideEffect { onForm(form) }
    val picture = shown?.picture
    // Start reading the picture as soon as it is decoded (even while waiting to fade in) so its shade is ready on the
    // very first frame the picture appears instead of flashing at 0.94.
    val readable = picture?.source
    val overPoster = arrival.step == ArrivalStep.Fading && art.poster != null
    val overCard = arrival.step == ArrivalStep.Fading && art.poster == null
    val unit = with(LocalDensity.current) { 1.tvDp.toPx() }
    val fades = StageFades(shape.height * unit, unit, shape.fadeIn * unit, shape.fadeOut)
    if (page != null && picture != null) ReadPageShade(readable, words, marks, fades, page)
    // On a title page with no picture, the ground alone shows with no type card and no shade.
    val plainGround = page != null && form == StageForm.TypeCard
    val shaded = form != StageForm.Poster && !plainGround
    val waitForShade = page != null && !shadeReady && form == StageForm.Wide && !overPoster
    // A lone poster or plain ground has no scrim, so a picture that follows starts afresh.
    val drawn = remember(shaded) { DrawnScrim() }
    val pictureShows = picture != null && form == StageForm.Wide && !waitForShade
    val pictureShare = remember(arrival, pictureShows) { { if (pictureShows) arrival.share.value else 0f } }
    SideEffect { onPictureShown(pictureShare) }
    val behindWords = page?.takeIf { shaded && !waitForShade }?.let { rememberWordsScrim(words, marks, it, drawn) }
    val corner = when {
        page != null || form == StageForm.Poster -> null
        form == StageForm.Wide -> scrimStrength(readable, marks, fades)
        else -> SAFE_STRENGTH
    }
    Box(
        Modifier
            .size(STAGE_WIDTH.tvDp, shape.height.tvDp)
            .onGloballyPositioned { marks.stageAt(it.positionInRoot()) }
            .clearAndSetSemantics {
                val stacked = behindWords?.invoke()
                (stacked?.restStrength ?: corner)?.let { scrimStrength = it }
                stacked?.let { titleScrimStrength = it.titleStrength }
                stacked?.tabs?.let { tabsScrimStrength = it.strength }
                stacked?.episodes?.let { episodesScrimStrength = it.strength }
            },
    ) {
        if (page == null && (form == StageForm.TypeCard || overCard)) {
            Box(Modifier.graphicsLayer { alpha = if (overCard) 1f - arrival.share.value else 1f }.fades(shape)) {
                TypeCard(title, STAGE_WIDTH.tvDp, shape.height.tvDp, corner = 0.dp, wordless = true)
            }
        }
        // A lone poster or plain ground has no shade, so over either the picture and its shade come in together; on a
        // Home type card the shade is already there, so the picture comes in alone.
        val pictureBringsShade = overPoster || (overCard && page != null)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = when {
                        waitForShade -> 0f
                        pictureBringsShade -> arrival.share.value
                        else -> 1f
                    }
                },
        ) {
            if (form == StageForm.Wide) {
                picture?.let {
                    WidePicture(it, shape, Modifier.graphicsLayer { alpha = if (overCard && page == null) arrival.share.value else 1f })
                }
            }
            behindWords?.let { StackScrims(it, drawn) }
            corner?.let { Scrim(words(), it, shape.height) }
        }
        if (shaded) overPicture()
        if (form == StageForm.Poster || overPoster) {
            val fade = Modifier.graphicsLayer { alpha = if (overPoster) 1f - arrival.share.value else 1f }
            PosterPlace(title, art, shape, page?.let { fade.leaving(told = false, it.moved) } ?: fade)
        }
    }
}

// The scrim's strength on a stage, and on a title's page its strength behind the title, tabs past the words, and the
// episode row, for a test to read; the stage itself is silent to a screen reader.
internal val ScrimStrength = SemanticsPropertyKey<Float>("ScrimStrength")
private var SemanticsPropertyReceiver.scrimStrength by ScrimStrength
internal val TitleScrimStrength = SemanticsPropertyKey<Float>("TitleScrimStrength")
private var SemanticsPropertyReceiver.titleScrimStrength by TitleScrimStrength
internal val TabsScrimStrength = SemanticsPropertyKey<Float>("TabsScrimStrength")
private var SemanticsPropertyReceiver.tabsScrimStrength by TabsScrimStrength
internal val EpisodesScrimStrength = SemanticsPropertyKey<Float>("EpisodesScrimStrength")
private var SemanticsPropertyReceiver.episodesScrimStrength by EpisodesScrimStrength

@Composable
private fun rememberWidePicture(name: String, height: Int): StageLoad {
    val pixels = with(LocalDensity.current) { STAGE_WIDTH.tvDp.roundToPx() to height.tvDp.roundToPx() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return rememberStagePicture(name, pixels.first, pixels.second, rtl)
}

// The wide picture covering the stage.
@Composable
private fun WidePicture(picture: StagePicture, shape: StageShape, modifier: Modifier) {
    Image(
        remember(picture) { picture.bitmap.asImageBitmap() },
        contentDescription = null,
        modifier
            .fillMaxSize()
            .fades(shape),
        contentScale = ContentScale.FillBounds,
    )
}

// How much of the picture shows at `top` pixels from the stage's top, through its fades, as `fades` draws them.
// `unit` is the pixels in a canvas pixel; `fadeIn` is in pixels.
internal fun pictureShare(
    top: Float,
    height: Float,
    unit: Float = height / STAGE_HEIGHT,
    fadeIn: Float = 0f,
    fadeOut: Boolean = true,
): Float {
    val inShare = if (top < fadeIn) top / fadeIn else 1f
    return if (fadeOut) inShare * footShare(top, height, unit) else inShare
}

private fun footShare(top: Float, height: Float, unit: Float): Float {
    val whole = height - FADE_WHOLE_ABOVE_FOOT * unit
    val light = height - FADE_LIGHT_ABOVE_FOOT * unit
    if (top <= whole) return 1f
    if (top >= height) return 0f
    if (top <= light) return 1f - (top - whole) / (light - whole) * (1f - FADE_LIGHT_ALPHA)
    return FADE_LIGHT_ALPHA * (1f - (top - light) / (height - light))
}

// The stage's picture fades in from its top and out at its foot onto the page's ground.
private fun Modifier.fades(shape: StageShape): Modifier {
    if (shape.fadeIn <= 0 && !shape.fadeOut) return this
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(fadeBrush(shape), blendMode = BlendMode.DstIn)
        }
}

private fun fadeBrush(shape: StageShape): Brush {
    val height = shape.height.toFloat()
    val foot = if (shape.fadeOut) {
        listOf(
            (height - FADE_WHOLE_ABOVE_FOOT) / height to Color.Black,
            (height - FADE_LIGHT_ABOVE_FOOT) / height to Color.Black.copy(alpha = FADE_LIGHT_ALPHA),
            1f to Color.Transparent,
        )
    } else {
        listOf(1f to Color.Black)
    }
    val top = if (shape.fadeIn > 0) listOf(0f to Color.Transparent, shape.fadeIn / height to Color.Black) else listOf(0f to Color.Black)
    return Brush.verticalGradient(*(top + foot).toTypedArray())
}

@Composable
private fun PosterPlace(title: String, art: SampleArt, shape: StageShape, modifier: Modifier) {
    Box(
        modifier
            .fillMaxSize()
            .padding(top = shape.posterTop.tvDp, end = Tokens.sysSpaceInsetX.tvDp),
        contentAlignment = Alignment.TopEnd,
    ) {
        Artwork(
            title,
            art,
            wide = false,
            shape.posterWidth.tvDp,
            shape.posterHeight.tvDp,
            corner = OctaveCorners.small,
            typeCardWhenMissing = false,
        )
    }
}

// One soft corner of the title's ground from the bottom leading corner, under every word, ring and edge, at
// `strength`.
@Composable
private fun Scrim(words: Rect, strength: Float, height: Int) {
    val tone = OctaveColors.ground.copy(alpha = strength)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Canvas(
        Modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val unit = 1.tvDp.toPx()
        val across = (words.right + PAST_WORDS) * unit
        val up = (height - words.top + PAST_WORDS) * unit
        val mirror = if (rtl) -1f else 1f
        scale(scaleX = mirror, scaleY = 1f) { drawCorner(tone, across, up, unit) }
    }
}

private fun DrawScope.drawCorner(tone: Color, across: Float, up: Float, unit: Float) {
    val fadeAcross = max(LEAST_FADE_ACROSS * unit, across * FADE_ACROSS_SHARE)
    val fadeUp = max(LEAST_FADE_UP * unit, up * FADE_UP_SHARE)
    val toneStops = RAMP.map { (at, strength) -> at to tone.copy(alpha = tone.alpha * strength) }.toTypedArray()
    drawRect(Brush.horizontalGradient(*toneStops, startX = across, endX = across + fadeAcross))
    val upStops = RAMP.map { (at, strength) -> at to Color.Black.copy(alpha = strength) }.toTypedArray()
    val top = size.height - up
    drawRect(Brush.verticalGradient(*upStops, startY = top, endY = top - fadeUp), blendMode = BlendMode.DstIn)
    val foot = Tokens.sysSpaceL * unit
    drawRect(
        Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - foot, endY = size.height),
        blendMode = BlendMode.DstIn,
    )
}
