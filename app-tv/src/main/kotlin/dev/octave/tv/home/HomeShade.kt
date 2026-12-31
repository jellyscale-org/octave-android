package dev.octave.tv.home

import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import dev.octave.tv.CONTENT_START
import dev.octave.tv.pictures.Pictures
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
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

// Canvas height of the TV stage.
internal const val HOME_STAGE_HEIGHT = 1080

// Fixed shade regions on the 1920 by 1080 canvas. They never resize when the words change, so new longer words stay
// readable during the 300 ms rest before the picture follows.
internal const val HOME_WORDS_LEFT = CONTENT_START
internal const val HOME_WORDS_RIGHT = CONTENT_START + HOME_TITLE_WIDTH // 980

// Continue watching's buttons (Resume + Start over + Details, plus captions and ring reach) extend past 980 at 115%
// and 129% text with the longest Resume line. Keep a fixed right edge wide enough to protect all three buttons.
internal const val HOME_BUTTONS_RIGHT = 1360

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
internal object HomeStrengthCache {
    private val cache = LruCache<String, HomeShadeStrengths>(STRENGTH_CACHE_MAX_ENTRIES)

    init {
        Pictures.onForget(::forgetAll)
    }

    fun get(server: String, name: String, width: Int, height: Int, rtl: Boolean): HomeShadeStrengths? =
        cache.get(key(server, name, width, height, rtl))

    fun put(server: String, name: String, width: Int, height: Int, rtl: Boolean, strengths: HomeShadeStrengths) {
        cache.put(key(server, name, width, height, rtl), strengths)
    }

    fun forgetAll() {
        cache.evictAll()
    }

    private fun key(server: String, name: String, width: Int, height: Int, rtl: Boolean): String =
        "$server|$name|$width|$height|$rtl"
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

    // Continue watching / empty lead / failed CW words: 860-wide title box (3:1) plus wider buttons/captions band (4.5:1).
    val cwWords = listOf(
        FixedShadeBox(Rect(HOME_WORDS_LEFT.toFloat(), CW_SHADE_TITLE_TOP.toFloat(), HOME_WORDS_RIGHT.toFloat(), CW_SHADE_WORDS_MID.toFloat()), EDGE_RATIO),
        FixedShadeBox(Rect((HOME_WORDS_LEFT - 8).toFloat(), CW_SHADE_WORDS_MID.toFloat(), HOME_BUTTONS_RIGHT.toFloat(), CW_SHADE_WORDS_BOTTOM.toFloat()), WORDS_RATIO),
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

    val all: List<FixedShadeBox> = rail + cwWords + cwRow + posterWords + posterRow
}

// Reads brightest pixels under every fixed Home shade box from the already-decoded bitmap, in row strips so no full
// copy of the bitmap is allocated.
internal fun computeHomeStrengths(
    bitmap: Bitmap,
    tones: ToneBounds,
    textPrimary: Color,
    textDisplay: Color,
    rtl: Boolean,
    focusRing: Color = Color(0xFFF29AC0),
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
        val boxes = HomeShadeBoxes.all.map { it.rect.toBitmapBox(width, height, rtl) }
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
        val cwWords = strengthFor(HomeShadeBoxes.cwWords, includeRing = true)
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

// Builds the fixed-place ShadePatches for one backdrop layer.
internal fun homeShadePatches(
    strengths: HomeShadeStrengths,
    zone: HomeZone,
    unit: Float,
    railDrawn: Boolean = true,
): List<ShadePatch> {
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
    val wordsTop = (if (zone == HomeZone.Continue) CW_SHADE_TITLE_TOP else POSTER_SHADE_TITLE_TOP) * unit
    val wordsRight = (if (zone == HomeZone.Continue) HOME_BUTTONS_RIGHT else HOME_WORDS_RIGHT) * unit
    val rowTop = (if (zone == HomeZone.Continue) CW_SHADE_ROW_TOP else POSTER_SHADE_ROW_TOP) * unit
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
    zone: HomeZone,
    unit: Float,
) {
    ShadePatches { homeShadePatches(strengths, zone, unit) }
}
