package dev.octave.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.extractor.ts.TsExtractor

// Matroska's TrackEntry element.
private const val TRACK_ENTRY = 0xAE
private const val NANOSECONDS_PER_SECOND = 1_000_000_000f
private val SANE_RATES = 1f..240f

/**
 * Media3's own file readers, with its Matroska reader swapped for one that keeps the frame rate the file states, and
 * its MPEG-TS reader for one that numbers each sound by its place in the program table.
 */
@OptIn(UnstableApi::class)
internal object Extractors : ExtractorsFactory {
    override fun createExtractors(): Array<Extractor> = createExtractors(Uri.EMPTY, emptyMap())

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        DefaultExtractorsFactory().createExtractors(uri, responseHeaders)
            .map(::swapped)
            .toTypedArray()

    private fun swapped(extractor: Extractor): Extractor = when (extractor) {
        is MatroskaExtractor -> RatedMatroskaExtractor()
        is TsExtractor -> placedTsExtractor()
        else -> extractor
    }
}

/**
 * Media3 1.11.1 workaround: `MatroskaExtractor` times a video track's frames by the track's default frame duration
 * but leaves `Format.frameRate` unset, so this sets that duration as the frame rate when none is present.
 * Built as Media3's default factory builds its Matroska reader; remove when Media3 populates `frameRate`.
 */
@OptIn(UnstableApi::class)
private class RatedMatroskaExtractor : MatroskaExtractor(DefaultSubtitleParserFactory(), 0) {
    override fun endMasterElement(id: Int) {
        if (id != TRACK_ENTRY) return super.endMasterElement(id)
        val track = getCurrentTrack(id)
        super.endMasterElement(id)
        // The reader hands the format on only once all the tracks are read.
        // Kotlin reads Media3's annotation as never null, but a track in an unsupported format has none.
        val format: Format = (track.format as Format?) ?: return
        if (track.type != C.TRACK_TYPE_VIDEO || format.frameRate > 0f) return
        val rate = statedFrameRate(track.defaultSampleDurationNs) ?: return
        track.format = format.buildUpon().setFrameRate(rate).build()
    }
}

/** The rate a frame duration in nanoseconds states; null where none is stated or a broken file states an absurd one. */
internal fun statedFrameRate(frameNs: Int): Float? {
    if (frameNs <= 0) return null
    return (NANOSECONDS_PER_SECOND / frameNs).takeIf { it in SANE_RATES }
}
