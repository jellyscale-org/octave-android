package dev.octave.tv.home

import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.util.lerp
import dev.octave.tv.CONTENT_START
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.startRoom
import dev.octave.tv.title.stage.BrightestUnder
import dev.octave.tv.title.stage.EDGE_RATIO
import dev.octave.tv.title.stage.Need
import dev.octave.tv.title.stage.Rgb
import dev.octave.tv.title.stage.SAFE_STRENGTH
import dev.octave.tv.title.stage.STAGE_WIDTH
import dev.octave.tv.title.stage.ShadePatch
import dev.octave.tv.title.stage.ShadePatches
import dev.octave.tv.title.stage.SourceBox
import dev.octave.tv.title.stage.STRIP_ROWS
import dev.octave.tv.title.stage.ToneBounds
import dev.octave.tv.title.stage.WORDS_RATIO
import dev.octave.tv.title.stage.brighter
import dev.octave.tv.title.stage.leastStrength
import dev.octave.tv.ui.theme.BUTTON_LIFT
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import dev.octave.design.OctaveTokensTvDark as Tokens

// Canvas height of the TV stage.
internal const val HOME_STAGE_HEIGHT = 1080

// Fixed shade regions on the 1920 by 1080 canvas. They never resize when the words change, so new longer words stay
// readable during the 300 ms rest before the picture follows.
internal const val HOME_WORDS_LEFT = CONTENT_START
internal const val HOME_WORDS_RIGHT = CONTENT_START + HOME_TITLE_WIDTH // 980

// Fallback right edge for unit tests or callers without a TextMeasurer (matches the widest pre-130% buttons band).
internal const val HOME_BUTTONS_RIGHT_FALLBACK = 1360

// PlayButton horizontal chrome at default/sub-130% scale: start inset (10) + ring (76) + words gap (20) + end (36).
private const val PLAY_BUTTON_CHROME = 142
private const val PLAY_BUTTON_MIN_WIDTH = 300

// Longest standard Resume action and line templates used once per font scale (never per title) to bound the button
// shade edge. Includes trailing picture quality so the shade already holds that line when it ships.
private const val LONGEST_RESUME_ACTION = "Resume the unnumbered episode"
private const val LONGEST_RESUME_LINE = "Season 1, episode 4 · 38 min left, ends at 10:20 PM · 4K Dolby Vision"

// Designer's measured right edge of Details at 100% text for the longest Resume line with picture quality.
private const val DESIGN_BUTTONS_EDGE_100 = 1241

// Computes the right edge of Continue watching's buttons shade band on the 1920x1080 canvas for the current text size.
// Depends only on text size and font metrics, never on which title is focused.
internal fun computeButtonsShadeRight(measurer: TextMeasurer, density: Density): Int {
    val actionWidthPx = measurer.measure(LONGEST_RESUME_ACTION, OctaveType.resume).size.width
    val lineWidthPx = measurer.measure(LONGEST_RESUME_LINE, OctaveType.time).size.width
    val unitPx = with(density) { 1.tvDp.toPx() }
    val wordsCanvas = ceil(max(actionWidthPx, lineWidthPx) / unitPx).toInt()
    val playWidth = max(PLAY_BUTTON_MIN_WIDTH, PLAY_BUTTON_CHROME + wordsCanvas)
    val playLiftRoom = startRoom(liftedRingReach(playWidth.tvDp, BUTTON_LIFT))
    val roundSize = Tokens.sysSizeControl
    val gap = Tokens.sysSpaceGutter
    val detailsReach = liftedRingReach(roundSize.tvDp, BUTTON_LIFT)
    val measured = CONTENT_START + playLiftRoom + playWidth + 2 * (gap + roundSize) + detailsReach
    val right = max(measured, DESIGN_BUTTONS_EDGE_100 + detailsReach)
    return right.coerceIn(HOME_WORDS_RIGHT, STAGE_WIDTH)
}

// Continue watching / empty lead / failed Continue watching words box (buttons end at 622; captions reach ~656).
internal const val CW_SHADE_TITLE_TOP = 330
internal const val CW_SHADE_WORDS_MID = 498
internal const val CW_SHADE_WORDS_BOTTOM = 656
internal const val CW_SHADE_ROW_TOP = 656

// Poster row words box (heading starts at 508; facts end above 490).
internal const val POSTER_SHADE_TITLE_TOP = 260
internal const val POSTER_SHADE_WORDS_MID = 428
internal const val POSTER_SHADE_WORDS_BOTTOM = 490
internal const val POSTER_SHADE_ROW_TOP = 490

// Closed side menu icons column (x 20..92 plus ring reach).
internal const val RAIL_SHADE_RIGHT = 100
internal const val RAIL_SHADE_FADE_ACROSS = 200
internal const val WORDS_SHADE_FADE_ABOVE = 240
internal const val WORDS_SHADE_FADE_ACROSS = 320
internal const val ROW_SHADE_FADE_ABOVE = 140

// A dark picture can let all of its light through; 0.0 adds no unnecessary shadow.
private const val HOME_LEAST_STRENGTH = 0.0f

// Maximum entries in the float-only strength cache (never stores bitmaps).
private const val STRENGTH_CACHE_MAX_ENTRIES = 128

// Shade strengths for one Home backdrop picture, measured over the whole fixed places regardless of current words.
// Using one `words` strength and one `row` strength (each the stronger of Continue watching and poster zones) keeps
// shade strength steady during a row glide so nothing steps.
internal data class HomeShadeStrengths(
    val rail: Float,
    val words: Float,
    val row: Float,
) {
    companion object {
        val Safe = HomeShadeStrengths(
            rail = SAFE_STRENGTH,
            words = SAFE_STRENGTH,
            row = SAFE_STRENGTH,
        )
    }
}

// Float-only LRU cache of computed shade strengths, cleared automatically with [Pictures.forgetAll].
// Keyed by `buttonsRight` too so changing font scale never reuses a strength measured for a narrower buttons band.
internal object HomeStrengthCache {
    private val cache = LruCache<String, HomeShadeStrengths>(STRENGTH_CACHE_MAX_ENTRIES)

    init {
        Pictures.onForget(::forgetAll)
    }

    fun get(server: String, name: String, width: Int, height: Int, rtl: Boolean, buttonsRight: Int): HomeShadeStrengths? =
        cache.get(key(server, name, width, height, rtl, buttonsRight))

    fun put(
        server: String,
        name: String,
        width: Int,
        height: Int,
        rtl: Boolean,
        buttonsRight: Int,
        strengths: HomeShadeStrengths,
    ) {
        cache.put(key(server, name, width, height, rtl, buttonsRight), strengths)
    }

    fun forgetAll() {
        cache.evictAll()
    }

    private fun key(server: String, name: String, width: Int, height: Int, rtl: Boolean, buttonsRight: Int): String =
        "$server|$name|$width|$height|$rtl|$buttonsRight"
}

// One fixed canvas box and the contrast ratio required inside it.
internal data class FixedShadeBox(val rect: Rect, val ratio: Float)

// All fixed boxes measured on Home's 1920 by 1080 canvas, grouped by patch strength.
internal object HomeShadeBoxes {
    // Closed side menu: account disc (letters need 4.5:1), nav icons, and Settings icon.
    val rail = listOf(
        FixedShadeBox(Rect(16f, 52f, 100f, 140f), WORDS_RATIO),
        FixedShadeBox(Rect(16f, 316f, 100f, 668f), WORDS_RATIO),
        FixedShadeBox(Rect(16f, 940f, 100f, 1028f), WORDS_RATIO),
    )

    // Continue watching / empty lead / failed CW words: 860-wide title box (3:1) plus text-size-bounded buttons band (4.5:1).
    fun cwWords(buttonsRight: Int): List<FixedShadeBox> = listOf(
        FixedShadeBox(Rect(HOME_WORDS_LEFT.toFloat(), CW_SHADE_TITLE_TOP.toFloat(), HOME_WORDS_RIGHT.toFloat(), CW_SHADE_WORDS_MID.toFloat()), EDGE_RATIO),
        FixedShadeBox(Rect((HOME_WORDS_LEFT - 8).toFloat(), CW_SHADE_WORDS_MID.toFloat(), buttonsRight.toFloat(), CW_SHADE_WORDS_BOTTOM.toFloat()), WORDS_RATIO),
    )

    // Continue watching / empty lead / failed CW row (heading y 660, cards/error from y 732, next heading y 968).
    val cwRow = listOf(
        FixedShadeBox(Rect(96f, CW_SHADE_ROW_TOP.toFloat(), STAGE_WIDTH.toFloat(), HOME_STAGE_HEIGHT.toFloat()), WORDS_RATIO),
    )

    // Poster row words: full 860 width, tallest title (3:1) + facts line (4.5:1).
    val posterWords = listOf(
        FixedShadeBox(Rect(HOME_WORDS_LEFT.toFloat(), POSTER_SHADE_TITLE_TOP.toFloat(), HOME_WORDS_RIGHT.toFloat(), POSTER_SHADE_WORDS_MID.toFloat()), EDGE_RATIO),
        FixedShadeBox(Rect(HOME_WORDS_LEFT.toFloat(), POSTER_SHADE_WORDS_MID.toFloat(), HOME_WORDS_RIGHT.toFloat(), POSTER_SHADE_WORDS_BOTTOM.toFloat()), WORDS_RATIO),
    )

    // Poster row area (heading y 508, posters y 586..946, next heading y 990).
    val posterRow = listOf(
        FixedShadeBox(Rect(96f, POSTER_SHADE_ROW_TOP.toFloat(), STAGE_WIDTH.toFloat(), HOME_STAGE_HEIGHT.toFloat()), WORDS_RATIO),
    )

    fun all(buttonsRight: Int): List<FixedShadeBox> = rail + cwWords(buttonsRight) + cwRow + posterWords + posterRow
}

// Reads brightest pixels under every fixed Home shade box from the already-decoded bitmap, in row strips so no full
// copy of the bitmap is allocated.
internal fun computeHomeStrengths(
    bitmap: Bitmap,
    tones: ToneBounds,
    textPrimary: Color,
    textDisplay: Color,
    rtl: Boolean,
    focusRing: Color,
    buttonsRight: Int = HOME_BUTTONS_RIGHT_FALLBACK,
): HomeShadeStrengths {
    val width = bitmap.width
    val height = bitmap.height
    if (width <= 0 || height <= 0) return HomeShadeStrengths.Safe
    val readable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
        bitmap.copy(Bitmap.Config.ARGB_8888, false)
    } else {
        bitmap
    }
    try {
        val cwWordsBoxes = HomeShadeBoxes.cwWords(buttonsRight)
        val allBoxes = HomeShadeBoxes.rail + cwWordsBoxes + HomeShadeBoxes.cwRow + HomeShadeBoxes.posterWords + HomeShadeBoxes.posterRow
        val boxes = allBoxes.map { it.rect.toBitmapBox(width, height, rtl) }
        val brightest = readBrightestFromBitmap(readable, boxes)
        val primaryRgb = Rgb.of(textPrimary)
        val displayRgb = Rgb.of(textDisplay)
        val ringRgb = Rgb.of(focusRing)
        var offset = 0
        fun strengthFor(group: List<FixedShadeBox>, includeRing: Boolean): Float {
            val needs = buildList {
                group.forEachIndexed { idx, box ->
                    val raw = brightest.brightest(offset + idx) ?: tones.backdrop
                    val under = brighter(raw, tones.backdrop)
                    val fg = if (box.ratio == EDGE_RATIO) displayRgb else primaryRgb
                    add(Need(under, fg, box.ratio))
                    if (includeRing) add(Need(under, ringRgb, EDGE_RATIO))
                }
            }
            offset += group.size
            return leastStrength(needs, tones.scrim, HOME_LEAST_STRENGTH, SAFE_STRENGTH)
        }
        val rail = strengthFor(HomeShadeBoxes.rail, includeRing = true)
        val cwWords = strengthFor(cwWordsBoxes, includeRing = true)
        val cwRow = strengthFor(HomeShadeBoxes.cwRow, includeRing = true)
        val posterWords = strengthFor(HomeShadeBoxes.posterWords, includeRing = false)
        val posterRow = strengthFor(HomeShadeBoxes.posterRow, includeRing = true)
        return HomeShadeStrengths(
            rail = rail,
            words = max(cwWords, posterWords),
            row = max(cwRow, posterRow),
        )
    } finally {
        if (readable !== bitmap) readable.recycle()
    }
}

private fun Rect.toBitmapBox(bitmapWidth: Int, bitmapHeight: Int, rtl: Boolean): SourceBox {
    val scaleX = bitmapWidth / STAGE_WIDTH.toFloat()
    val scaleY = bitmapHeight / HOME_STAGE_HEIGHT.toFloat()
    val rawLeft = if (rtl) STAGE_WIDTH - right else left
    val rawRight = if (rtl) STAGE_WIDTH - left else right
    val l = floor(rawLeft * scaleX).toInt().coerceIn(0, bitmapWidth)
    val r = ceil(rawRight * scaleX).toInt().coerceIn(0, bitmapWidth)
    val t = floor(top * scaleY).toInt().coerceIn(0, bitmapHeight)
    val b = ceil(bottom * scaleY).toInt().coerceIn(0, bitmapHeight)
    return SourceBox(l, t, r, b)
}

internal fun readBrightestFromBitmap(bitmap: Bitmap, boxes: List<SourceBox>): BrightestUnder {
    val brightest = BrightestUnder(boxes)
    val around = brightest.around ?: return brightest
    val width = around.right - around.left
    val stripHeight = min(STRIP_ROWS, around.bottom - around.top)
    if (width <= 0 || stripHeight <= 0) return brightest
    val pixels = IntArray(width * stripHeight)
    for (top in around.top until around.bottom step STRIP_ROWS) {
        val rows = min(STRIP_ROWS, around.bottom - top)
        bitmap.getPixels(pixels, 0, width, around.left, top, width, rows)
        brightest.fold(pixels, around.left, top, width, rows)
    }
    return brightest
}

// Builds the fixed-place ShadePatches for one backdrop layer, smoothly interpolating between Continue watching (0f)
// and Poster row (1f) regions in the draw phase so regions never jump in a single frame on Down/Up.
internal fun homeShadePatches(
    strengths: HomeShadeStrengths,
    posterProgress: Float,
    buttonsRight: Int,
    unit: Float,
    railDrawn: Boolean = true,
): List<ShadePatch> {
    val t = posterProgress.coerceIn(0f, 1f)
    val patches = ArrayList<ShadePatch>(3)
    if (railDrawn) {
        patches.add(
            ShadePatch(
                top = 0f,
                right = RAIL_SHADE_RIGHT * unit,
                strength = strengths.rail,
                fadeAbove = 0f,
                fadeAcross = RAIL_SHADE_FADE_ACROSS * unit,
            ),
        )
    }
    val wordsTop = lerp(CW_SHADE_TITLE_TOP.toFloat(), POSTER_SHADE_TITLE_TOP.toFloat(), t) * unit
    val wordsRight = lerp(buttonsRight.toFloat(), HOME_WORDS_RIGHT.toFloat(), t) * unit
    val rowTop = lerp(CW_SHADE_ROW_TOP.toFloat(), POSTER_SHADE_ROW_TOP.toFloat(), t) * unit
    patches.add(
        ShadePatch(
            top = wordsTop,
            right = wordsRight,
            strength = strengths.words,
            fadeAbove = WORDS_SHADE_FADE_ABOVE * unit,
            fadeAcross = WORDS_SHADE_FADE_ACROSS * unit,
        ),
    )
    patches.add(
        ShadePatch(
            top = rowTop,
            right = STAGE_WIDTH * unit,
            strength = strengths.row,
            fadeAbove = ROW_SHADE_FADE_ABOVE * unit,
            fadeAcross = 0f,
        ),
    )
    return patches
}

// Draws Home's fixed-place soft shade patches inside one backdrop layer.
@Composable
internal fun HomeShade(
    strengths: HomeShadeStrengths,
    posterProgress: () -> Float,
    buttonsRight: Int,
    unit: Float,
) {
    ShadePatches { homeShadePatches(strengths, posterProgress(), buttonsRight, unit) }
}
