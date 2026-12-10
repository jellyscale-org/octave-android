package dev.octave.tv.title.stage

import androidx.compose.ui.graphics.Color
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

// The contrast of words, edges and focus rings over a picture, checked as WCAG checks text over a picture: against the
// brightest pixel under each, never an average. As the web's stage works it out.

// A color in sRGB, each channel 0 to 255.
internal data class Rgb(val red: Float, val green: Float, val blue: Float) {
    companion object {
        val BLACK = Rgb(0f, 0f, 0f)

        fun of(color: Color) = Rgb(color.red * CHANNEL, color.green * CHANNEL, color.blue * CHANNEL)

        // A pixel as Android gives it, ARGB.
        fun ofPixel(pixel: Int) = Rgb(
            ((pixel shr 16) and 0xff).toFloat(),
            ((pixel shr 8) and 0xff).toFloat(),
            (pixel and 0xff).toFloat(),
        )
    }
}

// A control's own see-through fill between its words and the scrim.
internal data class Fill(val color: Rgb, val share: Float)

// What one word, edge or ring needs from the scrim under it: the brightest color under it, the picture already faded
// onto the ground as the stage draws it; its own color; 4.5 for words and icons, 3 for edges and rings.
internal class Need(val under: Rgb, val color: Rgb, val ratio: Float, val fill: Fill? = null)

internal const val WORDS_RATIO = 4.5f
internal const val EDGE_RATIO = 3f

private const val CHANNEL = 255f

// 5% to spare, for re-encoding and a sharpening filter's overshoot.
private const val SPARE = 1.05f

private fun linear(value: Float): Double {
    val unit = value / CHANNEL.toDouble()
    if (unit <= 0.04045) return unit / 12.92
    return ((unit + 0.055) / 1.055).pow(2.4)
}

internal fun luminance(color: Rgb): Double =
    0.2126 * linear(color.red) + 0.7152 * linear(color.green) + 0.0722 * linear(color.blue)

// `top` laid over `under` at `share`, blended in sRGB as the screen draws it.
internal fun over(top: Rgb, under: Rgb, share: Float): Rgb {
    fun blend(upper: Float, lower: Float) = share * upper + (1 - share) * lower
    return Rgb(blend(top.red, under.red), blend(top.green, under.green), blend(top.blue, under.blue))
}

// Each channel at its brighter: at least as bright as either color, whatever the weights.
internal fun brighter(first: Rgb, second: Rgb): Rgb =
    Rgb(max(first.red, second.red), max(first.green, second.green), max(first.blue, second.blue))

// Light words on a dark scrim: what lies behind must stay darker than the word by the ratio, with the spare.
private fun holds(need: Need, ground: Rgb, strength: Float): Boolean {
    val scrimmed = over(ground, need.under, strength)
    val behind = need.fill?.let { over(it.color, scrimmed, it.share) } ?: scrimmed
    return luminance(need.color) + 0.05 >= need.ratio * SPARE * (luminance(behind) + 0.05)
}

// The least strength of the ground, to 0.01, at which every need holds; never under `least`, and `most` when even that
// would not do.
internal fun leastStrength(needs: List<Need>, ground: Rgb, least: Float, most: Float): Float {
    val first = (least * 100).roundToInt()
    val last = (most * 100).roundToInt()
    for (percent in first until last) {
        val strength = percent / 100f
        if (needs.all { holds(it, ground, strength) }) return strength
    }
    return most
}
