package dev.octave.tv.player

import dev.octave.contract.How
import dev.octave.contract.Track
import dev.octave.playback.PictureLimit
import dev.octave.player.DynamicRange
import dev.octave.player.PictureFacts
import dev.octave.player.SoundFacts
import dev.octave.player.SoundFormat
import dev.octave.player.SoundOutput
import dev.octave.tv.languageNamed
import java.util.Locale

// How it plays: the film beside this TV, from the Play answer's how and the player's own facts. Any fact the app
// doesn't have is left out, never shown as Unknown, and nothing is judged from missing data.

internal data class HowRow(
    val part: String,
    val film: String? = null,
    val here: String? = null,
    // True only when both values are known and they differ.
    val differs: Boolean = false,
    // The reasons for this row, in the server's order, joined as one paragraph.
    val why: String? = null,
    // Additional facts about the row's part, each on its own line beneath it.
    val facts: List<String> = emptyList(),
)

internal data class HowItPlaysView(
    // The film's tracks are still on their way: the table's shape shows, with nothing in it.
    val pending: Boolean = false,
    // The film starts again: what this TV makes of it keeps its room, shown empty.
    val heldEmpty: Boolean = false,
    val summary: String? = null,
    // Reasons about the file rather than a row, then which version plays: directly under the summary.
    val notes: List<String> = emptyList(),
    val rows: List<HowRow> = emptyList(),
)

internal data class HowItPlaysInput(
    val how: How? = null,
    val delivery: String? = null,
    // The film's playing audio track, when known.
    val soundTrack: Track? = null,
    // The subtitles currently showing, or Off; null when unknown.
    val subtitleLabel: String? = null,
    // The playing server subtitle track, when known (for Technical details).
    val subtitleTrack: Track? = null,
    // How the playing subtitle track is delivered ("webvtt", "in-file"), when known (for Technical details).
    val subtitleDelivery: String? = null,
    // True when subtitles are confirmed Off.
    val subtitlesOff: Boolean = false,
    // Why each picture subtitle track this TV cannot show isn't shown.
    val pictureSubtitles: List<String> = emptyList(),
    // Which version plays, when the server chose another.
    val versionNote: String? = null,
    val playerPicture: PictureFacts? = null,
    val playerSound: SoundFacts? = null,
    val tvSound: TvSound? = null,
    val soundChosen: Boolean = false,
    val soundNotSent: Set<SoundFormat> = emptySet(),
    // The film's tracks are still on their way: nothing that depends on them can be said yet.
    val tracksPending: Boolean = false,
    // The picture limit Play was asked under; null for none.
    val limit: PictureLimit? = null,
    // True once the player has shown the film's first frame.
    val firstFrameShown: Boolean = false,
    // True after the player fell back from Profile 7 -> 8.1 conversion to HDR10 in the same file.
    val dolbyVisionFallback: Boolean = false,
    val locale: Locale = Locale.US,
)

private enum class ReasonPlace { Picture, Range, Sound, File }

private data class PlacedReason(val place: ReasonPlace, val text: String)

private val PICTURE_WAYS = setOf(
    "size-not-played",
    "interlaced-not-played",
    "range-not-played",
    "frame-rate-not-played",
    "failed-on-device",
)

// The reasons a picture is not played as it is. A picture sent as it is was not converted for them.
private val PICTURE_NOT_PLAYED_WAYS = setOf(
    "size-not-played",
    "interlaced-not-played",
    "range-not-played",
    "frame-rate-not-played",
    "picture-not-played",
)

// The Dolby and DTS formats that this TV can pass through as a bitstream or decode with Octave's bundled decoder.
private val DECODABLE_PASSTHROUGH_CODECS = setOf("ac3", "eac3", "truehd", "dts")

private val DOLBY_VISION_PROFILE = Regex("""(\d+)(\.\d+)?""")

// The server's "7.6" or "5.0" is profile and compatibility id; Profiles 5 and 7 are named by the profile alone.
// Null for anything else it sends, such as "hdr10".
internal fun dolbyVisionProfileName(profile: String?): String? {
    val match = profile?.let(DOLBY_VISION_PROFILE::matchEntire) ?: return null
    val major = match.groupValues[1]
    return if (major == "5" || major == "7") major else profile
}

// Once Profile 7's layers are removed, `hdr` names only the base layer; a source profile still says Dolby Vision.
internal fun filmRangeCode(how: How): String =
    if (how.picture.sourceProfile.isNullOrBlank()) how.picture.hdr else "dolby-vision"

// True only when the answer chose 7.6->8.1 and the player is actively converting frames (never after fallback).
internal fun isConvertingDolbyVision(
    how: How,
    playerPicture: PictureFacts?,
    dolbyVisionFallback: Boolean,
): Boolean {
    if (dolbyVisionFallback || how.picture.transform != TRANSFORM_76_TO_81) return false
    return isActivelyConvertingTo81(playerPicture, dolbyVisionFallback)
}

// Holds How it plays on its pending skeleton until a 7.6->8.1 play converts frames, falls back to HDR10,
// or shows its first frame, so the words neither flicker on start nor wait forever on a silent stream.
internal fun waitingForDolbyVisionConversion(input: HowItPlaysInput): Boolean =
    input.how?.picture?.transform == TRANSFORM_76_TO_81 &&
        !input.firstFrameShown &&
        !input.dolbyVisionFallback &&
        !isActivelyConvertingTo81(input.playerPicture, input.dolbyVisionFallback)

// Combines the server's reported shown range with the player's own display-verified range. ColorInfo does not separate
// HDR10+ from HDR10, so an HDR10+ shown range stays HDR10+ when the player reports HDR10.
internal fun effectiveShownRange(
    how: How,
    playerPicture: PictureFacts?,
    dolbyVisionFallback: Boolean = false,
): String {
    if (dolbyVisionFallback) return "hdr10"
    val serverShown = how.picture.shown
    val playerRange = playerPicture?.range ?: return serverShown
    if (playerRange == DynamicRange.SDR) return "sdr"
    if (playerRange == DynamicRange.HDR10 && serverShown == "hdr10-plus") return "hdr10-plus"
    return playerRange.contractName()
}

internal fun soundDecodedOnTv(how: How, track: Track?, playerSound: SoundFacts?): Boolean {
    if (!asItIs(how.sound.sent) || track == null) return false
    if (track.codec !in DECODABLE_PASSTHROUGH_CODECS) return false
    return playerSound?.output == SoundOutput.DECODED
}

private fun soundFormatOfTrack(track: Track): SoundFormat? = when (track.codec) {
    "ac3" -> SoundFormat.DOLBY_DIGITAL
    "eac3" -> SoundFormat.DOLBY_DIGITAL_PLUS
    "truehd" -> SoundFormat.DOLBY_TRUEHD
    "dts" -> if (track.profile?.contains("DTS-HD", ignoreCase = true) == true) SoundFormat.DTS_HD_MA else SoundFormat.DTS
    else -> null
}

private fun turnedOffInSettings(
    track: Track,
    tvSound: TvSound?,
    soundChosen: Boolean,
    soundNotSent: Set<SoundFormat>,
): Boolean {
    val format = soundFormatOfTrack(track) ?: return false
    if (!soundChosen || format !in soundNotSent) return false
    return tvSound == null || format in tvSound.reported
}

internal fun howItPlays(input: HowItPlaysInput, words: HowItPlaysWords): HowItPlaysView {
    if (input.tracksPending || waitingForDolbyVisionConversion(input)) return HowItPlaysView(pending = true)
    val subtitleRow = howRow(
        part = words.subtitles,
        film = input.subtitleLabel,
        here = input.subtitleLabel,
        facts = input.pictureSubtitles,
    )
    val how = input.how ?: return HowItPlaysView(
        notes = listOfNotNull(input.versionNote),
        rows = listOf(subtitleRow).filter(::hasContent),
    )

    val shownRangeCode = effectiveShownRange(how, input.playerPicture, input.dolbyVisionFallback)
    val convertingDolbyVision = isConvertingDolbyVision(how, input.playerPicture, input.dolbyVisionFallback)
    val decodedOnTv = soundDecodedOnTv(how, input.soundTrack, input.playerSound)
    // The limit is named only where it changed what is delivered, which the server says with picture-limit or data-cap.
    val limitSize = input.limit?.takeIf { "picture-limit" in how.why || "data-cap" in how.why }?.let { words.lines(it.height) }
    val placed = collectReasons(how, input, shownRangeCode, convertingDolbyVision, decodedOnTv, limitSize, words)

    val loweredSize = limitSize?.takeUnless { asItIs(how.picture.sent) }?.let { limitedSizeName(how.picture, words) }
    val hereSize = loweredSize ?: sizeName(how.picture.width, how.picture.height, words)
    val filmSize = if (asItIs(how.picture.sent)) hereSize else sizeName(how.picture.filmWidth, how.picture.filmHeight, words)
    val filmRange = rangeName(filmRangeCode(how), words)
    val hereRange = rangeName(shownRangeCode, words)
    val filmSoundLabel = input.soundTrack?.let { filmSound(it, input.locale, words) }
    val hereSoundLabel = input.soundTrack?.let { soundHere(how, it, decodedOnTv, input.locale, words) }

    val rangeChangedOnTv = asItIs(how.picture.sent) && shownRangeCode != how.picture.hdr
    val rows = listOf(
        howRow(words.picture, filmSize, hereSize, placed.getValue(ReasonPlace.Picture)),
        howRow(words.range, filmRange, hereRange, placed.getValue(ReasonPlace.Range)),
        howRow(words.sound, filmSoundLabel, hereSoundLabel, placed.getValue(ReasonPlace.Sound)),
        subtitleRow,
    ).filter(::hasContent)

    val soundShown = rows.any { it.part == words.sound }
    return HowItPlaysView(
        summary = limitSize?.let { limitSummary(how, soundShown, it, words) }
            ?: summaryLine(how, rangeChangedOnTv, convertingDolbyVision, decodedOnTv, soundShown, words),
        notes = placed.getValue(ReasonPlace.File) + listOfNotNull(input.versionNote),
        rows = rows,
    )
}

// What the limit is to blame for; null where it changed neither the picture nor the sound.
private fun limitSummary(how: How, soundShown: Boolean, size: String, words: HowItPlaysWords): String? {
    val pictureConverted = !asItIs(how.picture.sent)
    if (!soundShown) return words.summaryLimitPictureOnly(size).takeIf { pictureConverted }
    val soundConverted = !asItIs(how.sound.sent)
    val forThisTv = soundNotPlayedHere(how)
    if (pictureConverted && soundConverted && forThisTv) return words.summaryLimitPictureTvSound(size)
    if (pictureConverted && soundConverted) return words.summaryLimitBoth(size)
    if (pictureConverted) return words.summaryLimitPicture(size)
    if (soundConverted && !forThisTv) return words.summaryLimitSound
    return null
}

private fun soundNotPlayedHere(how: How): Boolean = how.why.any { it == "sound-not-played" || it == "sound-did-not-start" }

private fun summaryLine(
    how: How,
    rangeChangedOnTv: Boolean,
    convertingDolbyVision: Boolean,
    soundDecodedOnTv: Boolean,
    soundShown: Boolean,
    words: HowItPlaysWords,
): String {
    if (convertingDolbyVision && asItIs(how.picture.sent) && asItIs(how.sound.sent) && asItIs(how.`as`)) {
        return if (soundShown && soundDecodedOnTv) {
            words.summaryTvConvertsDolbyVisionAndSound
        } else {
            words.summaryTvConvertsDolbyVision
        }
    }
    // A summary never vouches for a row the panel doesn't show: without Sound it speaks only of the picture.
    if (!soundShown) {
        return when {
            !asItIs(how.picture.sent) -> words.summaryPictureOnlyConverted
            rangeChangedOnTv -> words.summaryTvChangesRange
            how.`as` == "converted" -> words.summaryRepackagedPictureOnly
            !asItIs(how.`as`) -> words.whyConvertedUnknown
            else -> words.summaryPictureOnlyAsItIs
        }
    }
    val pictureConverted = !asItIs(how.picture.sent)
    val soundConverted = !asItIs(how.sound.sent)
    if (pictureConverted && soundConverted) return words.summaryBothConverted
    if (pictureConverted) return words.summaryPictureConverted
    if (soundConverted) return words.summarySoundConverted
    if (how.`as` == "converted") return words.summaryRepackaged
    if (!asItIs(how.`as`)) return words.whyConvertedUnknown
    if (rangeChangedOnTv && soundDecodedOnTv) return words.summaryTvChangesBoth
    if (rangeChangedOnTv) return words.summaryTvChangesRange
    if (soundDecodedOnTv) return words.summaryTvChangesSound
    // Nothing establishes that a TV uses Profile 7's enhancement layer; a minimal one carries no picture detail.
    val layerMayBeUnused = dolbyVisionProfileName(how.picture.sourceProfile) == "7" && how.picture.enhancementLayer != "mel"
    return if (layerMayBeUnused) words.summaryAsItIsNothingConverted else words.summaryAsItIs
}

private fun collectReasons(
    how: How,
    input: HowItPlaysInput,
    shownRangeCode: String,
    convertingDolbyVision: Boolean,
    decodedOnTv: Boolean,
    limitSize: String?,
    words: HowItPlaysWords,
): Map<ReasonPlace, List<String>> {
    val placed = ReasonPlace.entries.associateWith { mutableListOf<String>() }
    val pictureSentAsItIs = asItIs(how.picture.sent)
    for (code in how.why) {
        if (pictureSentAsItIs && code in PICTURE_NOT_PLAYED_WAYS) continue
        val reason = reasonFor(code, how, input.soundTrack, limitSize, words) ?: continue
        val bucket = placed.getValue(reason.place)
        if (reason.text !in bucket) bucket += reason.text
    }
    if (convertingDolbyVision && placed.getValue(ReasonPlace.Range).isEmpty()) {
        placed.getValue(ReasonPlace.Range) += words.whyDolbyVisionConverted
    }
    val convertedForLimit = limitSize != null && !asItIs(how.sound.sent) && !soundNotPlayedHere(how)
    if (convertedForLimit && placed.getValue(ReasonPlace.Sound).isEmpty()) {
        placed.getValue(ReasonPlace.Sound) += words.whyLimitSound
    }
    val noHdr = asItIs(how.picture.sent) && shownRangeCode == "sdr" && hdrName(how.picture.hdr, words) != null
    if (noHdr && placed.getValue(ReasonPlace.Range).isEmpty()) {
        placed.getValue(ReasonPlace.Range) += words.tvNoHdr
    }
    if (decodedOnTv && input.soundTrack != null && placed.getValue(ReasonPlace.Sound).isEmpty()) {
        decodedReason(input.soundTrack, input.tvSound, input.soundChosen, input.soundNotSent, words)?.let {
            placed.getValue(ReasonPlace.Sound) += it
        }
    }
    return placed
}

private fun decodedReason(
    track: Track,
    tvSound: TvSound?,
    soundChosen: Boolean,
    soundNotSent: Set<SoundFormat>,
    words: HowItPlaysWords,
): String? {
    val format = howFormatName(track.codec, track.profile, words) ?: return null
    if (turnedOffInSettings(track, tvSound, soundChosen, soundNotSent)) {
        return words.tvDecodedTurnedOff(format)
    }
    return words.tvDecodedUnsupported(format)
}

private fun reasonFor(
    code: String,
    how: How,
    track: Track?,
    limitSize: String?,
    words: HowItPlaysWords,
): PlacedReason? = when (code) {
    "picture-limit" -> limitSize?.takeUnless { asItIs(how.picture.sent) }?.let { PlacedReason(ReasonPlace.Picture, words.whyLimit(it)) }
    "data-cap" -> dataCapReason(how, limitSize, words)
    // Only a picture limit asks for a rendition, and data-cap says it.
    "rendition-chosen" -> null
    "picture-not-played" -> if (how.why.any { it in PICTURE_WAYS }) null else pictureNotPlayed(words)
    "size-not-played" -> {
        val delivered = sizeName(how.picture.width, how.picture.height, words)
        if (delivered != null) PlacedReason(ReasonPlace.Picture, words.whySizeNotPlayed(delivered)) else pictureNotPlayed(words)
    }
    "interlaced-not-played" -> PlacedReason(ReasonPlace.Picture, words.whyInterlacedNotPlayed)
    "range-not-played" -> {
        val hdr = hdrName(how.picture.hdr, words)
        if (hdr != null) PlacedReason(ReasonPlace.Range, words.whyRangeNotPlayed(hdr)) else pictureNotPlayed(words)
    }
    "frame-rate-not-played" -> PlacedReason(ReasonPlace.Picture, words.whyFrameRateNotPlayed)
    "failed-on-device" -> PlacedReason(ReasonPlace.Picture, words.whyFailedOnDevice)
    "picture-not-kept" -> PlacedReason(ReasonPlace.Picture, words.whyPictureNotKept)
    "range-not-converted" -> PlacedReason(ReasonPlace.Range, words.whyRangeNotConverted)
    "standard-range" -> standardRangeReason(how, limitSize, words)
    "sound-not-played" -> soundReason(how, track, words)
    "fewer-lines", "fewer-channels" -> null
    // Why HDR could not be converted: said on Range, in place of the standard-range line.
    MACHINES_BUSY, MACHINES_TOO_SLOW -> null
    "container-not-played" -> PlacedReason(ReasonPlace.File, words.whyContainerNotPlayed)
    "player-misreads-file" -> PlacedReason(ReasonPlace.File, words.whyPlayerMisreadsFile)
    else -> PlacedReason(ReasonPlace.File, words.whyConvertedUnknown)
}

// Under a picture limit of this TV, only a converted picture is the limit's doing.
private fun dataCapReason(how: How, limitSize: String?, words: HowItPlaysWords): PlacedReason? {
    if (limitSize == null) return PlacedReason(ReasonPlace.Picture, words.whyDataCap)
    if (asItIs(how.picture.sent)) return null
    return PlacedReason(ReasonPlace.Picture, words.whyLimit(limitSize))
}

// The TV or the film ruling HDR out comes first, then the viewer's limit, then what the machines couldn't do.
private fun standardRangeReason(how: How, limitSize: String?, words: HowItPlaysWords): PlacedReason {
    val ruledOut = how.why.any { it == "range-not-played" || it == "range-not-converted" }
    val text = when {
        ruledOut -> words.whyStandardRange
        limitSize != null -> words.whyLimitRange
        MACHINES_BUSY in how.why -> words.whyRangeBusy
        MACHINES_TOO_SLOW in how.why -> words.whyRangeTooSlow
        else -> words.whyStandardRange
    }
    return PlacedReason(ReasonPlace.Range, text)
}

private fun pictureNotPlayed(words: HowItPlaysWords) = PlacedReason(ReasonPlace.Picture, words.whyPictureNotPlayed)

private fun soundReason(how: How, track: Track?, words: HowItPlaysWords): PlacedReason? {
    val filmCodec = how.sound.filmCodec ?: track?.codec
    val sameFormat = how.sound.codec != null && how.sound.codec == filmCodec
    if (sameFormat) {
        val onlyAtmos = track != null && hasAtmos(track) && how.sound.channels == (how.sound.filmChannels ?: track.channels)
        return if (onlyAtmos) PlacedReason(ReasonPlace.Sound, words.whyOnlyAtmosLost) else null
    }
    val format = howFormatName(filmCodec, track?.profile, words)
    if (format == null) return PlacedReason(ReasonPlace.Sound, words.whySoundUnknownFormat)
    return PlacedReason(ReasonPlace.Sound, words.whySoundNotPlayed(format))
}

private fun soundBase(track: Track, channels: Int?, locale: Locale, words: HowItPlaysWords): String {
    val language = languageNamed(track.language, null, locale) ?: words.unknownLanguage
    if (channels == null || channels <= 0) return language
    return words.withChannels(language, howChannelWords(channels, words))
}

private fun withFormat(name: String, format: String?, words: HowItPlaysWords): String =
    if (format != null) words.withFormat(name, format) else name

private fun filmSound(track: Track, locale: Locale, words: HowItPlaysWords): String =
    withFormat(soundBase(track, track.channels, locale, words), howFormatOf(track, words), words)

private fun soundHere(
    how: How,
    track: Track,
    decodedOnTv: Boolean,
    locale: Locale,
    words: HowItPlaysWords,
): String? {
    if (asItIs(how.sound.sent)) {
        if (!decodedOnTv || !hasAtmos(track)) return filmSound(track, locale, words)
        val base = withFormat(soundBase(track, track.channels, locale, words), howFormatName(track.codec, track.profile, words), words)
        return words.withoutAtmos(base)
    }
    val channels = how.sound.channels?.takeIf { it > 0 } ?: return null
    val delivered = soundBase(track, channels, locale, words)
    val filmCodec = how.sound.filmCodec ?: track.codec
    val sameFormat = how.sound.codec != null && how.sound.codec == filmCodec
    if (!sameFormat) return delivered
    val baseFormat = howFormatName(track.codec, track.profile, words)
    val sameChannels = channels == (how.sound.filmChannels ?: track.channels)
    if (sameChannels && hasAtmos(track)) return words.withoutAtmos(withFormat(delivered, baseFormat, words))
    return withFormat(delivered, baseFormat, words)
}

private fun howRow(
    part: String,
    film: String?,
    here: String?,
    why: List<String> = emptyList(),
    facts: List<String> = emptyList(),
) = HowRow(
    part = part,
    film = film,
    here = here,
    differs = film != null && here != null && film != here,
    why = why.takeIf { it.isNotEmpty() }?.joinToString(" "),
    facts = facts,
)

private fun hasContent(row: HowRow): Boolean =
    row.film != null || row.here != null || row.why != null || row.facts.isNotEmpty()
