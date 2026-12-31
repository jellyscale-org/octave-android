package dev.octave.playback

import dev.octave.contract.Playback
import dev.octave.contract.Track
import dev.octave.contract.TrackDelivery
import dev.octave.contract.baseLanguage
import dev.octave.session.ServerAddress

/**
 * The track of signs and foreign words that shows by itself over [soundId], or over the version's default sound where
 * that is null: a forced track in the sound's language, text before pictures. None over sound in no known language, and
 * never one that isn't picked for the viewer: a commentary's, a text copy, a file beside the film, or one [shows] says
 * this device can't draw.
 */
internal fun signsOver(tracks: List<Track>, soundId: String?, shows: (Track) -> Boolean): Track? {
    val sound = tracks.firstOrNull { it.kind == "audio" && if (soundId == null) it.default else it.id == soundId }
    val language = sound?.language?.let(::baseLanguage) ?: return null
    return tracks
        .filter { it.kind == "subtitle" && it.forced && it.language?.let(::baseLanguage) == language }
        .filterNot { it.commentary || it.beside || it.derivedFrom != null }
        .filter(shows)
        .minByOrNull { !it.text }
}

// The title's tracks as one viewing has heard them, and the signs that didn't play in it, which aren't tried again.
internal class Signs(
    private val languages: ViewerLanguages?,
    private val server: ServerAddress,
    private val drawsPictures: () -> Boolean,
) {
    private val heard = mutableMapOf<String, List<Track>>()
    private val leftOut = mutableSetOf<String>()

    // The last playback heard: a later Play of its version knows the sound and the tracks before it asks.
    var lastHeard: Playback? = null
        private set

    /** Every track of the version [playback] plays, empty where the server didn't say in time. */
    fun hear(playback: Playback): List<Track> {
        lastHeard = playback
        heard[playback.versionId]?.let { return it }
        val tracks = languages?.tracks(playback.versionId) ?: return emptyList()
        heard[playback.versionId] = tracks
        return tracks
    }

    fun leaveOut(trackId: String) {
        leftOut += trackId
    }

    /** The signs over [playback] while [soundId] plays; where that is null, the sound its stream carries, or the default. */
    fun over(playback: Playback, soundId: String?): Track? {
        val playing = soundId ?: playback.audio.singleOrNull { it.delivery == "in-stream" || it.delivery == "separate-stream" }?.trackId
        val track = signsOver(heard[playback.versionId].orEmpty(), playing) {
            !cannotShow(it, playback.delivery, playback.subtitles, drawsPictures())
        }
        return track?.takeUnless { it.id in leftOut }
    }

    /** How [playback]'s answer already delivers [trackId], for the player to show with no Play naming it. */
    fun delivered(playback: Playback, trackId: String): PickedSubtitle? {
        val link = linkOf(playback, server) ?: return null
        return pickedSubtitleOf(playback, server, link, trackId)
    }

    /**
     * The signs for a Play asking `tracks` of the version [last] played to name. None where the subtitles it asks for by
     * language may be there, as those come first, or where the signs come without being named.
     */
    fun toName(last: Playback, tracks: AskedTracks): String? {
        val wanted = tracks.subtitleLanguage
        if (wanted != null && speaks(last, wanted)) return null
        val track = over(last, tracks.audioTrackId ?: last.selectedAudioTrackId) ?: return null
        val shows = delivered(last, track.id)
        return track.id.takeIf { shows == null || shows is PickedSubtitle.Text }
    }

    // Whether a Play's subtitle language could pick a track of the version [last] played. The server's hint skips
    // commentary, copies of another track, text files beside the film and pictures this device can't draw. A device
    // that draws pictures may be sent any of them, whatever its player shows.
    private fun speaks(last: Playback, language: String): Boolean =
        heard[last.versionId].orEmpty()
            .filter { it.kind == "subtitle" && it.language?.let(::baseLanguage) == baseLanguage(language) }
            .filterNot { it.commentary || it.derivedFrom != null || (it.beside && it.text) }
            .any { it.text || drawsPictures() || !cannotShow(it, last.delivery, last.subtitles, drawsPictures = false) }
}

/**
 * Whether this device can't draw [track] over a film sent as [delivery]: the server says the player can't show it, or
 * it is pictures on a stream and Play was not told that this device draws those beside the film.
 */
fun cannotShow(track: Track, delivery: String, deliveries: List<TrackDelivery>, drawsPictures: Boolean): Boolean {
    val sent = deliveries.firstOrNull { it.trackId == track.id }
    if (sent?.delivery == "unavailable" && sent.reason == "player-cannot-show") return true
    if (track.text || delivery == "file") return false
    return !drawsPictures
}
