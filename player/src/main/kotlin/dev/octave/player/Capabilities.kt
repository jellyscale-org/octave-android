@file:OptIn(UnstableApi::class)

package dev.octave.player

import android.content.Context
import android.media.MediaCodecInfo.CodecProfileLevel
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil

/** What this device can play, as its platform reports it when asked. Ask again when the TV or sound system changes. */
data class DeviceCapabilities(
    val videoDecoders: List<VideoDecoder>,
    /** Sample MIME types this device can decode to sound. */
    val audioDecoders: List<String>,
    /** The HDR ranges the display reports; empty when it reports none. */
    val displayRanges: List<DynamicRange>,
    /** Sample MIME types the sound output takes as they are, for a sound system to decode. */
    val passthrough: List<String>,
)

data class VideoDecoder(
    /** The sample MIME type it decodes, such as `video/hevc`. */
    val format: String,
    val name: String,
    /** False for a software decoder. Null for any other before Android 10, where the platform does not say. */
    val hardware: Boolean?,
    /** The profiles it reports, by name; empty when it names none. */
    val profiles: List<VideoProfile>,
    val maxWidth: Int?,
    val maxHeight: Int?,
)

/**
 * [bitDepth] is set where the name does not fix it (AV1 and VP9). Dolby Vision profiles are named by number.
 * [level] is the highest the decoder lists for the profile, as the platform's constant; null where it lists none.
 * [ranges] are the HDR ranges the decoder lists for the profile by name, such as HDR10+ for Main 10 HDR10+.
 */
data class VideoProfile(
    val name: String,
    val bitDepth: Int? = null,
    val level: Int? = null,
    val ranges: Set<DynamicRange> = emptySet(),
)

private val VIDEO_FORMATS = listOf(
    MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265, MimeTypes.VIDEO_AV1, MimeTypes.VIDEO_VP9, MimeTypes.VIDEO_VP8,
    MimeTypes.VIDEO_DOLBY_VISION, MimeTypes.VIDEO_MPEG2, MimeTypes.VIDEO_MP4V, MimeTypes.VIDEO_VC1,
)

private val AUDIO_FORMATS = listOf(
    MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC,
    MimeTypes.AUDIO_AC4, MimeTypes.AUDIO_TRUEHD, MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_UHD_P2,
    MimeTypes.AUDIO_FLAC, MimeTypes.AUDIO_ALAC, MimeTypes.AUDIO_OPUS, MimeTypes.AUDIO_VORBIS,
)

private val PASSTHROUGH = mapOf(
    C.ENCODING_AC3 to MimeTypes.AUDIO_AC3,
    C.ENCODING_E_AC3 to MimeTypes.AUDIO_E_AC3,
    C.ENCODING_E_AC3_JOC to MimeTypes.AUDIO_E_AC3_JOC,
    C.ENCODING_AC4 to MimeTypes.AUDIO_AC4,
    C.ENCODING_DOLBY_TRUEHD to MimeTypes.AUDIO_TRUEHD,
    C.ENCODING_DTS to MimeTypes.AUDIO_DTS,
    C.ENCODING_DTS_HD to MimeTypes.AUDIO_DTS_HD,
    C.ENCODING_DTS_UHD_P2 to MimeTypes.AUDIO_DTS_UHD_P2,
)

/** Reads this device's decoders, its display's HDR and its sound output now. Slow: call it off the main thread. */
fun deviceCapabilities(context: Context): DeviceCapabilities = DeviceCapabilities(
    videoDecoders = VIDEO_FORMATS.flatMap { format -> decodersOf(format).map { videoDecoder(format, it) } },
    audioDecoders = AUDIO_FORMATS.filter { decodersOf(it).isNotEmpty() },
    displayRanges = Screen(context).ranges(),
    passthrough = passthroughFormats(context),
)

private fun decodersOf(format: String): List<MediaCodecInfo> = try {
    MediaCodecUtil.getDecoderInfos(format, false, false)
} catch (_: MediaCodecUtil.DecoderQueryException) {
    emptyList()
}

private fun videoDecoder(format: String, decoder: MediaCodecInfo): VideoDecoder {
    val sizes = decoder.capabilities?.videoCapabilities
    val hardware = decoder.hardwareAccelerated && !decoder.softwareOnly
    return VideoDecoder(
        format = format,
        name = decoder.name,
        // Before Android 10 Media3 guesses from the name: enough to tell software, not to vouch for hardware.
        hardware = hardware.takeIf { decoder.softwareOnly || Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q },
        profiles = merged(decoder.profileLevels.mapNotNull { named(format, it) }),
        maxWidth = sizes?.supportedWidths?.upper,
        maxHeight = sizes?.supportedHeights?.upper,
    )
}

private fun named(format: String, listed: CodecProfileLevel): VideoProfile? =
    videoProfile(format, listed.profile)?.copy(level = listed.level.takeIf { it > 0 })

// The platform lists a profile once for each level and for each HDR variant: one profile has the highest level and all
// the ranges.
private fun merged(profiles: List<VideoProfile>): List<VideoProfile> =
    profiles.groupBy { it.name to it.bitDepth }.values.map { same ->
        same.first().copy(level = same.mapNotNull { it.level }.maxOrNull(), ranges = same.flatMap { it.ranges }.toSet())
    }

// Media3's own reading of the output, for film sound on the route in use.
/** What this device's sound output takes as it is, as it says now. */
internal fun reportedSound(context: Context): ReportedSound {
    val passthrough = passthroughFormats(context)
    return ReportedSound(reportedSoundFormats(passthrough), MimeTypes.AUDIO_DTS_UHD_P2 in passthrough)
}

private fun passthroughFormats(context: Context): List<String> {
    val movie = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
    val output = AudioCapabilities.getCapabilities(context, movie, null, emptyList())
    return PASSTHROUGH.filterKeys(output::supportsEncoding).values.toList()
}
