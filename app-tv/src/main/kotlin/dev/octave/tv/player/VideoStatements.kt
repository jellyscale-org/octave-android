package dev.octave.tv.player

import dev.octave.contract.DolbyVisionTransformation
import dev.octave.contract.VideoCapability
import dev.octave.player.DeviceCapabilities
import dev.octave.player.DynamicRange
import dev.octave.player.VideoDecoder
import dev.octave.player.VideoProfile
import dev.octave.player.canConvertProfile7To81
import dev.octave.player.profile7To81ConverterAvailable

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
// as the Player library plays them; HDR10+ is stated only where the decoder itself names it. A software decoder is
// credited with none of them: it may not keep up.
private val RANGE_NAMES = mapOf(
    DynamicRange.SDR to "sdr",
    DynamicRange.HDR10 to "hdr10",
    DynamicRange.HDR10_PLUS to "hdr10-plus",
    DynamicRange.HLG to "hlg",
)

private const val DOLBY_VISION_RANGE = "dolby-vision"
private const val TEN_BITS = 10

// Every 10-bit HEVC entry that displays HDR10 can play Dolby Vision Profile 7.6 MKV directly as HDR10 via Media3's
// backward-compatible base-layer fallback. enhancementLayers is left out so it applies to every enhancement layer.
private val PROFILE_7_HDR10_TRANSFORMATION = DolbyVisionTransformation(
    from = "7.6",
    to = "hdr10",
    containers = listOf("mkv"),
)

private val PROFILE_7_TO_8_1_TRANSFORMATION = DolbyVisionTransformation(
    from = "7.6",
    to = "8.1",
    enhancementLayers = listOf("mel"),
    containers = listOf("mkv"),
)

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
internal fun videoOf(
    device: DeviceCapabilities,
    limits: CodecLimits,
    onReject: ((String) -> Unit)? = null,
    converterAvailable: Boolean = profile7To81ConverterAvailable(),
): List<VideoCapability> {
    val display = device.displayRanges.toSet()
    val dolbyVisionDecoders = dolbyVisionDecodersOf(device, display, onReject)
    val dolbyVisionProfiles = dolbyVisionDecoders.flatMap { decoder ->
        decoder.profiles.mapNotNull { it.name.toIntOrNull() }
    }
    val canConvertTo81 = canConvertProfile7To81(display, dolbyVisionProfiles, converterAvailable)
    return VIDEO_CODECS.flatMap { (format, codec) ->
        val taken = preferred(device.videoDecoders, format, onReject)
            .flatMap { takenBy(it, codec, display, limits, onReject) }
        val dolbyVision = dolbyVisionOf(codec, dolbyVisionDecoders, taken, limits, canConvertTo81, onReject)
        withoutCovered((taken + dolbyVision).map { it.capability }.distinct(), onReject)
    }
}

private fun dolbyVisionDecodersOf(
    device: DeviceCapabilities,
    display: Set<DynamicRange>,
    onReject: ((String) -> Unit)?,
): List<VideoDecoder> {
    if (DynamicRange.DOLBY_VISION !in display) {
        if (onReject != null) {
            val hasDecoder = device.videoDecoders.any { it.format == DOLBY_VISION_FORMAT }
            val detail = if (hasDecoder) "" else " (no $DOLBY_VISION_FORMAT decoder present)"
            onReject("rejected: Dolby Vision skipped because display does not report DOLBY_VISION$detail")
        }
        return emptyList()
    }
    val decoders = preferred(device.videoDecoders, DOLBY_VISION_FORMAT, onReject)
    if (onReject != null) reportDolbyVisionProfiles(decoders, onReject)
    return decoders
}

private fun reportDolbyVisionProfiles(decoders: List<VideoDecoder>, onReject: (String) -> Unit) {
    for (decoder in decoders) {
        val numericProfiles = decoder.profiles.mapNotNull { it.name.toIntOrNull() }
        for (profile in decoder.profiles) {
            val number = profile.name.toIntOrNull()
            when {
                number == null -> onReject(
                    "rejected: Dolby Vision decoder ${decoder.name} profile '${profile.name}' skipped (not numeric)",
                )
                number == 9 -> onReject(
                    "rejected: Dolby Vision decoder ${decoder.name} profile 9 skipped (excluded 8-bit H.264 base layer)",
                )
                number !in DOLBY_VISION_CODECS -> onReject(
                    "rejected: Dolby Vision decoder ${decoder.name} profile $number skipped (no base codec mapping)",
                )
            }
        }
        if (7 !in numericProfiles) {
            onReject("note: Dolby Vision decoder ${decoder.name} does not list profile 7")
        }
    }
}

// Where any decoder is hardware, only those: a software decoder may say it takes a picture it can't keep up with.
private fun preferred(
    decoders: List<VideoDecoder>,
    format: String,
    onReject: ((String) -> Unit)?,
): List<VideoDecoder> {
    val ofFormat = decoders.filter { it.format == format }
    val hardware = ofFormat.filter { it.hardware == true }
    if (hardware.isEmpty()) return ofFormat
    if (onReject != null) {
        ofFormat.filter { it.hardware != true }.forEach { skipped ->
            val kind = if (skipped.hardware == false) "software" else "unclassified"
            onReject("rejected: $format decoder ${skipped.name} ($kind) skipped because hardware decoder exists")
        }
    }
    return hardware
}

private fun takenBy(
    decoder: VideoDecoder,
    codec: String,
    display: Set<DynamicRange>,
    limits: CodecLimits,
    onReject: ((String) -> Unit)?,
): List<Taken> {
    val sizes = sizesOf(decoder).mapNotNull { size ->
        val frameRate = limits.frameRate(decoder.name, decoder.format, size.width, size.height)
        if (frameRate == null) {
            onReject?.invoke(
                "rejected: ${decoder.format} decoder ${decoder.name} size ${size.width}x${size.height} dropped (frameRate returned null)",
            )
            null
        } else {
            size to frameRate
        }
    }
    return kindsOf(decoder, display, onReject).flatMap { (kind, profiles) ->
        val transformations = if (codec == "hevc" && kind.tenBit && "hdr10" in kind.ranges) {
            listOf(PROFILE_7_HDR10_TRANSFORMATION)
        } else {
            null
        }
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
                dolbyVisionTransformations = transformations,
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
private fun kindsOf(
    decoder: VideoDecoder,
    display: Set<DynamicRange>,
    onReject: ((String) -> Unit)?,
): Map<Kind, List<String>> {
    if (decoder.format == VP8_FORMAT) return mapOf(Kind(0, listOf("sdr"), false) to emptyList())
    return decoder.profiles
        .mapNotNull { profile ->
            kindOf(decoder, profile, display, onReject)?.let { it to profileName(profile.name) }
        }
        .groupBy({ it.first }, { it.second })
        .mapValues { (_, names) -> names.distinct() }
}

// A profile the decoder lists without a level this TV can name in ffprobe's numbers is not stated.
private fun kindOf(
    decoder: VideoDecoder,
    profile: VideoProfile,
    display: Set<DynamicRange>,
    onReject: ((String) -> Unit)?,
): Kind? {
    val format = decoder.format
    val decoderName = decoder.name
    val rawLevel = profile.level
    if (rawLevel == null) {
        onReject?.invoke("rejected: $format decoder $decoderName profile '${profile.name}' skipped (level missing)")
        return null
    }
    val level = ffprobeLevel(format, rawLevel)
    if (level == null) {
        onReject?.invoke("rejected: $format decoder $decoderName profile '${profile.name}' skipped (level $rawLevel unmapped)")
        return null
    }
    val tenBit = profile.bitDepth == TEN_BITS || profile.name.endsWith(" 10")
    val software = decoder.hardware == false
    if (software && tenBit) {
        onReject?.invoke("rejected: $format decoder $decoderName profile '${profile.name}' HDR dropped (software decoder)")
    }
    val available = decoderRanges(profile, tenBit && !software)
    val ranges = RANGE_NAMES.filter { (range, _) -> range in available && shownBy(range, display) }
    if (onReject != null) reportDroppedRanges(format, decoderName, profile, tenBit, available, display, onReject)
    return Kind(level, ranges.values.toList(), tenBit)
}

private fun reportDroppedRanges(
    format: String,
    decoderName: String,
    profile: VideoProfile,
    tenBit: Boolean,
    available: Set<DynamicRange>,
    display: Set<DynamicRange>,
    onReject: (String) -> Unit,
) {
    if (!tenBit) {
        val displayHasHdr = display.any { it != DynamicRange.SDR && it != DynamicRange.DOLBY_VISION }
        if (displayHasHdr) {
            onReject("rejected: $format decoder $decoderName profile '${profile.name}' HDR dropped (8-bit profile)")
        }
        return
    }
    for ((range, name) in RANGE_NAMES) {
        if (range != DynamicRange.SDR && range in available && !shownBy(range, display)) {
            onReject(
                "rejected: $format decoder $decoderName profile '${profile.name}' range $name dropped (display does not report $range)",
            )
        }
    }
}

// What the decoder takes of this profile, apart from what the display shows.
private fun decoderRanges(profile: VideoProfile, takesHdr: Boolean): Set<DynamicRange> {
    if (!takesHdr) return setOf(DynamicRange.SDR)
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
    dolbyVisionDecoders: List<VideoDecoder>,
    taken: List<Taken>,
    limits: CodecLimits,
    canConvertTo81: Boolean,
    onReject: ((String) -> Unit)?,
): List<Taken> = dolbyVisionDecoders.flatMap { decoder ->
    val profiles = decoder.profiles.mapNotNull { it.name.toIntOrNull() }
        .filter { DOLBY_VISION_CODECS[it] == codec }
        .sorted()
    if (profiles.isEmpty()) return@flatMap emptyList()
    val tenBit = taken.filter { it.tenBit }
    if (tenBit.isEmpty()) {
        if (onReject != null) {
            onReject(
                "rejected: Dolby Vision $codec profile(s) ${profiles.joinToString()} on ${decoder.name} skipped (no 10-bit $codec base entries)",
            )
        }
        return@flatMap emptyList()
    }
    tenBit.mapNotNull { shownAsDolbyVision(it, decoder, profiles, limits, canConvertTo81, onReject) }
}

private fun shownAsDolbyVision(
    base: Taken,
    decoder: VideoDecoder,
    profiles: List<Int>,
    limits: CodecLimits,
    canConvertTo81: Boolean,
    onReject: ((String) -> Unit)?,
): Taken? {
    val entry = base.capability
    val frameRate = limits.frameRate(decoder.name, decoder.format, entry.maxWidth, entry.maxHeight)
    if (frameRate == null) {
        onReject?.invoke(
            "rejected: Dolby Vision ${decoder.name} ${entry.codec} ${entry.maxWidth}x${entry.maxHeight} skipped (DV decoder frameRate returned null)",
        )
        return null
    }
    val transformations = if (canConvertTo81 && entry.codec == "hevc" && 8 in profiles && 7 !in profiles) {
        (entry.dolbyVisionTransformations.orEmpty() + PROFILE_7_TO_8_1_TRANSFORMATION).distinct()
    } else {
        entry.dolbyVisionTransformations
    }
    val shown = entry.copy(
        maxFrameRate = minOf(frameRate, entry.maxFrameRate),
        ranges = entry.ranges + DOLBY_VISION_RANGE,
        dolbyVisionProfiles = profiles,
        dolbyVisionTransformations = transformations,
    )
    return Taken(base.tenBit, shown)
}

// An entry another one holds in full says nothing more. Of two that hold each other, the first stays.
private fun withoutCovered(
    entries: List<VideoCapability>,
    onReject: ((String) -> Unit)?,
): List<VideoCapability> =
    entries.filterIndexed { index, entry ->
        val covering = entries.withIndex().firstOrNull { (other, candidate) ->
            other != index && covers(candidate, entry) && (!covers(entry, candidate) || other < index)
        }?.value
        if (covering != null && onReject != null) {
            onReject("collapsed: ${describeCapability(entry)} covered by ${describeCapability(covering)}")
        }
        covering == null
    }

private fun describeCapability(entry: VideoCapability): String {
    val profiles = entry.profiles.joinToString("/").ifEmpty { "none" }
    val ranges = entry.ranges.joinToString("/")
    val dv = entry.dolbyVisionProfiles
        ?.takeIf { it.isNotEmpty() }
        ?.joinToString("/", prefix = " dv=[", postfix = "]")
        .orEmpty()
    val transforms = entry.dolbyVisionTransformations
        ?.takeIf { it.isNotEmpty() }
        ?.joinToString("/", prefix = " tx=[", postfix = "]") { "${it.from}->${it.to}" }
        .orEmpty()
    return "${entry.codec}($profiles L${entry.maxLevel} ${entry.maxWidth}x${entry.maxHeight}@${entry.maxFrameRate} [$ranges]$dv$transforms)"
}

internal fun covers(wide: VideoCapability, narrow: VideoCapability): Boolean =
    wide.codec == narrow.codec &&
        wide.profiles.containsAll(narrow.profiles) &&
        wide.ranges.containsAll(narrow.ranges) &&
        wide.dolbyVisionProfiles.orEmpty().containsAll(narrow.dolbyVisionProfiles.orEmpty()) &&
        wide.dolbyVisionTransformations.orEmpty().containsAll(narrow.dolbyVisionTransformations.orEmpty()) &&
        wide.maxLevel >= narrow.maxLevel &&
        wide.maxWidth >= narrow.maxWidth &&
        wide.maxHeight >= narrow.maxHeight &&
        wide.maxFrameRate >= narrow.maxFrameRate &&
        (wide.interlaced || !narrow.interlaced)
