package dev.octave.player

import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** The picture as it plays. A null fact was not reported: show it as Unknown. */
data class PictureFacts(
    /** The file's sample MIME type, such as `video/hevc` or `video/dolby-vision`. */
    val format: String?,
    val decoder: String?,
    /** Null where the platform does not say (before Android 10). */
    val hardwareDecoder: Boolean?,
    /** The decoded picture, in pixels. */
    val width: Int?,
    val height: Int?,
    /** Width over height of one pixel; 1 is square. */
    val pixelAspectRatio: Float?,
    val frameRate: Float?,
    val dolbyVisionProfile: Int?,
    /** What the display shows. HDR only when the display reports it; null when that cannot be told. */
    val range: DynamicRange?,
    /** The display's refresh rate now. */
    val displayRefreshRate: Float?,
    /** Whether the display now runs at the frame rate or a whole multiple of it. */
    val frameRateMatched: Boolean?,
    /** The codec string from the file, such as `dvhe.07.06` or `hvc1.2.4.L153`. */
    val codecs: String? = null,
    /** Human-readable color metadata from the stream, when reported. */
    val colorInfo: String? = null,
    /** The MIME type of the selected video decoder, when known. */
    val decoderMimeType: String? = null,
    /** Live client-side Profile 7 -> 8.1 conversion diagnostics when conversion was attempted. */
    val dolbyVisionConversion: DolbyVisionConversionFacts? = null,
    /** Summary of the MediaFormat passed to the video decoder at configure time, when observed. */
    val decoderInputFormat: String? = null,
    /** Summary of the color/HDR details reported by the video decoder's output MediaFormat, when observed. */
    val decoderOutputColorInfo: String? = null,
    /** Total dropped video frames reported by Media3 for the current load. */
    val droppedFrames: Long = 0,
)

/** The sound as it plays. A null fact was not reported: show it as Unknown. */
data class SoundFacts(
    /** The file's sample MIME type, such as `audio/eac3` or `audio/true-hd`. */
    val format: String?,
    val channels: Int?,
    /** True for Dolby Atmos; false where the format cannot carry it. */
    val atmos: Boolean?,
    /** Null while passed through: no decoder runs. */
    val decoder: String?,
    val output: SoundOutput?,
    /** Human-readable name of the audio track encoding, when known. */
    val encoding: String? = null,
)

enum class DynamicRange { SDR, HDR10, HDR10_PLUS, HLG, DOLBY_VISION }

enum class SoundOutput {
    /** Sent as it is, for a sound system to decode. */
    PASSED_THROUGH,
    DECODED,
}

private const val RATE_TOLERANCE_HZ = 0.01f

// Formats that cannot hold Dolby Atmos. E-AC-3 in Matroska, TrueHD and DTS may, unreported.
private val NEVER_ATMOS = setOf(
    MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_FLAC,
    MimeTypes.AUDIO_OPUS, MimeTypes.AUDIO_VORBIS, MimeTypes.AUDIO_RAW, MimeTypes.AUDIO_ALAC,
)

private val DOLBY_VISION_CODECS = setOf("dvhe", "dvh1", "dvav", "dva1", "dav1")

/** The profile in a Dolby Vision codecs string such as `dvhe.08.06`. */
internal fun dolbyVisionProfile(codecs: String?): Int? {
    val parts = codecs?.split('.') ?: return null
    if (parts.first() !in DOLBY_VISION_CODECS) return null
    return parts.getOrNull(1)?.toIntOrNull()
}

/** The sound's channel count, or null where the file leaves it out (an AAC header can leave it to an element Media3 does not read, and say 0). */
internal fun knownChannels(format: Format): Int? = format.channelCount.takeIf { it > 0 }

internal fun atmosIn(format: String?): Boolean? {
    if (format == MimeTypes.AUDIO_E_AC3_JOC) return true
    if (format in NEVER_ATMOS) return false
    return null
}

/** Whether [displayHz] equals [contentFps] or a whole multiple of it, within 0.01 Hz. */
internal fun matchesFrameRate(contentFps: Float?, displayHz: Float?): Boolean? {
    if (contentFps == null || displayHz == null || contentFps <= 0f || displayHz <= 0f) return null
    val multiple = (displayHz / contentFps).roundToInt()
    if (multiple < 1) return false
    return abs(displayHz - multiple * contentFps) <= RATE_TOLERANCE_HZ
}

/**
 * The range shown: what the picture carries, named only when the display reports it. A Dolby Vision
 * picture counts only from a Dolby Vision decoder; from another it is its base layer's colours.
 */
@OptIn(UnstableApi::class)
internal fun shownRange(format: Format?, dolbyVisionDecoder: Boolean, display: List<DynamicRange>): DynamicRange? {
    if (format == null) return null
    if (dolbyVisionDecoder) return DynamicRange.DOLBY_VISION.takeIf { it in display }
    val carried = rangeOf(format.colorInfo) ?: return null
    if (carried == DynamicRange.SDR) return carried
    return carried.takeIf { it in display }
}

@OptIn(UnstableApi::class)
private fun rangeOf(colorInfo: ColorInfo?): DynamicRange? = when (colorInfo?.colorTransfer) {
    C.COLOR_TRANSFER_ST2084 -> DynamicRange.HDR10
    C.COLOR_TRANSFER_HLG -> DynamicRange.HLG
    C.COLOR_TRANSFER_SDR, C.COLOR_TRANSFER_GAMMA_2_2, C.COLOR_TRANSFER_SRGB -> DynamicRange.SDR
    else -> null
}

/** Formats color space, transfer, and range for diagnostics, omitting unset fields. */
@OptIn(UnstableApi::class)
internal fun describeColorInfo(colorInfo: ColorInfo): String? {
    val colorSpace = when (colorInfo.colorSpace) {
        C.COLOR_SPACE_BT601 -> "BT601"
        C.COLOR_SPACE_BT709 -> "BT709"
        C.COLOR_SPACE_BT2020 -> "BT2020"
        C.COLOR_SPACE_DISPLAY_P3 -> "Display P3"
        else -> null
    }
    val transfer = when (colorInfo.colorTransfer) {
        C.COLOR_TRANSFER_LINEAR -> "Linear"
        C.COLOR_TRANSFER_SDR -> "SDR"
        C.COLOR_TRANSFER_SRGB -> "sRGB"
        C.COLOR_TRANSFER_GAMMA_2_2 -> "Gamma 2.2"
        C.COLOR_TRANSFER_ST2084 -> "ST2084 PQ"
        C.COLOR_TRANSFER_HLG -> "HLG"
        else -> null
    }
    val range = when (colorInfo.colorRange) {
        C.COLOR_RANGE_LIMITED -> "Limited"
        C.COLOR_RANGE_FULL -> "Full"
        else -> null
    }
    val parts = listOfNotNull(colorSpace, transfer, range)
    if (parts.isEmpty()) return null
    return parts.joinToString(" / ")
}

/** Summarizes the MediaFormat handed to the video decoder without modifying it. */
internal fun describeDecoderInputFormat(format: MediaFormat): String? {
    val mime = format.stringOrNull(MediaFormat.KEY_MIME)
    val profile = format.intOrNull(MediaFormat.KEY_PROFILE)?.let { value ->
        if (mime == MimeTypes.VIDEO_DOLBY_VISION) describeDolbyVisionProfileConstant(value) else formatHex(value)
    }
    val level = format.intOrNull(MediaFormat.KEY_LEVEL)?.let(::formatHex)
    val color = describeMediaFormatColorParts(format)
    val width = format.intOrNull(MediaFormat.KEY_WIDTH)
    val height = format.intOrNull(MediaFormat.KEY_HEIGHT)
    val size = if (width != null && height != null) "${width}x$height" else null
    val parts = buildList {
        mime?.let(::add)
        profile?.let { add("profile=$it") }
        level?.let { add("level=$it") }
        size?.let(::add)
        addAll(color)
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" | ")
}

/** Summarizes the color and HDR metadata reported by the decoder's output MediaFormat. */
internal fun describeDecoderOutputColor(format: MediaFormat): String? {
    val mime = format.stringOrNull(MediaFormat.KEY_MIME)
    val color = describeMediaFormatColorParts(format)
    val parts = buildList {
        mime?.let(::add)
        addAll(color)
        format.intOrNull(MediaFormat.KEY_COLOR_FORMAT)?.let { add("color-format=${formatHex(it)}") }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" | ")
}

private fun describeMediaFormatColorParts(format: MediaFormat): List<String> = buildList {
    format.intOrNull(MediaFormat.KEY_COLOR_STANDARD)?.let { add(describeMediaFormatColorStandard(it)) }
    format.intOrNull(MediaFormat.KEY_COLOR_TRANSFER)?.let { add(describeMediaFormatColorTransfer(it)) }
    format.intOrNull(MediaFormat.KEY_COLOR_RANGE)?.let { add(describeMediaFormatColorRange(it)) }
    format.bytesLengthOrNull(MediaFormat.KEY_HDR_STATIC_INFO)?.let { add("hdr-static=${it}B") }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        format.bytesLengthOrNull(MediaFormat.KEY_HDR10_PLUS_INFO)?.let { add("hdr10+=${it}B") }
    }
}

@Suppress("InlinedApi")
internal fun describeDolbyVisionProfileConstant(profile: Int): String {
    val name = when (profile) {
        CodecProfileLevel.DolbyVisionProfileDvavPer -> "0 - DvavPer"
        CodecProfileLevel.DolbyVisionProfileDvavPen -> "1 - DvavPen"
        CodecProfileLevel.DolbyVisionProfileDvheDer -> "2 - DvheDer"
        CodecProfileLevel.DolbyVisionProfileDvheDen -> "3 - DvheDen"
        CodecProfileLevel.DolbyVisionProfileDvheDtr -> "4 - DvheDtr"
        CodecProfileLevel.DolbyVisionProfileDvheStn -> "5 - DvheStn"
        CodecProfileLevel.DolbyVisionProfileDvheDth -> "6 - DvheDth"
        CodecProfileLevel.DolbyVisionProfileDvheDtb -> "7 - DvheDtb"
        CodecProfileLevel.DolbyVisionProfileDvheSt -> "8 - DvheSt"
        CodecProfileLevel.DolbyVisionProfileDvavSe -> "9 - DvavSe"
        CodecProfileLevel.DolbyVisionProfileDvav110 -> "10 - Dvav110"
        else -> "unknown"
    }
    return "${formatHex(profile)} ($name)"
}

internal fun describeMediaFormatColorStandard(standard: Int): String = when (standard) {
    MediaFormat.COLOR_STANDARD_BT601_NTSC -> "BT601_NTSC"
    MediaFormat.COLOR_STANDARD_BT601_PAL -> "BT601_PAL"
    MediaFormat.COLOR_STANDARD_BT709 -> "BT709"
    MediaFormat.COLOR_STANDARD_BT2020 -> "BT2020"
    else -> "standard=$standard"
}

internal fun describeMediaFormatColorTransfer(transfer: Int): String = when (transfer) {
    MediaFormat.COLOR_TRANSFER_LINEAR -> "Linear"
    MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> "SDR"
    MediaFormat.COLOR_TRANSFER_ST2084 -> "ST2084 PQ"
    MediaFormat.COLOR_TRANSFER_HLG -> "HLG"
    else -> "transfer=$transfer"
}

internal fun describeMediaFormatColorRange(range: Int): String = when (range) {
    MediaFormat.COLOR_RANGE_LIMITED -> "Limited"
    MediaFormat.COLOR_RANGE_FULL -> "Full"
    else -> "range=$range"
}

private fun formatHex(value: Int): String = String.format(Locale.ROOT, "0x%x", value)

private fun MediaFormat.stringOrNull(key: String): String? =
    if (containsKey(key)) runCatching { getString(key) }.getOrNull() else null

private fun MediaFormat.intOrNull(key: String): Int? =
    if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null

private fun MediaFormat.bytesLengthOrNull(key: String): Int? =
    if (containsKey(key)) runCatching { getByteBuffer(key)?.remaining() }.getOrNull() else null

/** Human-readable name for a Media3 audio track encoding constant. */
internal fun encodingName(encoding: Int): String = when (encoding) {
    C.ENCODING_PCM_8BIT -> "PCM 8-bit"
    C.ENCODING_PCM_16BIT -> "PCM 16-bit"
    C.ENCODING_PCM_24BIT -> "PCM 24-bit"
    C.ENCODING_PCM_32BIT -> "PCM 32-bit"
    C.ENCODING_PCM_FLOAT -> "PCM Float"
    C.ENCODING_AC3 -> "AC-3"
    C.ENCODING_E_AC3 -> "E-AC-3"
    C.ENCODING_E_AC3_JOC -> "E-AC-3 JOC"
    C.ENCODING_DOLBY_TRUEHD -> "TrueHD"
    C.ENCODING_DTS -> "DTS"
    C.ENCODING_DTS_HD -> "DTS-HD"
    C.ENCODING_DTS_UHD_P2 -> "DTS:X"
    C.ENCODING_AC4 -> "AC-4"
    else -> "encoding $encoding"
}
