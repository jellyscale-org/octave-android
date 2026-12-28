package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.CuesWithTiming
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.webvtt.WebvttParser

/**
 * Text subtitles read into the lines they show at each moment, their cues moved by a shift onto the media's clock. Hand
 * them over with [VideoPlayer.setSubtitleText]; [readSubtitleText] makes one.
 */
@OptIn(UnstableApi::class)
class SubtitleText internal constructor(private val moments: List<CuesWithTiming>, private val shiftMs: Long) {
    /** The same lines, their cues moved by [shiftMs] instead. */
    fun placedAt(shiftMs: Long) = SubtitleText(moments, shiftMs)

    /** The lines showing at [positionMs] on the media's clock. */
    internal fun at(positionMs: Long): List<Cue> {
        val moment = moments.getOrNull(lastStarted(positionMs)) ?: return emptyList()
        return if (positionMs < endOf(moment)) moment.cues else emptyList()
    }

    /** When after [positionMs] the lines next change, or null when they never do. */
    fun nextChangeAfter(positionMs: Long): Long? {
        val last = lastStarted(positionMs)
        val showing = moments.getOrNull(last)?.let(::endOf)?.takeIf { it > positionMs }
        return showing ?: moments.getOrNull(last + 1)?.let(::startOf)
    }

    // The moments are in order and apart, so the one that may show is the last to have started. A long film's signs run
    // to tens of thousands, so it is searched for, not walked to.
    private fun lastStarted(positionMs: Long): Int {
        val found = moments.binarySearchBy((positionMs - shiftMs) * 1_000) { it.startTimeUs }
        return if (found >= 0) found else -found - 2
    }

    private fun startOf(moment: CuesWithTiming) = moment.startTimeUs / 1_000 + shiftMs

    private fun endOf(moment: CuesWithTiming) = moment.endTimeUs / 1_000 + shiftMs
}

// The signature line of a WebVTT file: an optional byte order mark, WEBVTT, and nothing after it but a space or a tab
// and any text, up to the line's end (https://www.w3.org/TR/webvtt1/#file-structure). Media3 1.11.1 checks only that
// the first line starts with WEBVTT (WebvttParserUtil.isWebvttHeaderLine).
private val SIGNATURE = Regex("^\uFEFF?WEBVTT([ \t][^\r\n]*)?(\r\n|\r|\n|$)")

// The blank line that ends the signature and any header lines after it.
private val HEADER_END = Regex("(\r\n|\r|\n)[ \t]*(\r\n|\r|\n)")

/**
 * The WebVTT file [text] with its cues moved by [shiftMs], or null when the player can't show it: it must start with
 * the format's signature line, Media3's parser must read it whole, and a file with anything after its header must hold
 * at least one cue. A file of no cues at all is WebVTT, with nothing to show. A large file takes a while: call this off
 * the main thread.
 */
// shortcut: Media3 1.11.1 scans every cue for each moment (WebvttSubtitle.getCues), so tens of thousands of cues take
// seconds to read. Read the cues into moments here if a real track is found slow.
@OptIn(UnstableApi::class)
fun readSubtitleText(text: String, shiftMs: Long = 0): SubtitleText? {
    if (SIGNATURE.matchAt(text, 0) == null) return null
    val moments = mutableListOf<CuesWithTiming>()
    val bytes = text.toByteArray(Charsets.UTF_8)
    val read = runCatching { WebvttParser().parse(bytes, SubtitleParser.OutputOptions.allCues()) { moments += it } }
    if (read.isFailure) return null
    val body = HEADER_END.find(text)?.let { text.substring(it.range.last + 1) }.orEmpty()
    if (moments.isEmpty() && body.isNotBlank()) return null
    return SubtitleText(moments, shiftMs)
}
