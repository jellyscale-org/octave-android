package dev.octave.tv.player

import dev.octave.contract.Chosen
import dev.octave.contract.HowPicture
import dev.octave.contract.Picture
import dev.octave.contract.Track
import dev.octave.playback.PictureLimit
import dev.octave.playback.StartedPlayback
import dev.octave.player.DynamicRange
import java.util.Locale

// Plain-language labels for How it plays: picture size, dynamic range, audio track format and channels,
// subtitle labels, picture subtitle notes, and alternate version explanations.

internal interface HowItPlaysWords {
    val picture: String
    val range: String
    val sound: String
    val subtitles: String
    val off: String
    val unknownLanguage: String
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
    fun subtitlesForced(language: String): String
    fun subtitlesForDeaf(language: String): String
    fun subtitlesForcedAndDeaf(language: String): String
    fun picturesNotShown(name: String): String
}

private const val UHD_WIDTH = 3840
private const val HD_WIDTH = 1920
private const val READY_HD_WIDTH = 1280
private const val FILE_DELIVERY = "file"
private const val UNAVAILABLE = "unavailable"
private const val PLAYER_CANNOT_SHOW = "player-cannot-show"

// Any value other than as-it-is counts as converted, as the contract asks for unknown future values.
internal fun asItIs(sent: String): Boolean = sent == "as-it-is"

internal fun sizeName(width: Int?, words: HowItPlaysWords): String? {
    if (width == null || width <= 0) return null
    return when {
        width >= UHD_WIDTH -> words.size4k
        width >= HD_WIDTH -> words.size1080
        width >= READY_HD_WIDTH -> words.size720
        else -> words.sizeSd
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
    6 -> "5.1"
    7 -> "6.1"
    8 -> "7.1"
    else -> words.channelCount(channels)
}

internal fun versionPlaying(
    chosen: Chosen?,
    askedPicture: Picture?,
    playingPicture: Picture?,
    words: HowItPlaysWords,
): String? {
    if (chosen == null) return null
    val askedSize = sizeName(askedPicture?.width, words)
    val playingSize = sizeName(playingPicture?.width, words)
    val named = chosen.because == "not-ready" && askedSize != null && playingSize != null && askedSize != playingSize
    if (named) return words.versionNotReady(playingSize, askedSize)
    return words.versionAnother
}

internal fun subtitleTrackLabel(
    languageTag: String?,
    fallbackName: String?,
    forced: Boolean,
    forDeaf: Boolean,
    locale: Locale,
    words: HowItPlaysWords,
): String {
    val language = languageNamed(languageTag, fallbackName, locale) ?: words.unknownLanguage
    return when {
        forced && forDeaf -> words.subtitlesForcedAndDeaf(language)
        forced -> words.subtitlesForced(language)
        forDeaf -> words.subtitlesForDeaf(language)
        else -> language
    }
}

// Why each picture subtitle track this TV cannot show isn't shown, naming a text copy when one exists in the list.
internal fun pictureSubtitleLines(
    tracks: List<Track>,
    playback: StartedPlayback,
    locale: Locale,
    words: HowItPlaysWords,
): List<String> = tracks
    .filter { it.image && !it.text && cannotShowPictureTrack(it, playback) }
    .map { track ->
        val label = subtitleTrackLabel(track.language, track.title, track.forced, track.hearingImpaired, locale, words)
        val line = words.picturesNotShown(label)
        val hasTextCopy = tracks.any { other -> other.derivedFrom == track.id }
        if (hasTextCopy) "$line ${words.textCopyInList}" else line
    }

private fun cannotShowPictureTrack(track: Track, playback: StartedPlayback): Boolean {
    val delivery = playback.subtitles.firstOrNull { it.trackId == track.id }
    if (delivery?.delivery == UNAVAILABLE && delivery.reason == PLAYER_CANNOT_SHOW) return true
    return playback.delivery != FILE_DELIVERY
}
