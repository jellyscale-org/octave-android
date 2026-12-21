package dev.octave.tv.player

import dev.octave.contract.Track

// A sound track switched to in the file that couldn't play on this TV, and the one that plays again. Each fall back is
// its own, so a second replaces the first even between the same two tracks.
internal class FellBack(val picked: Track, val previous: Track)

// None unless both tracks are known: a switch that went back for another reason names no failed track, and one that went
// back to a track not known for sure has nothing to say it plays.
internal fun audioFallback(audio: ServerAudio, failed: Track?, playingId: String?): FellBack? {
    failed ?: return null
    val previous = audio.tracks.firstOrNull { it.id == playingId } ?: return null
    return FellBack(failed, previous)
}
