package dev.octave.tv.player

import dev.octave.catalog.TitleDetails
import dev.octave.contract.Chapter
import dev.octave.contract.HowSound
import dev.octave.contract.Picture
import dev.octave.contract.Track
import dev.octave.contract.Version
import dev.octave.player.AudioTrack
import dev.octave.playback.StartedPlayback

// The Audio column of a film from the server: every audio track of the version playing, as getTitle lists them, the
// one known to play checked, and under a track that loses sound, a terse note saying what plays.

private const val HLS = "hls"
private const val FILE = "file"
private const val IN_STREAM = "in-stream"
private const val SEPARATE_STREAM = "separate-stream"
private const val IN_FILE = "in-file"
private const val AS_IT_IS = "as-it-is"
private const val FEWER_CHANNELS = "fewer-channels"
private const val STEREO = 2

private const val MPEG_TS = "video/mp2t"

// The Dolby and DTS formats the TV passes to its output as a bitstream.
private val PASSTHROUGH_CODECS = setOf("ac3", "eac3", "truehd", "dts")

// Each version's tracks of one kind, by the version's id.
internal typealias VersionTracks = Map<String, List<Track>>

// Every version's audio and subtitle tracks, its picture and its chapters, as getTitle lists them. `unloaded`: they didn't come.
internal class TitleTracks(
    val allAudio: VersionTracks = emptyMap(),
    val allSubtitles: VersionTracks = emptyMap(),
    val pictures: Map<String, Picture?> = emptyMap(),
    val chapters: Map<String, List<Chapter>> = emptyMap(),
    val unloaded: Boolean = false,
)

internal fun titleTracks(title: TitleDetails?): TitleTracks {
    if (title == null) return TitleTracks(unloaded = true)
    val versions = versionsOf(title)
    return TitleTracks(
        allAudio = versions.tracksOf("audio"),
        allSubtitles = versions.tracksOf("subtitle"),
        pictures = versions.associate { it.id to it.picture },
        chapters = versions.associate { it.id to it.chapters.orEmpty() },
    )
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
// `failedIds`: the tracks picked, now or for an earlier play, that couldn't play on this TV.
// `loadingId`: the picked track that has waited long enough for a new Play to say "Loading".
internal data class ServerAudio(
    val tracks: List<Track>,
    val playback: StartedPlayback,
    val refusedId: String? = null,
    val restarting: Boolean = false,
    val tvSound: TvSound? = null,
    val switchedInFile: Boolean = false,
    val failedIds: Set<String> = emptySet(),
    val loadingId: String? = null,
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

    // The player's track it can switch to for the server's track: known for sure, and one this TV plays.
    fun switchableTrack(trackId: String, playerTracks: List<AudioTrack>): AudioTrack? =
        playerTrack(trackId, playerTracks)?.takeIf { it.supported }

    // The server's track for the player's own track in the file; none where which one it is isn't known for sure.
    fun trackOf(playerTrackId: String, playerTracks: List<AudioTrack>): Track? =
        tracks.firstOrNull { playerTrack(it.id, playerTracks)?.id == playerTrackId }

    // The server's track whose hlsRenditions[] contains the player's active STABLE-RENDITION-ID.
    fun hlsTrackId(playerTrack: AudioTrack): String? {
        val renditionId = playerTrack.hlsRenditionId ?: return null
        return playback.audio.firstOrNull { sent ->
            sent.delivery == SEPARATE_STREAM && sent.hlsRenditions.orEmpty().any { it.hlsRenditionId == renditionId }
        }?.trackId
    }

    // The track the Play answer names. One in the file counts only once the player has listed its tracks and can be
    // switched to it: until then it may be playing another.
    fun named(playerTracks: List<AudioTrack>): String? = playback.selectedAudioTrackId
        ?.takeUnless { inFile(it) && switchableTrack(it, playerTracks) == null }

    // The player's sound tracks in the file's order, matched one to one with the sound tracks the server lists in the
    // file. Media3 leaves out a track it can't read and lists the rest by the renderer that plays them, not by the
    // file: a track the bundled decoder plays comes after the ones the device plays. So the match holds only when the
    // player lists as many as the server and each carries its own number in the file, and it sorts them by that number.
    // A track left out, or one without a number or sharing one, leaves the match unknown. An MPEG-TS file's numbers are
    // places in its program table, which the server's order is only taken to follow, so what both sides state of a
    // sound must not differ there either.
    private fun fileTracks(playerTracks: List<AudioTrack>): List<AudioTrack>? {
        if (playback.delivery != FILE) return null
        if (playerTracks.size != playback.audio.count { it.fileOrder != null }) return null
        val numbered = playerTracks.map { (it.fileId?.toIntOrNull() ?: return null) to it }.sortedBy { it.first }
        if (numbered.zipWithNext().any { (one, next) -> next.first == one.first }) return null
        val inOrder = numbered.map { it.second }
        if (playback.mimeType == MPEG_TS && anyDiffers(inOrder)) return null
        return inOrder
    }

    private fun anyDiffers(inOrder: List<AudioTrack>): Boolean = playback.audio.any { sent ->
        val player = sent.fileOrder?.let(inOrder::getOrNull) ?: return@any false
        val server = tracks.firstOrNull { it.id == sent.trackId } ?: return@any false
        differ(server, player)
    }

    // The server's track the player has selected in the file.
    fun selectedInFile(playerTracks: List<AudioTrack>): String? {
        val order = fileTracks(playerTracks)?.indexOfFirst { it.selected }?.takeIf { it >= 0 } ?: return null
        return playback.audio.firstOrNull { it.delivery == IN_FILE && it.fileOrder == order }?.trackId
    }
}

// A value one side leaves out says nothing, and neither does the server's 0 channels for a sound it read none of.
private fun differ(server: Track, player: AudioTrack): Boolean =
    differingLanguages(server.language.orEmpty(), player.language.orEmpty()) ||
        differ(server.channels?.takeIf { it > 0 }, player.channels)

// Why a track's row carries a note.
internal sealed interface AudioNote {
    // A pick waiting for a new Play has waited long enough to say so.
    data object Loading : AudioNote

    // The server refused the pick.
    data object Unavailable : AudioNote

    // The track couldn't play on this TV, or the server couldn't send the one kept. It can be chosen again.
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

// The primary-first STABLE-RENDITION-ID values for the server's chosen separate-stream audio track.
internal fun StartedPlayback.selectedAudioRenditionIds(): List<String> {
    val selectedId = selectedAudioTrackId ?: return emptyList()
    return audio.firstOrNull { it.trackId == selectedId && it.delivery == SEPARATE_STREAM }
        ?.hlsRenditions.orEmpty()
        .map { it.hlsRenditionId }
}

// The track that plays, once the player of this playback's link is open: the one the Play answer names, unless the
// viewer has switched inside the file since. Where the answer names none, or the viewer switched, the player says: with
// hls the matching separate-stream rendition or the stream's sole track, and with a file the one the player has
// selected, matched to the file's tracks. None until that is known for sure.
internal fun playingTrackId(audio: ServerAudio, playerLink: String?, playerTracks: List<AudioTrack>): String? {
    if (audio.restarting || playerLink != audio.playback.link.url) return null
    if (audio.playback.delivery == HLS) {
        val activeRenditionTrack = playerTracks.firstOrNull { it.selected }?.let(audio::hlsTrackId)
        if (activeRenditionTrack != null) return activeRenditionTrack
    }
    val named = audio.named(playerTracks).takeUnless { audio.switchedInFile }
    if (named != null) return named
    if (audio.playback.delivery == HLS) {
        return audio.playback.audio.singleOrNull { it.delivery == IN_STREAM || it.delivery == SEPARATE_STREAM }?.trackId
    }
    return audio.selectedInFile(playerTracks)
}

// `bitstream`: the player says it hands the sound playing to the output as it is, for a sound system to decode. Every
// row can be chosen: a track in the file that the player can't switch to comes in a new playback.
internal fun serverAudioRows(audio: ServerAudio, playingId: String?, bitstream: Boolean): List<TrackRow> =
    audio.tracks.map { track ->
        val inUse = track.id == playingId
        TrackRow.ServerAudio(track, inUse, note = noteFor(track, audio, playingId, bitstream))
    }

private fun noteFor(track: Track, audio: ServerAudio, playingId: String?, bitstream: Boolean): AudioNote? {
    if (track.id == audio.loadingId) return AudioNote.Loading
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
