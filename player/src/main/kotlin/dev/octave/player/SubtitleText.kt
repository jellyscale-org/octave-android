package dev.octave.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Consumer
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleExtractor
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.webvtt.WebvttParser

/**
 * WebVTT [text] handed in with the media, already loaded, shown as one more subtitle track: choose it with
 * [SubtitleChoice.Text]. Its cues move by [shiftMs] onto the media's clock. It is read from memory, so it can't fail to
 * load and stop the film.
 */
class SubtitleText(val text: String, val shiftMs: Long = 0) {
    override fun toString(): String = "SubtitleText(shiftMs=$shiftMs)"
}

private const val TEXT_ID = "octave-text"

// The signature line of a WebVTT file: an optional byte order mark, WEBVTT, and nothing after it but a space or a tab
// and any text, up to the line's end (https://www.w3.org/TR/webvtt1/#file-structure). Media3 1.11.1 checks only that
// the first line starts with WEBVTT (WebvttParserUtil.isWebvttHeaderLine).
private val SIGNATURE = Regex("^\uFEFF?WEBVTT([ \t][^\r\n]*)?(\r\n|\r|\n|$)")

// The blank line that ends the signature and any header lines after it.
private val HEADER_END = Regex("(\r\n|\r|\n)[ \t]*(\r\n|\r|\n)")

/**
 * Whether [text] is a WebVTT file the player can show: it starts with the format's signature line, Media3's parser
 * reads it whole, and a file with anything after its header holds at least one cue. A file of no cues at all is
 * WebVTT, with nothing to show.
 */
@OptIn(UnstableApi::class)
fun readableWebVtt(text: String): Boolean {
    if (SIGNATURE.matchAt(text, 0) == null) return false
    var cues = 0
    val bytes = text.toByteArray(Charsets.UTF_8)
    val read = runCatching { WebvttParser().parse(bytes, SubtitleParser.OutputOptions.allCues()) { cues += 1 } }
    if (read.isFailure) return false
    val body = HEADER_END.find(text)?.let { text.substring(it.range.last + 1) }.orEmpty()
    return cues > 0 || body.isBlank()
}

// Merged after the film, the text's source is the second: Media3 puts each source's place before its tracks' ids
// (MergingMediaPeriod.onPrepared in Media3 1.11.1).
internal const val MERGED_TEXT_ID = "1:$TEXT_ID"
internal const val MERGED_FILM_PREFIX = "0:"

// The film with the text beside it, the way Media3's DefaultMediaSourceFactory side-loads a subtitle: a source that
// reads the text whole and parses it while extracting, merged with the film's.
// (https://developer.android.com/media/media3/exoplayer/media-items#sideloading-subtitle)
@OptIn(UnstableApi::class)
internal fun withText(film: MediaSource, text: SubtitleText?): MediaSource {
    if (text == null) return film
    val bytes = text.text.toByteArray(Charsets.UTF_8)
    val format = Format.Builder().setId(TEXT_ID).setSampleMimeType(MimeTypes.TEXT_VTT).build()
    val parser = ShiftedParser(WebvttParser(), text.shiftMs * 1_000)
    val extractors = ExtractorsFactory { arrayOf(SubtitleExtractor(parser, format)) }
    val source = ProgressiveMediaSource.Factory({ ByteArrayDataSource(bytes) }, extractors)
        .createMediaSource(MediaItem.fromUri(Uri.EMPTY))
    return MergingMediaSource(film, source)
}

// Every cue moved by `shiftUs`. Text that doesn't parse shows nothing: a subtitle must never stop the film.
@OptIn(UnstableApi::class)
private class ShiftedParser(private val parser: SubtitleParser, private val shiftUs: Long) : SubtitleParser {
    override fun parse(
        data: ByteArray,
        offset: Int,
        length: Int,
        outputOptions: SubtitleParser.OutputOptions,
        output: Consumer<CuesWithTiming>,
    ) {
        // The extractor's own filter, after this, keeps only the cues from where the player seeks, on the moved clock.
        val all = SubtitleParser.OutputOptions.allCues()
        runCatching { parser.parse(data, offset, length, all) { cues -> output.accept(moved(cues)) } }
    }

    private fun moved(cues: CuesWithTiming): CuesWithTiming {
        if (cues.startTimeUs == C.TIME_UNSET) return cues
        return CuesWithTiming(cues.cues, cues.startTimeUs + shiftUs, cues.durationUs)
    }

    override fun getCueReplacementBehavior(): Int = parser.cueReplacementBehavior

    override fun reset() = parser.reset()
}
