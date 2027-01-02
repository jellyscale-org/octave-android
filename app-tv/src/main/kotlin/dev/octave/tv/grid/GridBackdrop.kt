package dev.octave.tv.grid

import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import dev.octave.tv.CONTENT_START
import dev.octave.tv.home.HOME_BACKDROP_REST_MS
import dev.octave.tv.home.HOME_STAGE_HEIGHT
import dev.octave.tv.home.HOME_WORDS_RIGHT
import dev.octave.tv.home.HomeBackdropController
import dev.octave.tv.home.HomeBackdropFrame
import dev.octave.tv.home.HomeShadeStrengths
import dev.octave.tv.home.HomeStrengthCache
import dev.octave.tv.home.HomeZone
import dev.octave.tv.home.LocalHeldDirectionKeys
import dev.octave.tv.home.RAIL_SHADE_FADE_ACROSS
import dev.octave.tv.home.RAIL_SHADE_RIGHT
import dev.octave.tv.home.ROW_SHADE_FADE_ABOVE
import dev.octave.tv.home.WORDS_SHADE_FADE_ABOVE
import dev.octave.tv.home.WORDS_SHADE_FADE_ACROSS
import dev.octave.tv.home.prepareBackdropFrame
import dev.octave.tv.home.readBrightestFromBitmap
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.title.stage.EDGE_RATIO
import dev.octave.tv.title.stage.Need
import dev.octave.tv.title.stage.Rgb
import dev.octave.tv.title.stage.SAFE_STRENGTH
import dev.octave.tv.title.stage.STAGE_WIDTH
import dev.octave.tv.title.stage.ShadePatch
import dev.octave.tv.title.stage.ShadePatches
import dev.octave.tv.title.stage.SourceBox
import dev.octave.tv.title.stage.StagePictures
import dev.octave.tv.title.stage.ToneBounds
import dev.octave.tv.title.stage.WORDS_RATIO
import dev.octave.tv.title.stage.brighter
import dev.octave.tv.title.stage.leastStrength
import dev.octave.tv.title.stage.toneBounds
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.ui.theme.isHigherContrast
import dev.octave.tv.ui.theme.nameColour
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.floor

// Fixed canvas positions on Films and Shows (1920 by 1080).
internal const val GRID_FULL_COLUMNS = 6
internal const val GRID_FULL_POSTERS_TOP = 640
internal const val GRID_FULL_WORDS_FOOT = 596
internal const val GRID_FULL_POSTER_WIDTH = 240
internal const val GRID_FULL_POSTER_HEIGHT = 360
internal const val GRID_FULL_POSTER_GAP = 24

// Fixed shade regions for Films and Shows.
private const val GRID_WORDS_SHADE_TOP = 360
private const val GRID_ROW_SHADE_TOP = 590
private const val GRID_LETTERS_SHADE_LEFT = 1756f
private const val GRID_LETTERS_SHADE_WIDTH = 340
private const val GRID_FILTERS_SHADE_BOTTOM = 132f
private const val GRID_FILTERS_SHADE_RIGHT = 1000f
private const val GRID_LEAST_STRENGTH = 0.0f
private const val GRID_CACHE_MAX_ENTRIES = 128

// Float-only strengths for Films and Shows' right-edge letters and top-left filter pill shades.
internal data class GridStripStrengths(val letters: Float, val filters: Float) {
    companion object {
        val Safe = GridStripStrengths(SAFE_STRENGTH, SAFE_STRENGTH)
    }
}

// Float-only LRU cleared automatically with Pictures.forgetAll(), never holding bitmaps.
internal object GridStripStrengthCache {
    private val cache = LruCache<String, GridStripStrengths>(GRID_CACHE_MAX_ENTRIES)

    init {
        Pictures.onForget(::forgetAll)
    }

    fun get(server: String, name: String, width: Int, height: Int, rtl: Boolean): GridStripStrengths? =
        cache.get(key(server, name, width, height, rtl))

    fun put(server: String, name: String, width: Int, height: Int, rtl: Boolean, strengths: GridStripStrengths) {
        cache.put(key(server, name, width, height, rtl), strengths)
    }

    fun forgetAll() {
        cache.evictAll()
    }

    private fun key(server: String, name: String, width: Int, height: Int, rtl: Boolean): String =
        "$server|$name|$width|$height|$rtl"
}

// Measures letters and filter pill strengths off the UI thread and caches them before the picture shows.
internal suspend fun cacheGridStripStrengths(
    server: String,
    frame: HomeBackdropFrame,
    width: Int,
    height: Int,
    rtl: Boolean,
    higherContrast: Boolean,
    tones: ToneBounds,
    textPrimary: Color,
    focusRing: Color,
) {
    val name = frame.card?.art?.wide ?: return
    val picture = frame.picture ?: return
    if (higherContrast) {
        GridStripStrengthCache.put(server, name, width, height, rtl, GridStripStrengths.Safe)
        return
    }
    if (GridStripStrengthCache.get(server, name, width, height, rtl) != null) return
    val strengths = withContext(Dispatchers.Default) {
        val letters = computeGridStripStrength(
            picture.bitmap,
            Rect(GRID_LETTERS_SHADE_LEFT, 54f, 1836f, 1026f),
            tones,
            textPrimary,
            focusRing,
            rtl,
        )
        val filters = computeGridStripStrength(
            picture.bitmap,
            Rect(CONTENT_START.toFloat(), 40f, GRID_FILTERS_SHADE_RIGHT, GRID_FILTERS_SHADE_BOTTOM),
            tones,
            textPrimary,
            focusRing,
            rtl,
        )
        GridStripStrengths(letters = letters, filters = filters)
    }
    GridStripStrengthCache.put(server, name, width, height, rtl, strengths)
}

// Returns outgoing layer alpha during crossfade: stays full under an incoming picture so every mix stays readable,
// and fades smoothly to zero over the title's ground when moving to a title without a wide picture.
internal fun gridOutgoingAlpha(hasIncomingPicture: Boolean, progress: Float): Float =
    if (hasIncomingPicture) 1f else (1f - progress).coerceIn(0f, 1f)

internal fun gridTitleToCard(title: SampleTitle): SampleCard {
    val kind = when (title) {
        is SampleTitle.Film -> SampleKind.Film(title.year)
        is SampleTitle.Show -> SampleKind.Show(title.seasons, title.year)
    }
    return SampleCard(
        title = title.title,
        kind = kind,
        note = null,
        art = SampleArt(poster = title.poster, wide = title.wide),
        id = title.id,
    )
}

@Composable
internal fun rememberGridBackdrop(
    grid: GridState,
    largeText: Boolean,
    reducedMotion: Boolean,
): HomeBackdropController {
    val heldKeys = LocalHeldDirectionKeys.current
    val source = LocalPictureSource.current
    val tokens = OctaveTokens
    val tones = remember(tokens) { toneBounds(tokens) }
    val higherContrast = isHigherContrast()
    val density = LocalDensity.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val fadeScope = rememberCoroutineScope()
    val size = remember(density) {
        with(density) { STAGE_WIDTH.tvDp.roundToPx() to HOME_STAGE_HEIGHT.tvDp.roundToPx() }
    }
    val textPrimary = OctaveColors.textPrimary
    val textDisplay = OctaveColors.textDisplay
    val focusRingColor = OctaveColors.focusRing
    val initialCard = remember(grid) { grid.shown.getOrNull(grid.place)?.let(::gridTitleToCard) }
    val buttonsRight = HOME_WORDS_RIGHT
    val controller = remember(source.server, grid) {
        val pic = initialCard?.art?.let { it.poster ?: it.wide }
        val knownColor = initialCard?.let {
            if (pic == null) nameColour(it.title) else KeptColours.kept(source.server, pic)
        } ?: TitleColour.Neutral
        val wideName = if (!largeText) initialCard?.art?.wide else null
        val cachedPicture = wideName?.let { StagePictures.cached(source.server, it, size.first, size.second, rtl) }
        val cachedStrengths = if (higherContrast) {
            HomeShadeStrengths.Safe
        } else {
            wideName?.let { HomeStrengthCache.get(source.server, it, size.first, size.second, rtl, buttonsRight) }
                ?: HomeShadeStrengths.Safe
        }
        val hasCachedStrengths = higherContrast || (
            wideName != null &&
                HomeStrengthCache.get(source.server, wideName, size.first, size.second, rtl, buttonsRight) != null &&
                GridStripStrengthCache.get(source.server, wideName, size.first, size.second, rtl) != null
            )
        val initialComplete = initialCard == null || largeText || wideName == null || (cachedPicture != null && hasCachedStrengths)
        HomeBackdropController(
            fadeScope,
            initialCard,
            HomeZone.Poster,
            knownColor,
            cachedPicture,
            cachedStrengths,
            initialLonePoster = false,
            initialComplete = initialComplete,
        )
    }

    val openingNeedsLoad = remember(source.server, grid) {
        val wideName = if (!largeText) initialCard?.art?.wide else null
        booleanArrayOf(
            initialCard != null &&
                !largeText &&
                wideName != null &&
                (controller.shown.picture == null || (!higherContrast && (
                    HomeStrengthCache.get(source.server, wideName, size.first, size.second, rtl, buttonsRight) == null ||
                        GridStripStrengthCache.get(source.server, wideName, size.first, size.second, rtl) == null
                    ))),
        )
    }

    val currentReduced by rememberUpdatedState(reducedMotion)
    val currentLarge by rememberUpdatedState(largeText)
    val currentContrast by rememberUpdatedState(higherContrast)
    LaunchedEffect(grid, source.server, size, rtl) {
        snapshotFlow {
            grid.shown.getOrNull(grid.place)?.let(::gridTitleToCard) to
                (heldKeys.isHeld || grid.letterHold.blocksBackdrop)
        }
            .distinctUntilChanged()
            .collect { (card, held) ->
                val isOpening = openingNeedsLoad[0]
                if (isOpening) openingNeedsLoad[0] = false
                controller.scheduleScopedTransition(
                    target = card,
                    zone = HomeZone.Poster,
                    isKeyHeld = held,
                    reducedMotion = currentReduced,
                    crossfadeMs = tokens.sysMotionDurationCrossfade,
                    restMs = if (isOpening) 0L else HOME_BACKDROP_REST_MS,
                    forceReload = isOpening,
                    prepare = { workScope, nextCard, _ ->
                        val prepared = prepareBackdropFrame(
                            nextCard,
                            HomeZone.Poster,
                            source,
                            size.first,
                            size.second,
                            rtl,
                            currentLarge,
                            currentContrast,
                            tones,
                            textPrimary,
                            textDisplay,
                            focusRingColor,
                            buttonsRight,
                            workScope = workScope,
                        )
                        cacheGridStripStrengths(
                            source.server,
                            prepared.frame,
                            size.first,
                            size.second,
                            rtl,
                            currentContrast,
                            tones,
                            textPrimary,
                            focusRingColor,
                        )
                        val pendingRetry = prepared.retryLater
                        if (pendingRetry == null) {
                            prepared
                        } else {
                            prepared.copy(
                                retryLater = {
                                    pendingRetry()?.also { arrived ->
                                        cacheGridStripStrengths(
                                            source.server,
                                            arrived,
                                            size.first,
                                            size.second,
                                            rtl,
                                            currentContrast,
                                            tones,
                                            textPrimary,
                                            focusRingColor,
                                        )
                                    }
                                },
                            )
                        }
                    },
                    onSettled = {},
                )
            }
    }

    LaunchedEffect(controller, largeText) {
        snapshotFlow { !largeText && controller.shown.picture != null }
            .distinctUntilChanged()
            .collect { grid.showsPicture = it }
    }

    DisposableEffect(heldKeys) {
        onDispose { heldKeys.clear() }
    }
    return controller
}

@Composable
internal fun GridBackdrop(controller: HomeBackdropController, largeText: Boolean) {
    if (largeText) return
    val density = LocalDensity.current
    val unit = with(density) { 1.tvDp.toPx() }
    val ground = OctaveColors.ground
    val higherContrast = isHigherContrast()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val prev = controller.previous
    val shown = controller.shown
    val fading = prev != null && controller.crossfade.value < 1f
    val server = LocalPictureSource.current.server
    val size = remember(density) {
        with(density) { STAGE_WIDTH.tvDp.roundToPx() to HOME_STAGE_HEIGHT.tvDp.roundToPx() }
    }
    val hasIncomingPicture = shown.picture != null

    Box(Modifier.fillMaxSize()) {
        if (fading) {
            GridBackdropLayer(
                frame = prev,
                alpha = { gridOutgoingAlpha(hasIncomingPicture, controller.crossfade.value) },
                useOffscreen = !hasIncomingPicture,
                unit = unit,
                ground = ground,
                server = server,
                width = size.first,
                height = size.second,
                rtl = rtl,
                higherContrast = higherContrast,
            )
        }
        GridBackdropLayer(
            frame = shown,
            alpha = { if (fading) controller.crossfade.value else 1f },
            useOffscreen = fading,
            unit = unit,
            ground = ground,
            server = server,
            width = size.first,
            height = size.second,
            rtl = rtl,
            higherContrast = higherContrast,
        )
    }
}

@Composable
private fun GridBackdropLayer(
    frame: HomeBackdropFrame,
    alpha: () -> Float,
    useOffscreen: Boolean,
    unit: Float,
    ground: Color,
    server: String,
    width: Int,
    height: Int,
    rtl: Boolean,
    higherContrast: Boolean,
) {
    val picture = frame.picture ?: return
    val bitmap = remember(picture) { picture.bitmap.asImageBitmap() }
    val wideName = frame.card?.art?.wide
    val stripStrengths = if (higherContrast || wideName == null) {
        GridStripStrengths.Safe
    } else {
        GridStripStrengthCache.get(server, wideName, width, height, rtl) ?: GridStripStrengths.Safe
    }
    val lettersStrength = stripStrengths.letters
    val filtersStrength = stripStrengths.filters
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                this.alpha = alpha()
                compositingStrategy = if (useOffscreen) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            },
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.FillBounds,
        )
        ShadePatches {
            listOf(
                ShadePatch(0f, RAIL_SHADE_RIGHT * unit, frame.strengths.rail, 0f, RAIL_SHADE_FADE_ACROSS * unit),
                ShadePatch(GRID_WORDS_SHADE_TOP * unit, HOME_WORDS_RIGHT * unit, frame.strengths.words, WORDS_SHADE_FADE_ABOVE * unit, WORDS_SHADE_FADE_ACROSS * unit),
                ShadePatch(GRID_ROW_SHADE_TOP * unit, STAGE_WIDTH * unit, frame.strengths.row, ROW_SHADE_FADE_ABOVE * unit, 0f),
            )
        }
        // Soft top-left patch behind the filled filter/sort pill(s).
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to ground.copy(alpha = filtersStrength * 0.85f),
                        0.16f to ground.copy(alpha = 0f),
                    ),
                ),
        )
        // Soft right-edge shade behind the letters column.
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(GRID_LETTERS_SHADE_WIDTH.tvDp)
                .background(
                    Brush.horizontalGradient(
                        0f to ground.copy(alpha = 0f),
                        0.5f to ground.copy(alpha = lettersStrength),
                        1f to ground.copy(alpha = lettersStrength),
                    ),
                ),
        )
    }
}

internal fun computeGridStripStrength(
    bitmap: Bitmap,
    rect: Rect,
    tones: ToneBounds,
    textPrimary: Color,
    focusRing: Color,
    rtl: Boolean,
): Float {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return SAFE_STRENGTH
    val readable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
        bitmap.copy(Bitmap.Config.ARGB_8888, false)
    } else {
        bitmap
    }
    try {
        val scaleX = width / STAGE_WIDTH.toFloat()
        val scaleY = height / HOME_STAGE_HEIGHT.toFloat()
        val rawLeft = if (rtl) STAGE_WIDTH - rect.right else rect.left
        val rawRight = if (rtl) STAGE_WIDTH - rect.left else rect.right
        val box = SourceBox(
            floor(rawLeft * scaleX).toInt().coerceIn(0, width),
            floor(rect.top * scaleY).toInt().coerceIn(0, height),
            ceil(rawRight * scaleX).toInt().coerceIn(0, width),
            ceil(rect.bottom * scaleY).toInt().coerceIn(0, height),
        )
        val brightest = readBrightestFromBitmap(readable, listOf(box))
        val raw = brightest.brightest(0) ?: tones.backdrop
        val under = brighter(raw, tones.backdrop)
        val needs = listOf(
            Need(under, Rgb.of(textPrimary), WORDS_RATIO),
            Need(under, Rgb.of(focusRing), EDGE_RATIO),
        )
        return leastStrength(needs, tones.scrim, GRID_LEAST_STRENGTH, SAFE_STRENGTH)
    } finally {
        if (readable !== bitmap) readable.recycle()
    }
}
