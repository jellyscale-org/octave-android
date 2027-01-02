package dev.octave.playback

import dev.octave.contract.TrackPicks
import dev.octave.contract.TrackPicksRequest
import dev.octave.contract.decodeTrackPicks
import dev.octave.contract.encodeTrackPicksRequest

/** What the viewer picked in the player, to be kept for the next play. */
sealed interface TrackPick {
    data class Sound(val trackId: String) : TrackPick

    data class Subtitles(val trackId: String) : TrackPick

    data object SubtitlesOff : TrackPick
}

/**
 * The sound and subtitles the profile keeps for a film or a show, by [titleId]. The server applies them to each Play.
 *
 * A save replaces the whole choice, so each reads what is kept first and changes only its own part. The calls block,
 * and belong on one thread, in the order the viewer picked.
 */
class KeptTracks(private val calls: PlaybackCalls, titleId: String) {
    private val path = trackPicksPath(titleId)

    // The sound last saved here, and the one it replaced.
    private var replaced: Pair<String, String?>? = null

    /**
     * Keeps [pick] with the rest of the choice. False where the server didn't keep it, as it keeps no commentary for a
     * film, and where what is kept couldn't be read, as a save would then drop the rest.
     */
    fun keep(pick: TrackPick): Boolean {
        if (pick is TrackPick.Sound) replaced = null
        val before = picksOf(calls.get(path)) ?: return false
        if (pick is TrackPick.Sound && pick.trackId != before.audioTrackId) replaced = pick.trackId to before.audioTrackId
        return save(before.with(pick))?.holds(pick) == true
    }

    /** The sound last kept couldn't play here, so the one kept before it is kept again. */
    fun takeBackSound() {
        val (failed, earlier) = replaced ?: return
        replaced = null
        val now = picksOf(calls.get(path)) ?: return
        if (now.audioTrackId == failed) save(now.copy(audioTrackId = earlier))
    }

    private fun save(picks: TrackPicks): TrackPicks? {
        val request = TrackPicksRequest(picks.audioTrackId, picks.subtitleTrackId, picks.subtitlesOff)
        return picksOf(calls.put(path, encodeTrackPicksRequest(request)))
    }
}

private fun TrackPicks.with(pick: TrackPick): TrackPicks = when (pick) {
    is TrackPick.Sound -> copy(audioTrackId = pick.trackId)
    is TrackPick.Subtitles -> copy(subtitleTrackId = pick.trackId, subtitlesOff = false)
    TrackPick.SubtitlesOff -> copy(subtitleTrackId = null, subtitlesOff = true)
}

private fun TrackPicks.holds(pick: TrackPick): Boolean = when (pick) {
    is TrackPick.Sound -> audioTrackId == pick.trackId
    is TrackPick.Subtitles -> subtitleTrackId == pick.trackId
    TrackPick.SubtitlesOff -> subtitlesOff
}

private fun picksOf(answer: ServerAnswer): TrackPicks? {
    if (answer !is ServerAnswer.Answer || answer.status != 200) return null
    return try {
        decodeTrackPicks(answer.body)
    } catch (error: IllegalArgumentException) {
        null
    }
}
