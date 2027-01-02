package dev.octave.tv.player

import dev.octave.catalog.PictureSize
import dev.octave.catalog.pictureSize
import dev.octave.contract.Chosen
import dev.octave.contract.HowPicture
import dev.octave.contract.Picture
import dev.octave.contract.Track
import dev.octave.playback.PictureLimit
import dev.octave.playback.StartedPlayback
import dev.octave.player.DynamicRange
import dev.octave.tv.languageNamed
import java.util.Locale

// Plain-language labels for How it plays: picture size, dynamic range, audio track format and channels,
// subtitle labels, picture subtitle notes, and alternate version explanations.

internal interface HowItPlaysWords : SubtitleWords {
    val picture: String
    val range: String
    val sound: String
    val subtitles: String
    val off: String
    val size4k: String
    val size1080: String
    val size720: String
    val sizeSd: String
    val standardRange: String
    val hdr10: String
    val hdr10Plus: String
    val hlg: String
    val dolbyVision: String
    val mono: String
    val stereo: String
    val formatAc3: String
    val formatAc3Ex: String
    val formatEac3: String
    val formatTruehd: String
    val formatDts: String
    val formatDtsX: String
    val formatDtsHdMa: String
    val formatDtsHdHra: String
    val formatAac: String
    val formatFlac: String
    val formatOpus: String
    val formatAlac: String
    val formatMp3: String
    val formatVorbis: String
    val formatPcm: String
    val summaryAsItIs: String
    val summaryAsItIsNothingConverted: String
    val summaryPictureConverted: String
    // Said instead of the summaries above when the Sound row isn't shown: they speak only of the picture.
    val summaryPictureOnlyAsItIs: String
    val summaryPictureOnlyConverted: String
    val summaryRepackagedPictureOnly: String
    val summarySoundConverted: String
    val summaryBothConverted: String
    val summaryRepackaged: String
    val summaryTvChangesRange: String
    val summaryTvChangesSound: String
    val summaryTvChangesBoth: String
    val summaryTvConvertsDolbyVision: String
    val summaryTvConvertsDolbyVisionAndSound: String
    val whyDolbyVisionConverted: String
    val whyDataCap: String
    val whyLimitRange: String
    val whyLimitSound: String
    val summaryLimitSound: String
    fun lines(lines: Int): String
    fun whyLimit(size: String): String
    fun summaryLimitPicture(size: String): String
    fun summaryLimitPictureOnly(size: String): String
    fun summaryLimitBoth(size: String): String
    fun summaryLimitPictureTvSound(size: String): String
    val whyInterlacedNotPlayed: String
    val whyFrameRateNotPlayed: String
    val whyFailedOnDevice: String
    val whyPictureNotPlayed: String
    val whyPictureNotKept: String
    val whyRangeNotConverted: String
    val whyStandardRange: String
    val whyRangeBusy: String
    val whyRangeTooSlow: String
    val whySoundUnknownFormat: String
    val whyOnlyAtmosLost: String
    val whyContainerNotPlayed: String
    val whyPlayerMisreadsFile: String
    val whyConvertedUnknown: String
    val tvNoHdr: String
    val versionAnother: String
    val textCopyInList: String

    fun channelCount(count: Int): String
    fun withChannels(language: String, channels: String): String
    fun withFormat(name: String, format: String): String
    fun formatAtmos(format: String): String
    fun withoutAtmos(sound: String): String
    fun whySizeNotPlayed(size: String): String
    fun whyRangeNotPlayed(range: String): String
    fun whySoundNotPlayed(format: String): String
    fun tvDecodedUnsupported(format: String): String
    fun tvDecodedTurnedOff(format: String): String
    fun versionNotReady(playing: String, asked: String): String
    fun picturesNotShown(name: String): String
}

// Any value other than as-it-is counts as converted, as the contract asks for unknown future values.
internal fun asItIs(sent: String): Boolean = sent == "as-it-is"

internal fun sizeName(width: Int?, height: Int?, words: HowItPlaysWords): String? {
    val knownWidth = width?.coerceAtLeast(0) ?: 0
    val knownHeight = height?.coerceAtLeast(0) ?: 0
    if (knownWidth == 0 && knownHeight == 0) return null
    return when (pictureSize(knownWidth, knownHeight)) {
        PictureSize.Uhd -> words.size4k
        PictureSize.FullHd -> words.size1080
        PictureSize.Hd -> words.size720
        PictureSize.Sd -> words.sizeSd
    }
}

// A picture converted under a limit is named as the limit sizes are, by the smallest one that holds it: a wide film
// has fewer lines than that name, and a narrow one is narrower.
internal fun limitedSizeName(picture: HowPicture, words: HowItPlaysWords): String? =
    PictureLimit.entries.lastOrNull { it.holds(picture.width, picture.height) }?.let { words.lines(it.height) }

internal fun rangeName(range: String?, words: HowItPlaysWords): String? = when (range) {
    "sdr" -> words.standardRange
    "hdr10" -> words.hdr10
    "hdr10-plus" -> words.hdr10Plus
    "hlg" -> words.hlg
    "dolby-vision" -> words.dolbyVision
    else -> null
}

internal fun hdrName(range: String?, words: HowItPlaysWords): String? =
    if (range == "sdr") null else rangeName(range, words)

internal fun DynamicRange.contractName(): String = when (this) {
    DynamicRange.SDR -> "sdr"
    DynamicRange.HDR10 -> "hdr10"
    DynamicRange.HDR10_PLUS -> "hdr10-plus"
    DynamicRange.HLG -> "hlg"
    DynamicRange.DOLBY_VISION -> "dolby-vision"
}

internal fun hasAtmos(track: Track): Boolean {
    if (track.codec != "truehd" && track.codec != "eac3") return false
    if (track.atmos != null) return track.atmos == true
    return track.profile?.contains("Atmos") == true
}

internal fun howFormatName(codec: String?, profile: String?, words: HowItPlaysWords): String? {
    if (codec == null) return null
    return when {
        codec == "truehd" -> words.formatTruehd
        codec == "eac3" -> words.formatEac3
        codec == "ac3" -> ac3Format(profile, words)
        codec == "dts" -> dtsFormat(profile, words)
        codec == "aac" -> words.formatAac
        codec == "flac" -> words.formatFlac
        codec == "opus" -> words.formatOpus
        codec == "alac" -> words.formatAlac
        codec == "mp3" -> words.formatMp3
        codec == "vorbis" -> words.formatVorbis
        codec.startsWith("pcm_") -> words.formatPcm
        else -> null
    }
}

private fun ac3Format(profile: String?, words: HowItPlaysWords): String {
    val namedEx = profile?.split(Regex("[^A-Za-z]+"))?.any { it == "EX" } == true
    return if (namedEx) words.formatAc3Ex else words.formatAc3
}

private fun dtsFormat(profile: String?, words: HowItPlaysWords): String = when {
    profile?.contains("DTS:X") == true -> words.formatDtsX
    profile == "DTS-HD MA" -> words.formatDtsHdMa
    profile == "DTS-HD HRA" -> words.formatDtsHdHra
    else -> words.formatDts
}

internal fun howFormatOf(track: Track, words: HowItPlaysWords): String? {
    val base = howFormatName(track.codec, track.profile, words) ?: return null
    return if (hasAtmos(track)) words.formatAtmos(base) else base
}

internal fun howChannelWords(channels: Int, words: HowItPlaysWords): String = when (channels) {
    1 -> words.mono
    2 -> words.stereo
    else -> channelLayout(channels) ?: words.channelCount(channels)
}

internal fun versionPlaying(
    chosen: Chosen?,
    askedPicture: Picture?,
    playingPicture: Picture?,
    words: HowItPlaysWords,
): String? {
    if (chosen == null) return null
    val askedSize = sizeName(askedPicture?.width, askedPicture?.height, words)
    val playingSize = sizeName(playingPicture?.width, playingPicture?.height, words)
    val named = chosen.because == "not-ready" && askedSize != null && playingSize != null && askedSize != playingSize
    if (named) return words.versionNotReady(playingSize, askedSize)
    return words.versionAnother
}

// Why each picture subtitle track this TV cannot show isn't shown, naming a text copy when one exists in the list.
internal fun pictureSubtitleLines(
    tracks: List<Track>,
    playback: StartedPlayback,
    locale: Locale,
    words: HowItPlaysWords,
): List<String> {
    val names = serverSubtitleNames(tracks, locale, words)
    return tracks
        .filter { it.image && !it.text && cannotShow(it, playback) }
        .map { track ->
            val line = words.picturesNotShown(names.getValue(track.id))
            val hasTextCopy = tracks.any { other -> other.derivedFrom == track.id }
            if (hasTextCopy) "$line ${words.textCopyInList}" else line
        }
        // Duplicate tracks are one row, so one line.
        .distinct()
}
