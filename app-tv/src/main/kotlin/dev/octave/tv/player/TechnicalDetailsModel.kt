package dev.octave.tv.player

import dev.octave.contract.How
import dev.octave.player.SoundOutput

// Opt-in Technical details view inside How it plays: original beside delivered, using only facts already reported.
// Any missing fact is omitted, never shown as Unknown.

internal data class TechnicalCell(
    val primary: String? = null,
    val secondary: String? = null,
    // The opening words of `secondary` that differ from the original, set SemiBold.
    val emphasized: String? = null,
) {
    val isEmpty: Boolean get() = primary == null && secondary == null
}

internal data class TechnicalRow(
    val part: String,
    val original: TechnicalCell = TechnicalCell(),
    val delivered: TechnicalCell = TechnicalCell(),
    val differs: Boolean = false,
)

internal data class TechnicalDetailsView(
    val rows: List<TechnicalRow> = emptyList(),
)

internal interface TechnicalDetailsWords {
    val how: HowItPlaysWords
    val delivery: String
    val video: String
    val audio: String
    val originalFile: String
    val directFile: String
    val hlsStream: String
    val repackaged: String
    val reEncoded: String
    val converted: String
    val sentAsItIs: String
    val shownInStandardRangeOnTv: String
    val convertedWithoutEnhancementLayer: String
    val baseLayerOnly: String
    val sentEnhancementLayerMayBeUnused: String
    val decodedOnTv: String
    val inFile: String
    val sidecar: String
    val webvtt: String
    val monoCap: String
    val stereoCap: String

    fun dvProfile(range: String, profile: String): String
    fun channelsCount(count: Int): String
    fun channelsWithLayout(count: Int, layout: String): String
}

private const val MIDDLE_DOT = " · "
private const val TIMES = " × "

private val VIDEO_CODEC_NAMES = mapOf(
    "hevc" to "HEVC",
    "h265" to "HEVC",
    "h264" to "H.264",
    "avc" to "H.264",
    "av1" to "AV1",
    "vp9" to "VP9",
    "vp8" to "VP8",
    "mpeg2video" to "MPEG-2",
    "mpeg4" to "MPEG-4",
    "vc1" to "VC-1",
)

private val VIDEO_MIME_CODECS = mapOf(
    "video/hevc" to "HEVC",
    "video/dolby-vision" to "HEVC",
    "video/avc" to "H.264",
    "video/av01" to "AV1",
    "video/x-vnd.on2.vp9" to "VP9",
    "video/x-vnd.on2.vp8" to "VP8",
    "video/mpeg2" to "MPEG-2",
    "video/mp4v-es" to "MPEG-4",
)

private val AUDIO_MIME_CODECS = mapOf(
    "audio/mp4a-latm" to "aac",
    "audio/mpeg" to "mp3",
    "audio/ac3" to "ac3",
    "audio/eac3" to "eac3",
    "audio/eac3-joc" to "eac3",
    "audio/true-hd" to "truehd",
    "audio/vnd.dts" to "dts",
    "audio/vnd.dts.hd" to "dts",
    "audio/flac" to "flac",
    "audio/alac" to "alac",
    "audio/opus" to "opus",
    "audio/vorbis" to "vorbis",
    "audio/raw" to "pcm_s16le",
)

private val SUBTITLE_CODEC_NAMES = mapOf(
    "subrip" to "SubRip (SRT)",
    "srt" to "SubRip (SRT)",
    "ass" to "ASS",
    "ssa" to "SSA",
    "webvtt" to "WebVTT",
    "mov_text" to "MP4 text",
    "hdmv_pgs_subtitle" to "PGS",
    "dvd_subtitle" to "VobSub",
    "dvb_subtitle" to "DVB",
)

internal fun technicalDetails(input: HowItPlaysInput, words: TechnicalDetailsWords): TechnicalDetailsView {
    if (input.tracksPending || waitingForDolbyVisionConversion(input)) return TechnicalDetailsView(emptyList())
    val rows = listOfNotNull(
        deliveryRow(input, words),
        videoRow(input, words),
        audioRow(input, words),
        subtitlesRow(input, words),
    )
    return TechnicalDetailsView(rows)
}

private fun deliveryRow(input: HowItPlaysInput, words: TechnicalDetailsWords): TechnicalRow? {
    val delivery = input.delivery ?: return null
    val deliveredPrimary = when (delivery) {
        "file" -> words.directFile
        "hls" -> words.hlsStream
        else -> null
    }
    val repackaged = input.how?.`as` == "converted"
    val deliveredSecondary = if (repackaged) words.repackaged else null
    if (deliveredPrimary == null && deliveredSecondary == null) return null
    return TechnicalRow(
        part = words.delivery,
        original = TechnicalCell(words.originalFile),
        delivered = TechnicalCell(deliveredPrimary, deliveredSecondary),
        differs = delivery != "file" || repackaged,
    )
}

private fun videoRow(input: HowItPlaysInput, words: TechnicalDetailsWords): TechnicalRow? {
    val how = input.how
    if (how == null) {
        val picture = input.playerPicture ?: return null
        val codec = picture.format?.let(VIDEO_MIME_CODECS::get)
        val dims = dimensions(picture.width, picture.height)
        val range = picture.range?.let { rangeName(it.contractName(), words.how) }
        val delivered = TechnicalCell(joinDots(codec, dims), range)
        if (delivered.isEmpty) return null
        return TechnicalRow(part = words.video, delivered = delivered)
    }
    val picAsItIs = asItIs(how.picture.sent)
    val origCodec = videoCodecName(if (picAsItIs) how.picture.codec else how.picture.filmCodec)
    val origDims = dimensions(
        if (picAsItIs) how.picture.width else how.picture.filmWidth,
        if (picAsItIs) how.picture.height else how.picture.filmHeight,
    )
    val origRange = dolbyVisionProfileName(how.picture.sourceProfile)?.let { words.dvProfile(words.how.dolbyVision, it) }
        ?: rangeName(filmRangeCode(how), words.how)
    val delivCodec = videoCodecName(how.picture.codec)
    val delivDims = dimensions(how.picture.width, how.picture.height)
    val shown = shownPicture(how, input, words)
    val original = TechnicalCell(joinDots(origCodec, origDims), origRange)
    val delivered = TechnicalCell(
        joinDots(delivCodec, delivDims),
        joinDots(shown.range, shown.state),
        emphasized = shown.range?.takeIf { origRange != null && it != origRange },
    )
    if (original.isEmpty && delivered.isEmpty) return null
    val differs = !picAsItIs ||
        differsIfKnown(origCodec, delivCodec) ||
        differsIfKnown(origDims, delivDims)
    return TechnicalRow(words.video, original, delivered, differs)
}

private data class ShownPicture(val range: String?, val state: String)

// What plays now, by what the player really did before what the server planned.
private fun shownPicture(how: How, input: HowItPlaysInput, words: TechnicalDetailsWords): ShownPicture {
    val deliveredProfile = dolbyVisionProfileName(how.picture.deliveredProfile)
    val deliveredDolbyVision = deliveredProfile?.let { words.dvProfile(words.how.dolbyVision, it) }
    if (isConvertingDolbyVision(how, input.playerPicture, input.dolbyVisionFallback)) {
        val range = deliveredDolbyVision ?: words.how.dolbyVision
        return ShownPicture(range, words.convertedWithoutEnhancementLayer)
    }
    val code = effectiveShownRange(how, input.playerPicture, input.dolbyVisionFallback)
    val range = rangeName(code, words.how)
    if (!asItIs(how.picture.sent)) return ShownPicture(range, words.reEncoded)
    if (code == "sdr" && filmRangeCode(how) != "sdr") {
        return ShownPicture(null, "${words.sentAsItIs}$MIDDLE_DOT${words.shownInStandardRangeOnTv}")
    }
    val profile7 = dolbyVisionProfileName(how.picture.sourceProfile) == "7"
    if (profile7 && code == "hdr10") return ShownPicture(range, words.baseLayerOnly)
    if (code != "dolby-vision") return ShownPicture(range, words.sentAsItIs)
    // A 7.6->8.1 plan the player did not carry out leaves the film untouched.
    val untouched = how.picture.transform == TRANSFORM_76_TO_81 || deliveredProfile == null || deliveredProfile == "7"
    if (profile7 && untouched) {
        return ShownPicture(words.dvProfile(words.how.dolbyVision, "7"), words.sentEnhancementLayerMayBeUnused)
    }
    // The server converted it, which is not "sent as it is".
    if (profile7) return ShownPicture(deliveredDolbyVision, "")
    return ShownPicture(deliveredDolbyVision ?: range, words.sentAsItIs)
}

private fun audioRow(input: HowItPlaysInput, words: TechnicalDetailsWords): TechnicalRow? {
    val how = input.how
    val track = input.soundTrack
    val origCodec = track?.codec ?: how?.sound?.filmCodec
    val origChannels = track?.channels ?: how?.sound?.filmChannels
    val origFormat = track?.let { howFormatOf(it, words.how) } ?: howFormatName(origCodec, null, words.how)
    val original = TechnicalCell(
        primary = origFormat,
        secondary = joinDots(origCodec, channelsWithLayout(origChannels, words)),
    )

    if (how != null && !asItIs(how.sound.sent)) {
        val delivCodec = how.sound.codec
        val delivChannels = how.sound.channels?.takeIf { it > 0 }
        val delivFormat = howFormatName(delivCodec, null, words.how)
        val delivChannelLabel = delivChannels?.let { capitalizedChannelWords(it, words) }
        val delivered = TechnicalCell(
            primary = joinDots(delivFormat, delivChannelLabel),
            secondary = joinDots(delivCodec, delivChannels?.let(words::channelsCount), words.converted),
        )
        if (original.isEmpty && delivered.isEmpty) return null
        return TechnicalRow(words.audio, original, delivered, differs = true)
    }

    val decodedOnTv = how != null && soundDecodedOnTv(how, track, input.playerSound)
    val delivCodec = how?.sound?.codec ?: track?.codec ?: input.playerSound?.format?.let(AUDIO_MIME_CODECS::get)
    val delivChannels = input.playerSound?.channels ?: how?.sound?.channels?.takeIf { it > 0 } ?: track?.channels
    val delivFormat = when {
        track != null && decodedOnTv && hasAtmos(track) ->
            howFormatName(track.codec, track.profile, words.how)?.let(words.how::withoutAtmos)
        track != null -> howFormatOf(track, words.how)
        else -> howFormatName(delivCodec, null, words.how)
    }
    val stateWord = when (input.playerSound?.output) {
        SoundOutput.PASSED_THROUGH -> words.sentAsItIs
        SoundOutput.DECODED -> words.decodedOnTv
        null -> null
    }
    val delivered = TechnicalCell(
        primary = delivFormat ?: delivChannels?.let { capitalizedChannelWords(it, words) },
        secondary = joinDots(delivCodec, delivChannels?.let(words::channelsCount), stateWord),
    )
    if (original.isEmpty && delivered.isEmpty) return null
    val differs = differsIfKnown(origFormat, delivFormat) ||
        differsIfKnown(origCodec, delivCodec) ||
        differsIfKnown(origChannels, delivChannels)
    return TechnicalRow(words.audio, original, delivered, differs)
}

private fun subtitlesRow(input: HowItPlaysInput, words: TechnicalDetailsWords): TechnicalRow? {
    if (input.subtitlesOff) {
        return TechnicalRow(
            part = words.how.subtitles,
            original = TechnicalCell(words.how.off),
            delivered = TechnicalCell(words.how.off),
            differs = false,
        )
    }
    val track = input.subtitleTrack
    if (track != null) {
        val origCodec = subtitleCodecName(track.codec)
        val origSource = if (track.beside) words.sidecar else words.inFile
        val deliv = subtitleDeliveryName(input.subtitleDelivery, words)
        val differs = input.subtitleDelivery == "webvtt" && track.codec.lowercase() != "webvtt"
        return TechnicalRow(
            part = words.how.subtitles,
            original = TechnicalCell(origCodec, origSource),
            delivered = TechnicalCell(deliv),
            differs = differs,
        )
    }
    return null
}

private fun videoCodecName(codec: String?): String? {
    if (codec.isNullOrBlank()) return null
    return VIDEO_CODEC_NAMES[codec.lowercase()] ?: codec
}

private fun subtitleCodecName(codec: String?): String? {
    if (codec.isNullOrBlank()) return null
    return SUBTITLE_CODEC_NAMES[codec.lowercase()] ?: codec
}

private fun subtitleDeliveryName(delivery: String?, words: TechnicalDetailsWords): String? = when (delivery) {
    "webvtt" -> words.webvtt
    "in-file" -> words.inFile
    else -> null
}

private fun dimensions(width: Int?, height: Int?): String? {
    if (width == null || height == null || width <= 0 || height <= 0) return null
    return "$width$TIMES$height"
}

private fun channelsWithLayout(channels: Int?, words: TechnicalDetailsWords): String? {
    if (channels == null || channels <= 0) return null
    val layout = when (channels) {
        6 -> "5.1"
        7 -> "6.1"
        8 -> "7.1"
        else -> null
    }
    return if (layout != null) words.channelsWithLayout(channels, layout) else words.channelsCount(channels)
}

private fun capitalizedChannelWords(channels: Int, words: TechnicalDetailsWords): String = when (channels) {
    1 -> words.monoCap
    2 -> words.stereoCap
    6 -> "5.1"
    7 -> "6.1"
    8 -> "7.1"
    else -> words.channelsCount(channels)
}

private fun joinDots(vararg parts: String?): String? =
    parts.filterNotNull().filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }?.joinToString(MIDDLE_DOT)

private fun <T> differsIfKnown(original: T?, delivered: T?): Boolean =
    original != null && delivered != null && original != delivered
