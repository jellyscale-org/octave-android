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
