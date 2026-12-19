package dev.octave.tv

import dev.octave.contract.VideoCapability
import dev.octave.tv.player.CodecLimits

// The platform's answers for a TV under test: what each decoder confirms at a size, and each format's channels.
// A decoder takes a picture that fits inside a step, at the fastest rate of the steps it fits in, as a real one does.
internal class FakeCodecs(
    private val steps: Map<String, List<Step>> = emptyMap(),
    private val channels: Map<String, Int> = emptyMap(),
) : CodecLimits {
    data class Step(val width: Int, val height: Int, val frameRate: Double)

    override fun frameRate(decoder: String, format: String, width: Int, height: Int): Double? =
        steps[decoder].orEmpty().filter { width <= it.width && height <= it.height }.maxOfOrNull { it.frameRate }

    override fun channels(format: String): Int? = channels[format]
}

// Whether one entry of the statement takes this picture in full, as the contract has a server read it.
internal fun List<VideoCapability>.plays(
    codec: String,
    profile: String,
    level: Int,
    width: Int,
    height: Int,
    frameRate: Double,
    range: String = "sdr",
): Boolean = any { entry ->
    entry.codec == codec &&
        profile in entry.profiles &&
        level <= entry.maxLevel &&
        width <= entry.maxWidth &&
        height <= entry.maxHeight &&
        frameRate <= entry.maxFrameRate &&
        range in entry.ranges
}
