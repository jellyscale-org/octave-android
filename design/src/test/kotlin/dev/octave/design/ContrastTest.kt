package dev.octave.design

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import kotlin.math.pow

// Every color pair the components put together holds its contrast on every device, at standard and more contrast.
class ContrastTest {
    private class Configuration(
        val label: String,
        val formFactor: String,
        val tokens: Any,
        val type: Class<*>,
    )

    private val configurations =
        listOf(
            Configuration("phone", "phone", OctaveTokensPhoneDark, PhoneDarkTokens::class.java),
            Configuration("phone more", "phone", OctaveTokensPhoneDarkMoreContrast, PhoneDarkTokens::class.java),
            Configuration("tablet", "tablet", OctaveTokensTabletDark, TabletDarkTokens::class.java),
            Configuration("tablet more", "tablet", OctaveTokensTabletDarkMoreContrast, TabletDarkTokens::class.java),
            Configuration("tv", "tv", OctaveTokensTvDark, TvDarkTokens::class.java),
            Configuration("tv more", "tv", OctaveTokensTvDarkMoreContrast, TvDarkTokens::class.java),
        )

    @Test
    fun everyPairHoldsItsThreshold() {
        val document = Json.parseToJsonElement(File("src/test/resources/contrast-pairs.json").readText()).jsonObject
        val thresholds = document.getValue("thresholds").jsonObject.mapValues { it.value.jsonPrimitive.double }
        val pairs = document.getValue("pairs").jsonArray.map { it.jsonObject }
        val failures = pairs.flatMap { pair -> failuresOf(pair, thresholds.getValue(text(pair, "kind"))) }
        assertEquals(emptyList<String>(), failures)
    }

    private fun failuresOf(
        pair: JsonObject,
        threshold: Double,
    ): List<String> {
        if (threshold == 0.0) return emptyList()
        val formFactors = pair["formFactors"]?.jsonArray?.map { it.jsonPrimitive.content }
        val backdrops = pair["behind"]?.jsonArray?.map { it.jsonPrimitive.content } ?: listOf("#ffffff")
        return configurations
            .filter { formFactors == null || it.formFactor in formFactors }
            .mapNotNull { configuration ->
                val foreground = colorOf(configuration, text(pair, "foreground"))
                val background = colorOf(configuration, text(pair, "background"))
                val ratio =
                    backdrops.minOf { backdrop ->
                        val behind = composite(background, parse(backdrop))
                        contrast(composite(foreground, behind), behind)
                    }
                if (ratio + 1e-9 >= threshold) return@mapNotNull null
                "${text(pair, "foreground")} on ${text(pair, "background")} (${configuration.label}): " +
                    "%.2f:1 is below $threshold:1".format(ratio)
            }
    }

    private class Color(
        val rgb: List<Double>,
        val alpha: Double,
    )

    private fun text(
        pair: JsonObject,
        key: String,
    ) = pair.getValue(key).jsonPrimitive.content

    // A token path such as sys.color.text.primary is the property sysColorTextPrimary; its alpha, if any, is ...Alpha.
    private fun colorOf(
        configuration: Configuration,
        path: String,
    ): Color {
        val name =
            path
                .split('.', '-')
                .mapIndexed { index, part -> if (index == 0) part else part.replaceFirstChar(Char::uppercase) }
                .joinToString("")
        val getter = "get" + name.replaceFirstChar(Char::uppercase)
        val hex = configuration.type.getMethod(getter).invoke(configuration.tokens) as String
        val alpha =
            runCatching { configuration.type.getMethod(getter + "Alpha").invoke(configuration.tokens) as Double }
                .getOrDefault(1.0)
        return Color(parse(hex).rgb, alpha)
    }

    private fun parse(hex: String): Color {
        val digits = hex.removePrefix("#")
        return Color(listOf(0, 2, 4).map { offset -> digits.substring(offset, offset + 2).toInt(16).toDouble() }, 1.0)
    }

    private fun composite(
        front: Color,
        back: Color,
    ): Color {
        if (front.alpha >= 1.0) return front
        val mixed = front.rgb.zip(back.rgb) { top, bottom -> Math.round(top * front.alpha + bottom * (1 - front.alpha)).toDouble() }
        return Color(mixed, 1.0)
    }

    private fun luminance(color: Color): Double {
        val (red, green, blue) =
            color.rgb.map { channel ->
                val normalized = channel / 255
                if (normalized <= 0.04045) normalized / 12.92 else ((normalized + 0.055) / 1.055).pow(2.4)
            }
        return 0.2126 * red + 0.7152 * green + 0.0722 * blue
    }

    private fun contrast(
        first: Color,
        second: Color,
    ): Double {
        val lighter = maxOf(luminance(first), luminance(second))
        val darker = minOf(luminance(first), luminance(second))
        return (lighter + 0.05) / (darker + 0.05)
    }
}
