package dev.octave.tv.player

import dev.octave.catalog.Catalog
import dev.octave.catalog.CatalogResult
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.TitleDetails
import dev.octave.contract.HowSound
import dev.octave.contract.Track
import dev.octave.contract.Version
import dev.octave.contract.decodeIdentity
import dev.octave.player.AudioTrack
import dev.octave.playback.StartedPlayback
import dev.octave.session.SignIns
import dev.octave.tv.library.SignedInCall

// The Audio column of a film from the server: every audio track of the version playing, as getTitle lists them, the
// one known to play checked, and under a track that won't go out as it is, a note saying what the server does.

private const val IDENTITY_PATH = "/api"
private const val CONTRACT_VERSION = "v1"
private const val HLS = "hls"
private const val FILE = "file"
private const val IN_STREAM = "in-stream"
private const val IN_FILE = "in-file"
private const val AS_IT_IS = "as-it-is"
private const val FEWER_CHANNELS = "fewer-channels"

// Each version's audio tracks, by the version's id.
internal typealias TitleSound = Map<String, List<Track>>

// The title's audio tracks, where the server's Play takes an exact track; none where it takes none, or where either
// answer doesn't come. Asked once a viewing, off the main thread.
internal fun titleSound(signIns: SignIns, titleId: String): TitleSound? {
    val call = SignedInCall(signIns)
    if (!takesAudioPick(call)) return null
    val title = (Catalog(call).getTitle(titleId) as? CatalogResult.Ok)?.value ?: return null
    return versionsOf(title).associate { version -> version.id to version.tracks.orEmpty().filter { it.kind == "audio" } }
}

// An app sends audioTrackId only when identity lists it under startPlayback.
private fun takesAudioPick(call: SignedInCall): Boolean {
    val answer = call.get(IDENTITY_PATH, emptyMap()) as? ServerAnswer.Answer ?: return false
    if (answer.status != 200) return false
    val identity = runCatching { decodeIdentity(answer.body) }.getOrNull() ?: return false
    val served = identity.versions.firstOrNull { it.version == CONTRACT_VERSION } ?: return false
    return served.optionalFields?.get("startPlayback")?.contains("audioTrackId") == true
}

private fun versionsOf(title: TitleDetails): List<Version> = when (title) {
    is TitleDetails.Film -> title.details.versions
    is TitleDetails.Episode -> title.details.versions
    is TitleDetails.Show, is TitleDetails.Season -> emptyList()
}

// What the column shows: the version's tracks, the playback playing, and the track last picked that the server
// couldn't send.
internal data class ServerAudio(val tracks: List<Track>, val playback: StartedPlayback, val refusedId: String? = null) {
    // The track's place among the file's sound tracks, where the player can switch to it itself.
    fun inFileOrder(trackId: String): Int? {
        if (playback.delivery != FILE) return null
        val sent = playback.audio.firstOrNull { it.trackId == trackId && it.delivery == IN_FILE } ?: return null
        return sent.fileOrder
    }
}

// Why a track's row carries a note.
internal sealed interface AudioNote {
    data object Unavailable : AudioNote

    // The playing track's sound, as the server converts it: `from` is the film's own track.
    data class Converted(val from: Track, val sound: HowSound, val fewerChannels: Boolean) : AudioNote
}

// The track that plays, read only from the player of this playback's link: with hls the one the stream carries, and
// with a file the one the player has selected, by its place among the file's sound tracks. None until that is known.
internal fun playingTrackId(audio: ServerAudio, playerLink: String?, playerTracks: List<AudioTrack>): String? {
    if (playerLink != audio.playback.link.url) return null
    val sent = audio.playback.audio
    if (audio.playback.delivery == HLS) return sent.singleOrNull { it.delivery == IN_STREAM }?.trackId
    val order = playerTracks.indexOfFirst { it.selected }.takeIf { it >= 0 } ?: return null
    return sent.firstOrNull { it.delivery == IN_FILE && it.fileOrder == order }?.trackId
}

internal fun serverAudioRows(audio: ServerAudio, playingId: String?): List<TrackRow> = audio.tracks.map { track ->
    TrackRow.ServerAudio(track, inUse = track.id == playingId, note = noteFor(track, audio, playingId))
}

private fun noteFor(track: Track, audio: ServerAudio, playingId: String?): AudioNote? {
    if (track.id == audio.refusedId) return AudioNote.Unavailable
    if (track.id != playingId) return null
    val how = audio.playback.how
    if (how.sound.sent == AS_IT_IS) return null
    return AudioNote.Converted(track, how.sound, FEWER_CHANNELS in how.why)
}
