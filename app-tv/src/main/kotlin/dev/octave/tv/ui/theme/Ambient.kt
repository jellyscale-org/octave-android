package dev.octave.tv.ui.theme

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorSpace
import android.os.Build
import kotlin.math.atan2
import kotlin.math.hypot

// A title's colour: one of 24 bins of 15° of hue, or neutral. Every client works it out alike
// (spec/cases/README.md, "A title's colour"), from a 24 by 36 decode of the title's poster.
sealed interface TitleColour {
    data class Hue(val bin: Int) : TitleColour {
        init {
            require(bin in 0 until BIN_COUNT) { "a hue bin is from 0 to 23, not $bin" }
        }
    }

    data object Neutral : TitleColour
}

const val COLOUR_WIDTH = 24
const val COLOUR_HEIGHT = 36

private const val BIN_DEGREES = 15
private const val BIN_COUNT = 24
private const val NEUTRAL_AT_MOST = 69
private const val LEAST_CHROMA = 0.04
private const val MOST_CHROMA = 0.2
private const val LEAST_LIGHTNESS = 0.12
private const val MOST_LIGHTNESS = 0.95

// Pixels as Android gives them, ARGB, row by row. Greys, black, white and lettering say nothing about the title, so
// only colourful pixels count, each by its chroma up to 0.2. The rule reads no alpha: a see-through pixel counts by its
// colour, as a browser's canvas gives it, and a wholly see-through one is usually black, so it is skipped.
fun ambientColour(pixels: IntArray): TitleColour {
    val totals = DoubleArray(BIN_COUNT)
    var counted = 0
    for (pixel in pixels) {
        val lab = toOklab(channel(pixel, 16), channel(pixel, 8), channel(pixel, 0))
        val chroma = hypot(lab[1], lab[2])
        if (chroma < LEAST_CHROMA || lab[0] < LEAST_LIGHTNESS || lab[0] > MOST_LIGHTNESS) continue
        val bin = (hueDegrees(lab[1], lab[2]) / BIN_DEGREES).toInt() % BIN_COUNT
        totals[bin] += chroma.coerceAtMost(MOST_CHROMA)
        counted += 1
    }
    if (counted <= NEUTRAL_AT_MOST) return TitleColour.Neutral
    // The first of equal totals wins, so a tie goes to the lower bin.
    val largest = totals.max()
    return TitleColour.Hue(totals.indexOfFirst { it == largest })
}

// A title with no picture at all takes its colour from its name.
fun nameColour(name: String): TitleColour.Hue = TitleColour.Hue(titleHue(name) / BIN_DEGREES)

// A picture already decoded, at any size, stretched to 24 by 36 as every client reads it.
fun colourOf(picture: Bitmap): TitleColour {
    val small = Bitmap.createScaledBitmap(picture, COLOUR_WIDTH, COLOUR_HEIGHT, true)
    val pixels = IntArray(COLOUR_WIDTH * COLOUR_HEIGHT)
    small.getPixels(pixels, 0, COLOUR_WIDTH, 0, 0, COLOUR_WIDTH, COLOUR_HEIGHT)
    if (small !== picture) small.recycle()
    return ambientColour(pixels)
}

// A poster's bytes, halved while still larger than 24 by 36, in sRGB. Null for anything that isn't a picture. Run it
// off the main thread.
fun decodeColour(bytes: ByteArray): TitleColour? {
    val stored = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, stored)
    if (stored.outWidth <= 0 || stored.outHeight <= 0) return null
    val options = BitmapFactory.Options().apply { inSampleSize = sampleSize(stored.outWidth, stored.outHeight) }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        options.inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
    }
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
    val colour = colourOf(decoded)
    decoded.recycle()
    return colour
}

private fun channel(pixel: Int, shift: Int): Double = ((pixel shr shift) and 0xff) / 255.0

private fun hueDegrees(axisA: Double, axisB: Double): Double = (Math.toDegrees(atan2(axisB, axisA)) + 360) % 360

private fun sampleSize(width: Int, height: Int): Int {
    var size = 1
    while (width / (size * 2) >= COLOUR_WIDTH && height / (size * 2) >= COLOUR_HEIGHT) {
        size *= 2
    }
    return size
}
