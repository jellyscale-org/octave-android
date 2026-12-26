package dev.octave.tv.player

import dev.octave.contract.Track
import dev.octave.playback.StartedPlayback
import dev.octave.player.SubtitleChoice
import dev.octave.player.SubtitleText
import dev.octave.player.SubtitleTrack
import java.text.Collator
import java.util.Locale

// The Subtitles column of a film from a server whose Play takes a subtitle pick: Off, then every subtitle track of the
// version playing, as getTitle lists them. The check is on what shows. A track that can't be chosen stays listed and
// says why; a pick the server didn't play, or whose text didn't load, says so under its row.

private const val FILE = "file"
private const val IN_FILE = "in-file"
private const val UNAVAILABLE = "unavailable"
private const val PLAYER_CANNOT_SHOW = "player-cannot-show"

// What the column shows. `pendingId`: the pick a new Play is on its way with. `refusedId`: the last pick the server
// didn't play. `notLoadedId`: the last pick whose text didn't load. `textId`: the pick whose text the player was handed
// for this playback. `pictures`: the picture subtitle shown beside the film. `unavailableIds`: the picture tracks the
// server said it can't deliver. `restarting`: the server ended the playback and a new one is asked, so what shows isn't
// known.
internal data class ServerSubtitles(
    val tracks: List<Track>,
    val playback: StartedPlayback,
    val pendingId: String? = null,
    val refusedId: String? = null,
    val notLoadedId: String? = null,
    val textId: String? = null,
    val pictures: ShownPictures? = null,
    val unavailableIds: Set<String> = emptySet(),
    val restarting: Boolean = false,
) {
    // Whether the track is in the file playing, at a known place among its subtitles.
    fun inFile(trackId: String): Boolean =
        playback.delivery == FILE && playback.subtitles.any { it.trackId == trackId && it.delivery == IN_FILE && it.fileOrder != null }

    // The player's own track for the server's track in the file; none where which one it is isn't known for sure.
    fun playerTrack(trackId: String, playerTracks: List<SubtitleTrack>): SubtitleTrack? {
        if (!inFile(trackId)) return null
        val order = playback.subtitles.first { it.trackId == trackId }.fileOrder ?: return null
        return fileTracks(playerTracks)?.get(order)
    }

    // The server's track the player shows from the file.
    fun selectedInFile(playerTracks: List<SubtitleTrack>): String? {
        val order = fileTracks(playerTracks)?.entries?.firstOrNull { it.value.selected }?.key ?: return null
        return playback.subtitles.firstOrNull { it.fileOrder == order }?.trackId
    }

    // The player's subtitle tracks from the file, by their place among all the file's subtitles, which is how the server
    // numbers them. The player lists each the server leaves to it, as those are the ones this TV said it shows. So as
    // many as the file has are all of them, and as many as are left to it are just those; with any other count which is
    // which isn't known. Each must carry its number in the file, rising as the list goes.
    private fun fileTracks(playerTracks: List<SubtitleTrack>): Map<Int, SubtitleTrack>? {
        if (playback.delivery != FILE) return null
        val own = playerTracks.filterNot { it.handedIn }
        val leftToPlayer = playback.subtitles.filter { it.delivery == IN_FILE }.mapNotNull { it.fileOrder }.sorted()
        val places = when (own.size) {
            tracks.count { !it.beside && it.derivedFrom == null } -> own.indices.toList()
            leftToPlayer.size -> leftToPlayer
            else -> return null
        }
        val numbers = own.map { it.fileId?.toIntOrNull() ?: return null }
        if (numbers.zipWithNext().any { (one, next) -> next <= one }) return null
        return places.zip(own).toMap()
    }
}

// Why a subtitle track's row carries a note. A track this TV can't show, one the server doesn't deliver yet, and one it
// said it can't deliver, can't be chosen; the last pick the server didn't play, or that didn't load, can be chosen again
// to try again. One whose lines are late says so, and shows them as they come.
internal enum class SubtitleNote(val choosable: Boolean) {
    CannotShow(choosable = false),
    NotYet(choosable = false),
    Unavailable(choosable = true),
    NotLoaded(choosable = true),
    NotDelivered(choosable = false),
    Loading(choosable = true),
}

// What shows, as far as it is known for sure.
private sealed interface Showing {
    data object Unknown : Showing

    data object Nothing : Showing

    data class Track(val id: String) : Showing
}

// What the player of this playback's link shows: the pictures or the text it was handed, or a track of the file matched
// to the server's.
private fun showing(subtitles: ServerSubtitles, playerLink: String?, playerTracks: List<SubtitleTrack>): Showing {
    if (subtitles.restarting || playerLink != subtitles.playback.link.url) return Showing.Unknown
    if (subtitles.pictures != null) return Showing.Track(subtitles.pictures.trackId)
    val selected = playerTracks.firstOrNull { it.selected } ?: return Showing.Nothing
    val id = if (selected.handedIn) subtitles.textId else subtitles.selectedInFile(playerTracks)
    return id?.let(Showing::Track) ?: Showing.Unknown
}

// Off, then every track, by the name the viewer reads in the order their language gives, as the player's own tracks
// are listed. Of two for the same purpose the text comes before the pictures.
internal fun serverSubtitleRows(
    subtitles: ServerSubtitles,
    playerLink: String?,
    playerTracks: List<SubtitleTrack>,
    viewer: Locale,
    unknownLanguage: String,
): List<TrackRow> {
    val shows = showing(subtitles, playerLink, playerTracks)
    val collator = Collator.getInstance(viewer).apply { strength = Collator.PRIMARY }
    val byName = Comparator<Track> { one, other ->
        collator.compare(shownLanguage(one, viewer, unknownLanguage), shownLanguage(other, viewer, unknownLanguage))
    }.thenBy(::markPlace).thenBy { !it.text }
    val rows = subtitles.tracks.sortedWith(byName).map { track ->
        TrackRow.ServerSubtitles(
            track,
            inUse = shows == Showing.Track(track.id),
            note = noteFor(track, subtitles),
            asPictures = drawnBeside(track, subtitles),
        )
    }
    return listOf(TrackRow.SubtitlesOff(shows == Showing.Nothing)) + rows
}

private fun shownLanguage(track: Track, viewer: Locale, unknownLanguage: String): String =
    languageNamed(track.language, track.title, viewer) ?: unknownLanguage

// The plain track, then the one for the deaf, then the one for signs, as their names read.
private fun markPlace(track: Track): Int = when {
    track.forced -> 2
    track.hearingImpaired -> 1
    else -> 0
}

// Pictures that come beside the film, rather than out of the file the player reads.
private fun drawnBeside(track: Track, subtitles: ServerSubtitles): Boolean =
    !track.text && !track.beside && !subtitles.inFile(track.id) && !cannotShow(track, subtitles.playback)

private fun noteFor(track: Track, subtitles: ServerSubtitles): SubtitleNote? {
    if (track.beside) return SubtitleNote.NotYet
    if (cannotShow(track, subtitles.playback)) return SubtitleNote.CannotShow
    if (track.id in subtitles.unavailableIds) return SubtitleNote.NotDelivered
    if (track.id == subtitles.refusedId) return SubtitleNote.Unavailable
    if (track.id == subtitles.notLoadedId) return SubtitleNote.NotLoaded
    if (track.id == subtitles.pictures?.trackId && subtitles.pictures.reading.late) return SubtitleNote.Loading
    return null
}

// The server says the player can't show it from the file, or it is pictures on a stream, and Play was not told that this
// TV draws those beside the film.
internal fun cannotShow(track: Track, playback: StartedPlayback): Boolean {
    val delivery = playback.subtitles.firstOrNull { it.trackId == track.id }
    if (delivery?.delivery == UNAVAILABLE && delivery.reason == PLAYER_CANNOT_SHOW) return true
    if (track.text || playback.delivery == FILE) return false
    return !playback.drawsPictures
}

// The picked subtitle's text, loaded, for the player of one playback.
internal class LoadedText(val trackId: String, val text: SubtitleText)

// How a new player starts its subtitles, as the viewer's choice for this play or the profile's languages say: the text
// or the `pictures` it is handed, or Off until the controls switch to the track in the file, `inFileId`, once the
// player lists it. With neither, the player picks.
internal fun startingSubtitles(
    request: PlayRequest,
    link: FilmLink,
    inFileId: String?,
    pictures: ShownPictures? = null,
): SubtitleChoice {
    if (request.subtitlesOff) return SubtitleChoice.Off
    if (pictures?.link == link.url) return SubtitleChoice.Pictures
    val wanted = request.subtitleTrackId ?: link.text?.trackId ?: inFileId ?: return SubtitleChoice.Automatic
    if (link.text?.trackId == wanted) return SubtitleChoice.Text
    return SubtitleChoice.Off
}
