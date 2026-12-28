@file:OptIn(UnstableApi::class)

package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.TimestampAdjuster
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import androidx.media3.extractor.ts.TsPayloadReader

/** The format of a sound that nothing here reads: listed, never supported and never selected. */
internal const val UNREAD_SOUND = MimeTypes.AUDIO_UNKNOWN

private const val PID_COUNT = 8192
private const val REGISTRATION_DESCRIPTOR = 0x05.toByte()

// The registrations of private data that is sound Media3 has no reader for: SMPTE 302M and Opus.
private val UNREAD_REGISTRATIONS = setOf("BSSD", "Opus")

// The stream types Media3 takes for sound.
private val SOUND_TYPES = setOf(
    TsExtractor.TS_STREAM_TYPE_MPA,
    TsExtractor.TS_STREAM_TYPE_MPA_LSF,
    TsExtractor.TS_STREAM_TYPE_AAC_ADTS,
    TsExtractor.TS_STREAM_TYPE_AAC_LATM,
    TsExtractor.TS_STREAM_TYPE_AC3,
    TsExtractor.TS_STREAM_TYPE_E_AC3,
    TsExtractor.TS_STREAM_TYPE_AC4,
    TsExtractor.TS_STREAM_TYPE_HDMV_DTS,
    TsExtractor.TS_STREAM_TYPE_DTS,
    TsExtractor.TS_STREAM_TYPE_DTS_HD,
    TsExtractor.TS_STREAM_TYPE_DTS_UHD,
    TsExtractor.TS_STREAM_TYPE_MHAS,
)

/**
 * Media3's MPEG-TS reader, built as its default factory builds it, but numbering each sound by its place among the
 * sounds of the program table: its format id is "place/PID". Media3 alone writes "program/PID" and lists sounds by
 * PID, which isn't the order the server counts them in. A sound it can't read is listed too, so it holds its place.
 */
internal fun placedTsExtractor() = TsExtractor(
    TsExtractor.MODE_SINGLE_PMT,
    0,
    DefaultSubtitleParserFactory(),
    TimestampAdjuster(0),
    PlacedSounds(DefaultTsPayloadReaderFactory()),
    TsExtractor.DEFAULT_TIMESTAMP_SEARCH_BYTES,
)

// Counts one file's sounds, so each extractor has its own.
private class PlacedSounds(private val media3: TsPayloadReader.Factory) : TsPayloadReader.Factory {
    private var sounds = 0

    override fun createInitialPayloadReaders() = media3.createInitialPayloadReaders()

    // Media3 asks for one reader for each entry of the program table, in the table's order.
    override fun createPayloadReader(streamType: Int, esInfo: TsPayloadReader.EsInfo): TsPayloadReader? {
        val reader = media3.createPayloadReader(streamType, esInfo)
        if (streamType !in SOUND_TYPES && registrationOf(esInfo.descriptorBytes) !in UNREAD_REGISTRATIONS) return reader
        return PlacedSound(sounds++, reader ?: UnreadSound(esInfo.language))
    }
}

// The track keeps the id Media3 gives it, its PID; only the program's number in the format id gives way to the place.
// Not being a PesReader, it isn't flushed at the file's end: a last frame sent without a packet length can be lost.
private class PlacedSound(private val place: Int, private val reader: TsPayloadReader) : TsPayloadReader by reader {
    override fun init(adjuster: TimestampAdjuster, output: ExtractorOutput, ids: TsPayloadReader.TrackIdGenerator) {
        ids.generateNewId()
        reader.init(adjuster, output, TsPayloadReader.TrackIdGenerator(place, ids.trackId, PID_COUNT))
    }
}

private class UnreadSound(private val language: String?) : TsPayloadReader {
    override fun init(adjuster: TimestampAdjuster, output: ExtractorOutput, ids: TsPayloadReader.TrackIdGenerator) {
        ids.generateNewId()
        val format = Format.Builder().setId(ids.formatId).setSampleMimeType(UNREAD_SOUND).setLanguage(language).build()
        output.track(ids.trackId, C.TRACK_TYPE_AUDIO).format(format)
    }

    override fun seek() = Unit

    override fun consume(data: ParsableByteArray, flags: Int) = Unit
}

// A descriptor is its tag, its length and that many bytes; a registration's first four name the format.
private fun registrationOf(descriptors: ByteArray): String? {
    var at = 0
    while (at + 1 < descriptors.size) {
        val length = descriptors[at + 1].toInt() and 0xFF
        val named = descriptors[at] == REGISTRATION_DESCRIPTOR && length >= 4 && at + 6 <= descriptors.size
        if (named) return String(descriptors, at + 2, 4, Charsets.US_ASCII)
        at += 2 + length
    }
    return null
}
