package dev.octave.tv.player

import dev.octave.contract.How
import dev.octave.contract.HowPicture
import dev.octave.contract.HowSound
import dev.octave.contract.Track
import dev.octave.contract.TrackDelivery
import dev.octave.playback.PickedSubtitle
import dev.octave.playback.StartedPlayback
import dev.octave.player.DynamicRange
import dev.octave.player.PictureFacts
import dev.octave.player.SoundFacts
import dev.octave.player.SoundOutput

internal val TEST_WORDS = EnglishTechnicalWords()

internal val TEST_FOUR_K = HowPicture(
    codec = "hevc",
    hdr = "hdr10",
    height = 2160,
    sent = "as-it-is",
    shown = "hdr10",
    width = 3840,
)

internal val TEST_AS_IT_IS = How(
    `as` = "as-it-is",
    picture = TEST_FOUR_K,
    sound = HowSound(sent = "as-it-is"),
    why = emptyList(),
)

internal val TEST_ATMOS = testAudioTrack(
    id = "audio.0",
    codec = "truehd",
    channels = 8,
    profile = "Dolby TrueHD + Dolby Atmos",
    atmos = true,
)

internal fun testAudioTrack(
    id: String = "audio.0",
    codec: String,
    channels: Int?,
    language: String? = "eng",
    profile: String? = null,
    atmos: Boolean? = null,
    default: Boolean = true,
    audioDescription: Boolean = false,
) = Track(
    audioDescription = audioDescription,
    atmos = atmos,
    beside = false,
    channels = channels,
    codec = codec,
    commentary = false,
    default = default,
    forced = false,
    hearingImpaired = false,
    id = id,
    image = false,
    kind = "audio",
    language = language,
    profile = profile,
    text = false,
    title = null,
)

internal fun testSubtitleTrack(
    id: String,
    codec: String = "subrip",
    language: String? = "eng",
    image: Boolean = false,
    text: Boolean = true,
    beside: Boolean = false,
    forced: Boolean = false,
    hearingImpaired: Boolean = false,
    derivedFrom: String? = null,
) = Track(
    audioDescription = false,
    atmos = null,
    beside = beside,
    channels = null,
    codec = codec,
    commentary = false,
    default = false,
    derivedFrom = derivedFrom,
    forced = forced,
    hearingImpaired = hearingImpaired,
    id = id,
    image = image,
    kind = "subtitle",
    language = language,
    profile = null,
    text = text,
    title = null,
)

internal fun testConverted(
    picture: HowPicture = TEST_FOUR_K,
    sound: HowSound = HowSound(sent = "as-it-is"),
    why: List<String> = emptyList(),
) = How(`as` = "converted", picture = picture, sound = sound, why = why)

internal fun testPassedThroughSound(format: String = "audio/true-hd", channels: Int = 8) = SoundFacts(
    format = format,
    channels = channels,
    atmos = null,
    decoder = null,
    output = SoundOutput.PASSED_THROUGH,
)

internal fun testDecodedSound(format: String = "audio/true-hd", channels: Int = 8) = SoundFacts(
    format = format,
    channels = channels,
    atmos = false,
    decoder = "ffmpeg",
    output = SoundOutput.DECODED,
)

internal fun testPictureFacts(range: DynamicRange? = DynamicRange.HDR10, width: Int = 3840, height: Int = 2160) =
    PictureFacts(
        format = "video/hevc",
        decoder = "c2.android.hevc.decoder",
        hardwareDecoder = true,
        width = width,
        height = height,
        pixelAspectRatio = 1f,
        frameRate = 24f,
        dolbyVisionProfile = null,
        range = range,
        displayRefreshRate = 60f,
        frameRateMatched = false,
    )

internal fun startedPlaybackForTest(
    delivery: String,
    subtitles: List<TrackDelivery> = emptyList(),
    drawsPictures: Boolean = false,
): StartedPlayback {
    val constructor = StartedPlayback::class.java.declaredConstructors.single().apply { isAccessible = true }
    val linkClass = Class.forName("dev.octave.playback.MediaLink")
    val link = linkClass.declaredConstructors.single().apply { isAccessible = true }
        .newInstance("http://127.0.0.1/api/stream/v1/playbacks/${"q".repeat(43)}/film.mkv")
    val clock = Class.forName("dev.octave.playback.PlayerClock").declaredConstructors.single().newInstance(0L, 0L)
    return constructor.newInstance(
        "title-1",
        "version-1",
        delivery,
        null,
        null,
        false,
        null,
        emptyList<PickedSubtitle.Pictures>(),
        drawsPictures,
        null,
        null,
        null,
        null,
        null,
        TEST_AS_IT_IS,
        emptyList<TrackDelivery>(),
        subtitles,
        5_000_000L,
        "video/x-matroska",
        link,
        0L,
        clock,
        null,
    ) as StartedPlayback
}

internal class EnglishHowWords : HowItPlaysWords {
    override val picture = "Picture"
    override val range = "Range"
    override val sound = "Sound"
    override val subtitles = "Subtitles"
    override val off = "Off"
    override val unknownLanguage = "Unknown language"
    override val size4k = "4K"
    override val size1080 = "1080p"
    override val size720 = "720p"
    override val sizeSd = "SD"
    override val standardRange = "Standard range"
    override val hdr10 = "HDR10"
    override val hdr10Plus = "HDR10+"
    override val hlg = "HLG"
    override val dolbyVision = "Dolby Vision"
    override val mono = "mono"
    override val stereo = "stereo"
    override val formatAc3 = "Dolby Digital"
    override val formatAc3Ex = "Dolby Digital EX"
    override val formatEac3 = "Dolby Digital Plus"
    override val formatTruehd = "Dolby TrueHD"
    override val formatDts = "DTS"
    override val formatDtsX = "DTS:X"
    override val formatDtsHdMa = "DTS-HD MA"
    override val formatDtsHdHra = "DTS-HD HRA"
    override val formatAac = "AAC"
    override val formatFlac = "FLAC"
    override val formatOpus = "Opus"
    override val formatAlac = "ALAC"
    override val formatMp3 = "MP3"
    override val formatVorbis = "Vorbis"
    override val formatPcm = "PCM"
    override val summaryAsItIs = "Playing as it is: nothing converted, nothing lost."
    override val summaryAsItIsNothingConverted = "Playing as it is: nothing converted."
    override val summaryPictureConverted = "Picture converted for this TV. Sound plays as it is."
    override val summaryPictureOnlyAsItIs = "Picture plays as it is."
    override val summaryPictureOnlyConverted = "Picture converted for this TV."
    override val summaryRepackagedPictureOnly = "Repackaged for this TV. Picture plays as it is."
    override val summarySoundConverted = "Sound converted for this TV. Picture plays as it is."
    override val summaryBothConverted = "Picture and sound are converted for this TV."
    override val summaryRepackaged = "Repackaged for this TV. Picture and sound play as they are."
    override val summaryTvChangesRange = "Sent as it is. This TV changes the range."
    override val summaryTvChangesSound = "Sent as it is. This TV changes the sound."
    override val summaryTvChangesBoth = "Sent as it is. This TV changes the range and sound."
    override val summaryTvConvertsDolbyVision = "Sent as it is. This TV converts the Dolby Vision."
    override val summaryTvConvertsDolbyVisionAndSound =
        "Sent as it is. This TV converts the Dolby Vision and changes the sound."
    override val whyDolbyVisionConverted =
        "This TV doesn’t support this kind of Dolby Vision, so Octave converts it here."
    override val whyDataCap = "A data limit is set for this play, so picture and sound are converted to stay under it."
    override val whyLimitRange = "Converted to fit your limit."
    override val whyLimitSound = "Converted to fit your limit."
    override val summaryLimitSound = "Sound converted to fit your limit. Picture plays as it is."
    override fun lines(lines: Int) = "${lines}p"
    override fun whyLimit(size: String) = "Converted to fit your limit of $size."
    override fun summaryLimitPicture(size: String) = "Picture converted to fit your limit of $size. Sound plays as it is."
    override fun summaryLimitPictureOnly(size: String) = "Picture converted to fit your limit of $size."
    override fun summaryLimitBoth(size: String) = "Picture and sound converted to fit your limit of $size."
    override fun summaryLimitPictureTvSound(size: String) =
        "Picture converted to fit your limit of $size. Sound converted for this TV."
    override val whyInterlacedNotPlayed = "This TV doesn’t support interlaced pictures, so the picture is converted."
    override val whyFrameRateNotPlayed = "This TV doesn’t support this frame rate, so the picture is converted."
    override val whyFailedOnDevice = "The picture didn’t play on this TV, so it’s converted."
    override val whyPictureNotPlayed = "This TV doesn’t support this film’s picture, so it’s converted."
    override val whyPictureNotKept = "This file’s picture can’t play as it is, so it’s converted."
    override val whyRangeNotConverted = "This film is Dolby Vision only, which can’t be converted to standard range yet."
    override val whyStandardRange = "Converted to standard range, with colors adjusted to look right on any screen."
    override val whyRangeBusy = "This film’s HDR can’t be converted right now, so it plays in standard range."
    override val whyRangeTooSlow = "This film’s HDR can’t be converted fast enough, so it plays in standard range."
    override val whySoundUnknownFormat = "This TV doesn’t support this track’s format, so the sound is converted."
    override val whyOnlyAtmosLost = "This TV doesn’t support Atmos, so it plays without Atmos."
    override val whyContainerNotPlayed = "This TV can’t open this kind of file, so it’s repackaged as it plays."
    override val whyPlayerMisreadsFile = "This TV reads this file’s timing wrong, so it’s repackaged as it plays."
    override val whyConvertedUnknown = "Converted to play on this TV."
    override val tvNoHdr = "This TV doesn’t support HDR."
    override val versionAnother = "Playing another version of this film."
    override val textCopyInList = "A text copy is in the list."
    override val textCopiesInList = "Text copies are in the list."
    override val someTextCopiesInList = "Some have a text copy in the list."

    override fun channelCount(count: Int) = "$count channels"
    override fun withChannels(language: String, channels: String) = "$language $channels"
    override fun withFormat(name: String, format: String) = "$name, $format"
    override fun formatAtmos(format: String) = "$format Atmos"
    override fun withoutAtmos(sound: String) = "$sound, without Atmos"
    override fun whySizeNotPlayed(size: String) = "This TV plays up to $size, so the picture is converted."
    override fun whyRangeNotPlayed(range: String) = "This TV doesn’t support $range, so the picture is converted."
    override fun whySoundNotPlayed(format: String) = "This TV doesn’t support $format, so the sound is converted."
    override fun tvDecodedUnsupported(format: String) = "This TV doesn’t support $format, so Octave decodes it here."
    override fun tvDecodedTurnedOff(format: String) = "You turned off $format in Settings, so Octave decodes it here."
    override fun versionNotReady(playing: String, asked: String) = "Playing the $playing version, because the $asked one isn’t ready yet."
    override fun subtitlesForced(language: String) = "$language · Signs & foreign"
    override fun subtitlesForDeaf(language: String) = "$language · Deaf & hard of hearing"
    override fun subtitlesForcedAndDeaf(language: String) = "$language · Signs & foreign, deaf & hard of hearing"
    override val cantonese = "Cantonese"
    override val mandarin = "Mandarin"
    override val simplified = "Simplified"
    override val traditional = "Traditional"
    override val hongKong = "Hong Kong"
    override fun subtitlesCommentary(language: String) = "$language · Commentary"
    override fun alsoCommentary(name: String) = "$name, commentary"
    override fun languageVariant(language: String, variant: String) = "$language ($variant)"
    override fun textCopy(name: String) = "$name · Text copy"
    override fun numbered(name: String, number: Int) = "$name ($number)"
    override fun picturesNotShown(names: List<String>): String {
        val listed = if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " and " + names.last()
        return "$listed subtitles are pictures, which this TV can’t show."
    }
    override fun picturesNotShownIn(count: Int) = "Subtitles in $count languages are pictures, which this TV can’t show."
    override val picturesNotShownSome = "Some subtitles are pictures, which this TV can’t show."
}

internal class EnglishTechnicalWords : TechnicalDetailsWords {
    override val how: HowItPlaysWords = EnglishHowWords()
    override val delivery = "Delivery"
    override val video = "Video"
    override val audio = "Audio"
    override val originalFile = "Original file"
    override val directFile = "Direct file"
    override val hlsStream = "HLS stream"
    override val repackaged = "Container repackaged"
    override val reEncoded = "re-encoded"
    override val converted = "converted"
    override val sentAsItIs = "Sent as it is"
    override val shownInStandardRangeOnTv = "shown in standard range on this TV"
    override val convertedWithoutEnhancementLayer = "converted on this TV, without the enhancement layer"
    override val baseLayerOnly = "base layer only"
    override val sentEnhancementLayerMayBeUnused =
        "sent as it is, this TV may not use the enhancement layer"
    override val decodedOnTv = "Decoded on this TV"
    override val inFile = "In file"
    override val sidecar = "Sidecar"
    override val webvtt = "WebVTT"
    override val monoCap = "Mono"
    override val stereoCap = "Stereo"

    override fun dvProfile(range: String, profile: String) = "$range Profile $profile"
    override fun channelsCount(count: Int) = if (count == 1) "1 channel" else "$count channels"
    override fun channelsWithLayout(count: Int, layout: String) = "${channelsCount(count)} ($layout)"
}
