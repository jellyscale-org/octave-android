package dev.octave.tv.player

import dev.octave.contract.VideoCapability
import dev.octave.player.DeviceCapabilities
import dev.octave.player.DynamicRange
import dev.octave.player.VideoDecoder
import dev.octave.player.VideoProfile

// ffprobe's codec names, by the sample type a decoder takes.
private val VIDEO_CODECS = mapOf(
    "video/avc" to "h264",
    "video/hevc" to "hevc",
    "video/x-vnd.on2.vp8" to "vp8",
    "video/x-vnd.on2.vp9" to "vp9",
    "video/av01" to "av1",
)

private const val VP8_FORMAT = "video/x-vnd.on2.vp8"
private const val DOLBY_VISION_FORMAT = "video/dolby-vision"

// The codec that carries each Dolby Vision profile's base layer. Profile 9 is left out: its base layer is H.264 of 8
// bits, which the server never sends as Dolby Vision.
private val DOLBY_VISION_CODECS = mapOf(4 to "hevc", 5 to "hevc", 6 to "hevc", 7 to "hevc", 8 to "hevc", 10 to "av1")

// The ranges a decoder shows plain, in the contract's order. HDR10 and HLG ride in any 10-bit picture the decoder takes,
// as the Player library plays them; HDR10+ is stated only where the decoder itself names it.
private val RANGE_NAMES = mapOf(
    DynamicRange.SDR to "sdr",
    DynamicRange.HDR10 to "hdr10",
    DynamicRange.HDR10_PLUS to "hdr10-plus",
    DynamicRange.HLG to "hlg",
)

private const val DOLBY_VISION_RANGE = "dolby-vision"
private const val TEN_BITS = 10

private data class Size(val width: Int, val height: Int)

// The sizes a decoder is asked about, largest first, besides the largest it reports itself.
private val PICTURE_SIZES = listOf(
    Size(7680, 4320), Size(4096, 2160), Size(3840, 2160), Size(2560, 1440), Size(1920, 1080), Size(1280, 720),
    Size(720, 576),
)

// Profiles of one decoder that share a level and the ranges they show. Each one is stated apart so no profile is
// credited with a level or a range that another one holds.
private data class Kind(val level: Int, val ranges: List<String>, val tenBit: Boolean)

private class Taken(val tenBit: Boolean, val capability: VideoCapability)

// What this TV's decoders take, as entries that each hold in full: every size is one the decoder confirmed, with the
// frame rate it gave at that size, and no range is stated that the decoder or the display lacks. Interlaced pictures
// are not stated: the platform reports no decoder's support for them.
// shortcut: a decoder's level is the highest it lists for the profile, whatever the HEVC tier or the size; upgrade when
// the contract names tiers.
internal fun videoOf(device: DeviceCapabilities, limits: CodecLimits): List<VideoCapability> {
    val display = device.displayRanges.toSet()
    return VIDEO_CODECS.flatMap { (format, codec) ->
        val taken = preferred(device.videoDecoders, format).flatMap { takenBy(it, codec, display, limits) }
        val dolbyVision = dolbyVisionOf(codec, device, display, taken, limits)
        withoutCovered((taken + dolbyVision).map { it.capability }.distinct())
    }
}

// Where any decoder is hardware, only those: a software decoder may say it takes a picture it can't keep up with.
private fun preferred(decoders: List<VideoDecoder>, format: String): List<VideoDecoder> {
    val ofFormat = decoders.filter { it.format == format }
    return ofFormat.filter { it.hardware == true }.ifEmpty { ofFormat }
}

private fun takenBy(
    decoder: VideoDecoder,
    codec: String,
    display: Set<DynamicRange>,
    limits: CodecLimits,
): List<Taken> {
    val sizes = sizesOf(decoder).mapNotNull { size ->
        limits.frameRate(decoder.name, decoder.format, size.width, size.height)?.let { size to it }
    }
    return kindsOf(decoder, display).flatMap { (kind, profiles) ->
        sizes.map { (size, frameRate) ->
            val capability = VideoCapability(
                codec = codec,
                dolbyVisionProfiles = emptyList(),
                interlaced = false,
                maxFrameRate = frameRate,
                maxHeight = size.height,
                maxLevel = kind.level,
                maxWidth = size.width,
                profiles = profiles,
                ranges = kind.ranges,
            )
            Taken(kind.tenBit, capability)
        }
    }
}

private fun sizesOf(decoder: VideoDecoder): List<Size> {
    val width = decoder.maxWidth ?: return PICTURE_SIZES
    val height = decoder.maxHeight ?: return PICTURE_SIZES
    return (PICTURE_SIZES + Size(width, height)).distinct()
}

// VP8 has no profiles or levels: ffprobe gives its pictures neither, and the server reads a missing level as 0.
private fun kindsOf(decoder: VideoDecoder, display: Set<DynamicRange>): Map<Kind, List<String>> {
    if (decoder.format == VP8_FORMAT) return mapOf(Kind(0, listOf("sdr"), false) to emptyList())
    return decoder.profiles
        .mapNotNull { profile -> kindOf(decoder.format, profile, display)?.let { it to profileName(profile.name) } }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, names) -> names.distinct() }
}

// A profile the decoder lists without a level this TV can name in ffprobe's numbers is not stated.
private fun kindOf(format: String, profile: VideoProfile, display: Set<DynamicRange>): Kind? {
    val level = profile.level?.let { ffprobeLevel(format, it) } ?: return null
    val tenBit = profile.bitDepth == TEN_BITS || profile.name.endsWith(" 10")
    val ranges = RANGE_NAMES.filter { (range, _) -> range in decoderRanges(profile, tenBit) && shownBy(range, display) }
    return Kind(level, ranges.values.toList(), tenBit)
}

// What the decoder takes of this profile, apart from what the display shows.
private fun decoderRanges(profile: VideoProfile, tenBit: Boolean): Set<DynamicRange> {
    if (!tenBit) return setOf(DynamicRange.SDR)
    return setOf(DynamicRange.SDR, DynamicRange.HDR10, DynamicRange.HLG) + profile.ranges
}

private fun shownBy(range: DynamicRange, display: Set<DynamicRange>): Boolean =
    range == DynamicRange.SDR || range in display

// ffprobe's names in lower case with hyphens: "Main 10" is main-10.
private fun profileName(name: String): String = name.lowercase().replace(' ', '-')

// Dolby Vision is stated only where the display shows it and the Dolby Vision decoder lists the profile. It is stated
// beside the plain entries it rides on, at the size and rate that decoder confirms too, so a Dolby Vision decoder that
// takes fewer frames than the base decoder doesn't hold back the plain picture.
private fun dolbyVisionOf(
    codec: String,
    device: DeviceCapabilities,
    display: Set<DynamicRange>,
    taken: List<Taken>,
    limits: CodecLimits,
): List<Taken> {
    if (DynamicRange.DOLBY_VISION !in display) return emptyList()
    return preferred(device.videoDecoders, DOLBY_VISION_FORMAT).flatMap { decoder ->
        val profiles = decoder.profiles.mapNotNull { it.name.toIntOrNull() }
            .filter { DOLBY_VISION_CODECS[it] == codec }
            .sorted()
        if (profiles.isEmpty()) return@flatMap emptyList()
        taken.filter { it.tenBit }.mapNotNull { shownAsDolbyVision(it, decoder, profiles, limits) }
    }
}

private fun shownAsDolbyVision(base: Taken, decoder: VideoDecoder, profiles: List<Int>, limits: CodecLimits): Taken? {
    val entry = base.capability
    val frameRate = limits.frameRate(decoder.name, decoder.format, entry.maxWidth, entry.maxHeight) ?: return null
    val shown = entry.copy(
        maxFrameRate = minOf(frameRate, entry.maxFrameRate),
        ranges = entry.ranges + DOLBY_VISION_RANGE,
        dolbyVisionProfiles = profiles,
    )
    return Taken(base.tenBit, shown)
}

// An entry another one holds in full says nothing more. Of two that hold each other, the first stays.
private fun withoutCovered(entries: List<VideoCapability>): List<VideoCapability> =
    entries.filterIndexed { index, entry ->
        entries.withIndex().none { (other, candidate) ->
            other != index && covers(candidate, entry) && (!covers(entry, candidate) || other < index)
        }
    }

private fun covers(wide: VideoCapability, narrow: VideoCapability): Boolean =
    wide.codec == narrow.codec &&
        wide.profiles.containsAll(narrow.profiles) &&
        wide.ranges.containsAll(narrow.ranges) &&
        wide.dolbyVisionProfiles.orEmpty().containsAll(narrow.dolbyVisionProfiles.orEmpty()) &&
        wide.maxLevel >= narrow.maxLevel &&
        wide.maxWidth >= narrow.maxWidth &&
        wide.maxHeight >= narrow.maxHeight &&
        wide.maxFrameRate >= narrow.maxFrameRate &&
        (wide.interlaced || !narrow.interlaced)
