package dev.octave.tv.player

import dev.octave.contract.Track

// A sound track picked, now or for an earlier play, that couldn't play on this TV, and the one that plays instead, if
// known. Each fall back is its own, so a second replaces the first even between the same two tracks.
internal class FellBack(val picked: Track, val previous: Track? = null)

// None when no failed track is named. `previous` is null when Octave doesn't know which track played before.
internal fun audioFallback(audio: ServerAudio, failed: Track?, playingId: String?): FellBack? {
    failed ?: return null
    val previous = playingId?.let { id -> audio.tracks.firstOrNull { it.id == id } }
    return FellBack(failed, previous)
}
