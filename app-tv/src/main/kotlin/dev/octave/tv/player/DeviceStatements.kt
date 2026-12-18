package dev.octave.tv.player

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import dev.octave.contract.AudioCapability
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementFile
import dev.octave.contract.Track
import dev.octave.contract.VideoCapability
import dev.octave.player.DECODED_UNLESS_CHOSEN
import dev.octave.player.DeviceCapabilities
import dev.octave.player.DynamicRange
import dev.octave.player.SoundFormat
import dev.octave.player.VideoDecoder
import dev.octave.player.deviceCapabilities
import dev.octave.player.reportedSoundFormats

// What this TV plays, as jellyscale's device statement says it: what its decoders, display and sound output report
// when asked, in ffprobe's names, as the contract asks. Slow: call it off the main thread.
// shortcut: no Dolby Vision, interlaced picture or HDR10+ of its own is stated, and no version that failed here is
// listed as one it cannot play; each needs reading or keeping that the Player and Playback libraries don't offer yet.
internal fun deviceStatement(context: Context): DeviceStatement =
    statementOf(deviceCapabilities(context), PlatformCodecs)

// What this TV does with sound, by ffprobe's codec names: the formats its sound output takes as a bitstream, for a
// sound system to decode, and every format it plays itself, its own decoders and the player's bundled one together.
// `reported`: the formats the sound output says it takes as they are, by the design's names. `notSentAsIs`: the
// formats Octave decodes instead of sending them as they are, whatever the output says.
internal data class TvSound(
    val passedThrough: Set<String>,
    val plays: Set<String>,
    val reported: Set<SoundFormat> = emptySet(),
    val notSentAsIs: Set<SoundFormat> = DECODED_UNLESS_CHOSEN,
) {
    // Whether the TV hands the track to its output as a bitstream.
    fun passesThrough(track: Track): Boolean = track.codec in passedThrough && !decodedHere(track)

    // Whether the player decodes the track here whatever the output takes, because DTS-HD is never sent as it is unless
    // the viewer chooses it: nothing is claimed about what this TV lists. The output's own facts are not the reason, and
    // the note says only what Octave does.
    fun needsOctavesDecoder(track: Track): Boolean = soundFormatOf(track) == SoundFormat.DTS_HD_MA && decodedHere(track)

    // Whether Octave's own decoder plays a track the output doesn't take as it is, as it does the Dolby and DTS formats.
    // The TV's platform decoders play the rest, which need no note.
    fun decodesHere(track: Track): Boolean = !passesThrough(track) && track.codec in OCTAVE_DECODED

    // Whether the TV plays the track at all, decoded here or passed through; otherwise the server converts it.
    fun plays(track: Track): Boolean = passesThrough(track) || track.codec in plays

    // What this TV does once the viewer's choice is in: where they chose, a format the TV doesn't report is decoded here too.
    fun decodingFor(notSent: Set<SoundFormat>, chosen: Boolean): TvSound {
        if (!chosen) return copy(notSentAsIs = notSent)
        return copy(notSentAsIs = notSent + (SoundFormat.entries - reported))
    }

    private fun decodedHere(track: Track): Boolean = soundFormatOf(track) in notSentAsIs
}

// A track's sound format among those a viewer can send as it is, by ffprobe's codec and profile; none for any other. The
// player never sends the DTS-HD sample type, its high-resolution profiles included, unless the viewer chooses.
private fun soundFormatOf(track: Track): SoundFormat? = when (track.codec) {
    "ac3" -> SoundFormat.DOLBY_DIGITAL
    "eac3" -> SoundFormat.DOLBY_DIGITAL_PLUS
    "truehd" -> SoundFormat.DOLBY_TRUEHD
    "dts" -> if (isDtsHd(track.profile)) SoundFormat.DTS_HD_MA else SoundFormat.DTS
    else -> null
}

// A DTS-HD track by ffprobe's profile name.
private fun isDtsHd(profile: String?): Boolean = profile?.contains("DTS-HD", ignoreCase = true) == true

// Reads the sound output and this device's decoders now. Slow: call it off the main thread.
// shortcut: the column reads this once for the film, so a sound system switched on while the panel is open changes no
// note until the film is played again; upgrade when the player reports a new output and the column can hear it.
internal fun readTvSound(context: Context): TvSound {
    val device = deviceCapabilities(context)
    return TvSound(
        passedThrough = device.passthrough.mapNotNull(AUDIO_CODECS::get).toSet(),
        plays = (device.audioDecoders + device.passthrough + BUNDLED_AUDIO).mapNotNull(AUDIO_CODECS::get).toSet(),
        reported = reportedSoundFormats(device.passthrough),
    )
}

// What a decoder reports beyond the Player library's reading of it.
internal interface CodecLimits {
    // The levels it lists, as the platform's constants, and the highest frame rate it decodes; null when it says none.
    fun video(decoder: String, format: String): VideoLimits?

    // The most channels any of this device's decoders for the format takes; null when none says.
    fun channels(format: String): Int?
}

internal data class VideoLimits(val levels: List<Int>, val maxFrameRate: Double)

internal fun statementOf(device: DeviceCapabilities, limits: CodecLimits): DeviceStatement = DeviceStatement(
    audio = audioOf(device, limits),
    cannotPlay = emptyList(),
    // The Player library plays a whole file and, through Media3's HLS module, a converted HLS stream.
    delivery = listOf("file", "hls"),
    file = DeviceStatementFile(choosesAudio = true, containers = CONTAINERS, subtitles = SUBTITLES),
    video = videoOf(device, limits),
)

// Media3 reads all three as files (https://developer.android.com/media/media3/exoplayer/supported-formats).
private val CONTAINERS = listOf("mkv", "mp4", "ts")

// The subtitles Media3 shows from inside Matroska and MP4, by ffprobe's names.
private val SUBTITLES = listOf(
    "subrip", "ass", "ssa", "webvtt", "mov_text", "hdmv_pgs_subtitle", "dvd_subtitle", "dvb_subtitle",
)

private const val SURROUND_CHANNELS = 8
private const val STEREO = 2

private val VIDEO_CODECS = mapOf(
    "video/avc" to "h264",
    "video/hevc" to "hevc",
    "video/x-vnd.on2.vp9" to "vp9",
    "video/av01" to "av1",
)

private val AUDIO_CODECS = mapOf(
    "audio/mp4a-latm" to "aac",
    "audio/mpeg" to "mp3",
    "audio/ac3" to "ac3",
    "audio/eac3" to "eac3",
    "audio/eac3-joc" to "eac3",
    "audio/ac4" to "ac4",
    "audio/true-hd" to "truehd",
    "audio/vnd.dts" to "dts",
    "audio/vnd.dts.hd" to "dts",
    "audio/flac" to "flac",
    "audio/alac" to "alac",
    "audio/opus" to "opus",
    "audio/vorbis" to "vorbis",
)

// The Player library bundles its own decoder for these (its FFmpeg build), so they play wherever nothing passes them
// through. Unverified at run time: the statement trusts the library's build.
private val BUNDLED_AUDIO = listOf("audio/ac3", "audio/eac3", "audio/vnd.dts", "audio/true-hd")

// The formats the player's bundled FFmpeg decodes, whatever this TV's own decoders do.
private val OCTAVE_DECODED = BUNDLED_AUDIO.mapNotNull(AUDIO_CODECS::get).toSet()

private val HDR_RANGES = mapOf(DynamicRange.HDR10 to "hdr10", DynamicRange.HLG to "hlg")

// One statement for each decoder that plays a codec. Where any is hardware, only those: a software decoder may say it
// takes a picture it can't keep up with.
private fun videoOf(device: DeviceCapabilities, limits: CodecLimits): List<VideoCapability> {
    val hdr = device.displayRanges.mapNotNull(HDR_RANGES::get)
    return device.videoDecoders
        .filter { it.format in VIDEO_CODECS }
        .groupBy { it.format }
        .values
        .flatMap { decoders -> decoders.filter { it.hardware == true }.ifEmpty { decoders } }
        .mapNotNull { decoder -> videoCapability(decoder, limits, hdr) }
}

private fun videoCapability(decoder: VideoDecoder, limits: CodecLimits, hdr: List<String>): VideoCapability? {
    val codec = VIDEO_CODECS[decoder.format] ?: return null
    val reported = limits.video(decoder.name, decoder.format) ?: return null
    val level = reported.levels.mapNotNull { ffprobeLevel(decoder.format, it) }.maxOrNull() ?: return null
    val width = decoder.maxWidth ?: return null
    val height = decoder.maxHeight ?: return null
    val profiles = decoder.profiles.map { profileName(it.name) }.distinct()
    if (profiles.isEmpty()) return null
    // Only a picture of 10 bits carries HDR.
    val tenBit = decoder.profiles.any { it.bitDepth == TEN_BITS || it.name.endsWith(" 10") }
    return VideoCapability(
        codec = codec,
        dolbyVisionProfiles = emptyList(),
        interlaced = false,
        maxFrameRate = reported.maxFrameRate,
        maxHeight = height,
        maxLevel = level,
        maxWidth = width,
        profiles = profiles,
        ranges = listOf("sdr") + if (tenBit) hdr else emptyList(),
    )
}

private const val TEN_BITS = 10

// ffprobe's names in lower case with hyphens: "Main 10" is main-10.
private fun profileName(name: String): String = name.lowercase().replace(' ', '-')

private fun audioOf(device: DeviceCapabilities, limits: CodecLimits): List<AudioCapability> {
    val decoded = device.audioDecoders.map { it to (limits.channels(it) ?: STEREO) }
    val passedThrough = device.passthrough.map { it to SURROUND_CHANNELS }
    val bundled = BUNDLED_AUDIO.map { it to SURROUND_CHANNELS }
    return (decoded + passedThrough + bundled)
        .mapNotNull { (format, channels) -> AUDIO_CODECS[format]?.let { it to channels } }
        .groupBy({ it.first }, { it.second })
        .map { (codec, channels) -> AudioCapability(codec = codec, maxChannels = channels.max()) }
}

// The platform's level constants as ffprobe's level numbers: H.264 5.2 is 52, HEVC 5.1 is 153 for either tier, VP9 5.1
// is 51, AV1 5.1 is its index, 13.
private fun ffprobeLevel(format: String, level: Int): Int? = when (format) {
    "video/avc" -> AVC_LEVELS[level]
    "video/hevc" -> HEVC_LEVELS[level]
    "video/x-vnd.on2.vp9" -> VP9_LEVELS[level]
    "video/av01" -> AV1_LEVELS[level]
    else -> null
}

private val AVC_LEVELS = mapOf(
    CodecProfileLevel.AVCLevel1 to 10, CodecProfileLevel.AVCLevel11 to 11, CodecProfileLevel.AVCLevel12 to 12,
    CodecProfileLevel.AVCLevel13 to 13, CodecProfileLevel.AVCLevel2 to 20, CodecProfileLevel.AVCLevel21 to 21,
    CodecProfileLevel.AVCLevel22 to 22, CodecProfileLevel.AVCLevel3 to 30, CodecProfileLevel.AVCLevel31 to 31,
    CodecProfileLevel.AVCLevel32 to 32, CodecProfileLevel.AVCLevel4 to 40, CodecProfileLevel.AVCLevel41 to 41,
    CodecProfileLevel.AVCLevel42 to 42, CodecProfileLevel.AVCLevel5 to 50, CodecProfileLevel.AVCLevel51 to 51,
    CodecProfileLevel.AVCLevel52 to 52, CodecProfileLevel.AVCLevel6 to 60, CodecProfileLevel.AVCLevel61 to 61,
    CodecProfileLevel.AVCLevel62 to 62,
)

private val HEVC_LEVELS = mapOf(
    CodecProfileLevel.HEVCMainTierLevel1 to 30, CodecProfileLevel.HEVCHighTierLevel1 to 30,
    CodecProfileLevel.HEVCMainTierLevel2 to 60, CodecProfileLevel.HEVCHighTierLevel2 to 60,
    CodecProfileLevel.HEVCMainTierLevel21 to 63, CodecProfileLevel.HEVCHighTierLevel21 to 63,
    CodecProfileLevel.HEVCMainTierLevel3 to 90, CodecProfileLevel.HEVCHighTierLevel3 to 90,
    CodecProfileLevel.HEVCMainTierLevel31 to 93, CodecProfileLevel.HEVCHighTierLevel31 to 93,
    CodecProfileLevel.HEVCMainTierLevel4 to 120, CodecProfileLevel.HEVCHighTierLevel4 to 120,
    CodecProfileLevel.HEVCMainTierLevel41 to 123, CodecProfileLevel.HEVCHighTierLevel41 to 123,
    CodecProfileLevel.HEVCMainTierLevel5 to 150, CodecProfileLevel.HEVCHighTierLevel5 to 150,
    CodecProfileLevel.HEVCMainTierLevel51 to 153, CodecProfileLevel.HEVCHighTierLevel51 to 153,
    CodecProfileLevel.HEVCMainTierLevel52 to 156, CodecProfileLevel.HEVCHighTierLevel52 to 156,
    CodecProfileLevel.HEVCMainTierLevel6 to 180, CodecProfileLevel.HEVCHighTierLevel6 to 180,
    CodecProfileLevel.HEVCMainTierLevel61 to 183, CodecProfileLevel.HEVCHighTierLevel61 to 183,
    CodecProfileLevel.HEVCMainTierLevel62 to 186, CodecProfileLevel.HEVCHighTierLevel62 to 186,
)

private val VP9_LEVELS = mapOf(
    CodecProfileLevel.VP9Level1 to 10, CodecProfileLevel.VP9Level11 to 11, CodecProfileLevel.VP9Level2 to 20,
    CodecProfileLevel.VP9Level21 to 21, CodecProfileLevel.VP9Level3 to 30, CodecProfileLevel.VP9Level31 to 31,
    CodecProfileLevel.VP9Level4 to 40, CodecProfileLevel.VP9Level41 to 41, CodecProfileLevel.VP9Level5 to 50,
    CodecProfileLevel.VP9Level51 to 51, CodecProfileLevel.VP9Level52 to 52, CodecProfileLevel.VP9Level6 to 60,
    CodecProfileLevel.VP9Level61 to 61, CodecProfileLevel.VP9Level62 to 62,
)

// AV1's levels in order: 2.0 is index 0, then 2.1 to 7.3.
private val AV1_LEVELS = listOf(
    CodecProfileLevel.AV1Level2, CodecProfileLevel.AV1Level21, CodecProfileLevel.AV1Level22,
    CodecProfileLevel.AV1Level23, CodecProfileLevel.AV1Level3, CodecProfileLevel.AV1Level31,
    CodecProfileLevel.AV1Level32, CodecProfileLevel.AV1Level33, CodecProfileLevel.AV1Level4,
    CodecProfileLevel.AV1Level41, CodecProfileLevel.AV1Level42, CodecProfileLevel.AV1Level43,
    CodecProfileLevel.AV1Level5, CodecProfileLevel.AV1Level51, CodecProfileLevel.AV1Level52,
    CodecProfileLevel.AV1Level53, CodecProfileLevel.AV1Level6, CodecProfileLevel.AV1Level61,
    CodecProfileLevel.AV1Level62, CodecProfileLevel.AV1Level63, CodecProfileLevel.AV1Level7,
    CodecProfileLevel.AV1Level71, CodecProfileLevel.AV1Level72, CodecProfileLevel.AV1Level73,
).withIndex().associate { (index, level) -> level to index }

// The platform's own answers, read once.
private object PlatformCodecs : CodecLimits {
    private val decoders: List<MediaCodecInfo> by lazy {
        MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filterNot { it.isEncoder }
    }

    override fun video(decoder: String, format: String): VideoLimits? {
        val info = decoders.firstOrNull { it.name == decoder } ?: return null
        val capabilities = capabilitiesOf(info, format) ?: return null
        val sizes = capabilities.videoCapabilities ?: return null
        // The statement names the largest picture, so the rate is the one at that size. A decoder that can't take
        // its widest and tallest together gives its fastest rate at any size.
        val atLargest = runCatching {
            sizes.getSupportedFrameRatesFor(sizes.supportedWidths.upper, sizes.supportedHeights.upper).upper
        }.getOrNull()
        val rate = atLargest ?: sizes.supportedFrameRates.upper.toDouble()
        return VideoLimits(capabilities.profileLevels.map { it.level }, rate)
    }

    override fun channels(format: String): Int? = decoders
        .filter { info -> info.supportedTypes.any { it.equals(format, ignoreCase = true) } }
        .mapNotNull { capabilitiesOf(it, format)?.audioCapabilities?.maxInputChannelCount }
        .maxOrNull()

    // A decoder may refuse to describe a type it lists.
    private fun capabilitiesOf(info: MediaCodecInfo, format: String): MediaCodecInfo.CodecCapabilities? =
        runCatching { info.getCapabilitiesForType(format) }.getOrNull()
}
