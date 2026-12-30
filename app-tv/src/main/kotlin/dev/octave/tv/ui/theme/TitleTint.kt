package dev.octave.tv.ui.theme

import androidx.compose.ui.graphics.Color
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

// The same title always gets the same hue, on every client, so a row of type cards never looks broken.
// Worked out as the web's type card does: over the title's code points.
internal fun titleHue(title: String): Int {
    var hash = 0
    var index = 0
    while (index < title.length) {
        val point = title.codePointAt(index)
        hash = (hash * 31 + point) % 360
        index += Character.charCount(point)
    }
    return hash
}

// The colour with its OKLCH lightness and chroma kept and its hue replaced, as CSS's `oklch(from colour l c hue)`.
internal fun Color.withHue(degrees: Int): Color {
    val lab = toOklab(red.toDouble(), green.toDouble(), blue.toDouble())
    val chroma = hypot(lab[1], lab[2])
    val radians = Math.toRadians(degrees.toDouble())
    val rgb = fromOklab(lab[0], chroma * cos(radians), chroma * sin(radians))
    return Color(rgb[0].toFloat(), rgb[1].toFloat(), rgb[2].toFloat(), alpha)
}

private fun toLinear(channel: Double): Double {
    if (channel <= 0.04045) return channel / 12.92
    return ((channel + 0.055) / 1.055).pow(2.4)
}

private fun toGamma(channel: Double): Double {
    val value = channel.coerceIn(0.0, 1.0)
    if (value <= 0.0031308) return value * 12.92
    return 1.055 * value.pow(1 / 2.4) - 0.055
}

// Björn Ottosson's OKLab, from sRGB channels from 0 to 1, as lightness and the a and b axes.
internal fun toOklab(red: Double, green: Double, blue: Double): DoubleArray {
    val linearRed = toLinear(red)
    val linearGreen = toLinear(green)
    val linearBlue = toLinear(blue)
    val long = cbrt(0.4122214708 * linearRed + 0.5363325363 * linearGreen + 0.0514459929 * linearBlue)
    val medium = cbrt(0.2119034982 * linearRed + 0.6806995451 * linearGreen + 0.1073969566 * linearBlue)
    val short = cbrt(0.0883024619 * linearRed + 0.2817188376 * linearGreen + 0.6299787005 * linearBlue)
    return doubleArrayOf(
        0.2104542553 * long + 0.7936177850 * medium - 0.0040720468 * short,
        1.9779984951 * long - 2.4285922050 * medium + 0.4505937099 * short,
        0.0259040371 * long + 0.7827717662 * medium - 0.8086757660 * short,
    )
}

private fun fromOklab(lightness: Double, axisA: Double, axisB: Double): DoubleArray {
    val long = (lightness + 0.3963377774 * axisA + 0.2158037573 * axisB).pow(3)
    val medium = (lightness - 0.1055613458 * axisA - 0.0638541728 * axisB).pow(3)
    val short = (lightness - 0.0894841775 * axisA - 1.2914855480 * axisB).pow(3)
    return doubleArrayOf(
        toGamma(4.0767416621 * long - 3.3077115913 * medium + 0.2309699292 * short),
        toGamma(-1.2684380046 * long + 2.6097574011 * medium - 0.3413193965 * short),
        toGamma(-0.0041960863 * long - 0.7034186147 * medium + 1.7076147010 * short),
    )
}
