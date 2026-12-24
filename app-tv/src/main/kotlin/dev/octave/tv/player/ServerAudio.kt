package dev.octave.tv.player

import dev.octave.catalog.Catalog
import dev.octave.catalog.CatalogResult
import dev.octave.catalog.ServerAnswer
import dev.octave.catalog.TitleDetails
import dev.octave.contract.HowSound
import dev.octave.contract.Picture
import dev.octave.contract.Track
import dev.octave.contract.Version
import dev.octave.contract.decodeIdentity
import dev.octave.player.AudioTrack
import dev.octave.playback.StartedPlayback
import dev.octave.session.SignIns
import dev.octave.tv.library.SignedInCall

// The Audio column of a film from the server: every audio track of the version playing, as getTitle lists them, the
// one known to play checked, and under a track that loses sound, a terse note saying what plays.

private const val IDENTITY_PATH = "/api"
private const val CONTRACT_VERSION = "v1"
private const val HLS = "hls"
private const val FILE = "file"
private const val IN_STREAM = "in-stream"
private const val IN_FILE = "in-file"
private const val AS_IT_IS = "as-it-is"
private const val FEWER_CHANNELS = "fewer-channels"
private const val STEREO = 2

// The Dolby and DTS formats the TV passes to its output as a bitstream.
private val PASSTHROUGH_CODECS = setOf("ac3", "eac3", "truehd", "dts")

// Each version's tracks of one kind, by the version's id.
internal typealias VersionTracks = Map<String, List<Track>>

// Which of the title's tracks the server takes a pick of but didn't send: the audio alone, or subtitles and audio.
internal enum class UnloadedTracks { Audio, Both }

// The title's audio and subtitle tracks, each kind where the server's Play takes an exact track of it; none of a kind
// where it takes none. `allAudio`, `allSubtitles` and `pictures` hold every version's tracks and pictures from getTitle
// for How it plays. `unloaded`: the kinds it takes whose tracks didn't come.
internal class TitleTracks(
    val audio: VersionTracks?,
    val subtitles: VersionTracks?,
    val unloaded: UnloadedTracks? = null,
    val allAudio: VersionTracks = emptyMap(),
    val allSubtitles: VersionTracks = emptyMap(),
    val pictures: Map<String, Picture?> = emptyMap(),
)

// Asked once a viewing, and again at Try again, off the main thread. Identity that doesn't answer leaves both kinds
// unloaded; one that answers without either pick leaves the columns to the player's own tracks, and its title is
// still read for How it plays.
internal fun titleTracks(signIns: SignIns, titleId: String): TitleTracks {
    val call = SignedInCall(signIns)
    val picks = startPlaybackPicks(call) ?: return TitleTracks(null, null, UnloadedTracks.Both)
    val takesAudio = AUDIO_PICK in picks
    val takesSubtitles = SUBTITLE_PICK in picks
    val title = (Catalog(call).getTitle(titleId) as? CatalogResult.Ok)?.value
        ?: return TitleTracks(null, null, unloadedOf(takesAudio, takesSubtitles))
    val versions = versionsOf(title)
    val audioTracks = versions.tracksOf("audio")
    val subtitleTracks = versions.tracksOf("subtitle")
    return TitleTracks(
        audio = audioTracks.takeIf { takesAudio },
        subtitles = subtitleTracks.takeIf { takesSubtitles },
        allAudio = audioTracks,
        allSubtitles = subtitleTracks,
        pictures = versions.associate { it.id to it.picture },
    )
}

private const val AUDIO_PICK = "audioTrackId"
private const val SUBTITLE_PICK = "subtitleTrackId"
private const val NOT_FOUND = 404

// shortcut: subtitles alone that didn't load have no designed message, so their column keeps the player's own tracks.
private fun unloadedOf(audio: Boolean, subtitles: Boolean): UnloadedTracks? = when {
    audio && subtitles -> UnloadedTracks.Both
    audio -> UnloadedTracks.Audio
    else -> null
}

// An app sends audioTrackId or subtitleTrackId only when identity lists it under startPlayback. A server with no
// identity at all takes neither. None where identity doesn't answer, fails, or answers in a way that can't be read.
internal fun startPlaybackPicks(call: SignedInCall): List<String>? {
    val answer = call.get(IDENTITY_PATH, emptyMap()) as? ServerAnswer.Answer ?: return null
    if (answer.status == NOT_FOUND) return emptyList()
    if (answer.status != 200) return null
    val identity = runCatching { decodeIdentity(answer.body) }.getOrNull() ?: return null
    val served = identity.versions.firstOrNull { it.version == CONTRACT_VERSION } ?: return emptyList()
    return served.optionalFields?.get("startPlayback").orEmpty()
}

internal fun List<Version>.tracksOf(kind: String): VersionTracks =
    associate { version -> version.id to version.tracks.orEmpty().filter { it.kind == kind } }

internal fun versionsOf(title: TitleDetails): List<Version> = when (title) {
    is TitleDetails.Film -> title.details.versions
    is TitleDetails.Episode -> title.details.versions
    is TitleDetails.Show, is TitleDetails.Season -> emptyList()
}

// What the column shows: the version's tracks, the playback playing, and the track last picked that the server
// couldn't send. `restarting`: the server ended the playback and a new one is asked, so nothing is known to play.
// `tvSound`: what this TV does with each format, for the notes before choosing; none until it is read.
// `switchedInFile`: the viewer has switched tracks inside this playback's file since its Play answered.
// `failedIds`: the tracks switched to in the file that couldn't play on this TV.
internal data class ServerAudio(
    val tracks: List<Track>,
    val playback: StartedPlayback,
    val refusedId: String? = null,
    val restarting: Boolean = false,
    val tvSound: TvSound? = null,
    val switchedInFile: Boolean = false,
    val failedIds: Set<String> = emptySet(),
) {
    // Whether the track is in the file playing, for the player to switch to itself.
    fun inFile(trackId: String): Boolean =
        playback.delivery == FILE && playback.audio.any { it.trackId == trackId && it.delivery == IN_FILE }

    // The player's own track for the server's track in the file; none where which one it is isn't known for sure.
    fun playerTrack(trackId: String, playerTracks: List<AudioTrack>): AudioTrack? {
        if (!inFile(trackId)) return null
        val order = playback.audio.first { it.trackId == trackId }.fileOrder ?: return null
        return fileTracks(playerTracks)?.getOrNull(order)
    }

    // The server's track for the player's own track in the file; none where which one it is isn't known for sure.
    fun trackOf(playerTrackId: String, playerTracks: List<AudioTrack>): Track? =
        tracks.firstOrNull { playerTrack(it.id, playerTracks)?.id == playerTrackId }

    // The track the Play answer names; none for one named by the profile's language that is in the file, where the
    // player lists its tracks and can't be switched to it, as the player then plays the file's own.
    fun named(playerTracks: List<AudioTrack>): String? {
        val id = playback.selectedAudioTrackId ?: return null
        val byLanguage = playback.askedAudioLanguage != null
        if (byLanguage && cannotSwitch(this, id, playerTracks)) return null
        return id
    }

    // The Play answer names no track, and the player's own can't be matched to the file's: which plays isn't known,
    // and none could be switched to.
    fun unmatched(playerTracks: List<AudioTrack>): Boolean {
        if (named(playerTracks) != null || playerTracks.isEmpty()) return false
        if (playback.delivery != FILE || playback.audio.none { it.delivery == IN_FILE }) return false
        return fileTracks(playerTracks) == null
    }

    // The player's sound tracks in the file's order, matched one to one with the sound tracks the server lists in the
    // file. Media3 leaves out a track it can't read and lists the rest by the renderer that plays them, not by the
    // file: a track the bundled decoder plays comes after the ones the device plays. So the match holds only when the
    // player lists as many as the server and each carries its own number in the file, and it sorts them by that number.
    // A track left out, or one without a number or sharing one, leaves the match unknown.
    private fun fileTracks(playerTracks: List<AudioTrack>): List<AudioTrack>? {
        if (playback.delivery != FILE) return null
        if (playerTracks.size != playback.audio.count { it.fileOrder != null }) return null
        val numbered = playerTracks.map { (it.fileId?.toIntOrNull() ?: return null) to it }.sortedBy { it.first }
        if (numbered.zipWithNext().any { (one, next) -> next.first == one.first }) return null
        return numbered.map { it.second }
    }

    // The server's track the player has selected in the file.
    fun selectedInFile(playerTracks: List<AudioTrack>): String? {
        val order = fileTracks(playerTracks)?.indexOfFirst { it.selected }?.takeIf { it >= 0 } ?: return null
        return playback.audio.firstOrNull { it.delivery == IN_FILE && it.fileOrder == order }?.trackId
    }
}

// Why a track's row carries a note.
internal sealed interface AudioNote {
    // The server refused the pick, or the player can't switch to it in the file.
    data object Unavailable : AudioNote

    // The player switched to the track in the file, and it couldn't play on this TV. It can be chosen again.
    data object CouldNotPlayHere : AudioNote

    // The TV's output doesn't take the track, so the TV decodes it here.
    data class Decoded(val track: Track) : AudioNote

    // The player never passes the track to the output, whatever the output takes, so Octave decodes it here.
    data class DecodedByOctave(val track: Track) : AudioNote

    // The TV has no decoder for the track's format, so the server converts the sound.
    data class ServerConverts(val track: Track) : AudioNote

    // The track leaves the TV as a bitstream, for a sound system to decode.
    data class SentAsItIs(val track: Track) : AudioNote

    // The playing track's sound, as the server converts it: `from` is the film's own track.
    data class Converted(val from: Track, val sound: HowSound, val fewerChannels: Boolean) : AudioNote
}

// The track that plays, once the player of this playback's link is open: the one the Play answer names, unless the
// viewer has switched inside the file since. Where the answer names none, or the viewer switched, the player says: with
// hls the one the stream carries, and with a file the one the player has selected, matched to the file's tracks. None
// until that is known for sure.
internal fun playingTrackId(audio: ServerAudio, playerLink: String?, playerTracks: List<AudioTrack>): String? {
    if (audio.restarting || playerLink != audio.playback.link.url) return null
    val named = audio.named(playerTracks).takeUnless { audio.switchedInFile }
    if (named != null) return named
    if (audio.playback.delivery == HLS) return audio.playback.audio.singleOrNull { it.delivery == IN_STREAM }?.trackId
    return audio.selectedInFile(playerTracks)
}

// `bitstream`: the player says it hands the sound playing to the output as it is, for a sound system to decode. A
// track in the file that the player's own tracks can't be matched to can't be chosen: a new Play would send the same
// file, and nothing would switch. The track playing is never one of them.
internal fun serverAudioRows(
    audio: ServerAudio,
    playingId: String?,
    bitstream: Boolean,
    playerTracks: List<AudioTrack>,
): List<TrackRow> = audio.tracks.map { track ->
    val inUse = track.id == playingId
    if (!inUse && cannotSwitch(audio, track.id, playerTracks)) {
        return@map TrackRow.ServerAudio(track, inUse = false, note = AudioNote.Unavailable, choosable = false)
    }
    TrackRow.ServerAudio(track, inUse, note = noteFor(track, audio, playingId, bitstream))
}

// Only once the player has listed its tracks: before that, nothing is known either way.
private fun cannotSwitch(audio: ServerAudio, trackId: String, playerTracks: List<AudioTrack>): Boolean =
    playerTracks.isNotEmpty() && audio.inFile(trackId) && audio.playerTrack(trackId, playerTracks) == null

private fun noteFor(track: Track, audio: ServerAudio, playingId: String?, bitstream: Boolean): AudioNote? {
    if (track.id == audio.refusedId) return AudioNote.Unavailable
    if (track.id in audio.failedIds) return AudioNote.CouldNotPlayHere
    val before = beforeChoosing(track, audio.tvSound)
    if (track.id != playingId) return before
    return playingNote(track, audio, bitstream) ?: before
}

// The playing track says its outcome: converted, with what is lost, or, where the TV passes a Dolby or DTS track
// to the output as a bitstream, that it may not be heard. Stereo, mono, audio-description and decoded tracks carry
// no passthrough hint: decoded sound leaves the TV as sound.
private fun playingNote(track: Track, audio: ServerAudio, bitstream: Boolean): AudioNote? {
    val how = audio.playback.how
    if (how.sound.sent != AS_IT_IS) return AudioNote.Converted(track, how.sound, FEWER_CHANNELS in how.why)
    if (!bitstream) return null
    if (track.codec !in PASSTHROUGH_CODECS) return null
    if (track.audioDescription) return null
    if ((track.channels ?: 0) <= STEREO) return null
    return AudioNote.SentAsItIs(track)
}

// Before choosing, a note says only an outcome already known, and nothing for a track that goes out as it is or
// plays here without loss. None until this TV's sound output is read: the app then claims nothing.
private fun beforeChoosing(track: Track, tvSound: TvSound?): AudioNote? {
    tvSound ?: return null
    if (tvSound.passesThrough(track)) return null
    if (tvSound.needsOctavesDecoder(track)) return AudioNote.DecodedByOctave(track)
    if (tvSound.decodesHere(track)) return AudioNote.Decoded(track)
    if (tvSound.plays(track)) return null
    return AudioNote.ServerConverts(track)
}
