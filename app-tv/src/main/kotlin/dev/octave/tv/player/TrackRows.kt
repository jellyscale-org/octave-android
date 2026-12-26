package dev.octave.tv.player

import dev.octave.contract.Track
import dev.octave.player.AudioTrack
import dev.octave.player.PlayerState
import dev.octave.player.SubtitleTrack
import java.text.Collator
import java.util.Locale

// One row of Subtitles and audio. `key` tells its focus apart from every other row's. A row that can't be chosen keeps
// its focus, and Select does nothing on it.
internal sealed interface TrackRow {
    val key: String
    val inUse: Boolean
    val choosable: Boolean get() = true

    data class SubtitlesOff(override val inUse: Boolean) : TrackRow {
        override val key = "subtitles-off"
    }

    data class Subtitles(val track: SubtitleTrack) : TrackRow {
        override val key = "subtitles-${track.id}"
        override val inUse get() = track.selected
    }

    data class Audio(val track: AudioTrack) : TrackRow {
        override val key = "audio-${track.id}"
        override val inUse get() = track.selected
    }

    // A track of the version playing from the server, checked only once it is known to play.
    data class ServerAudio(
        val track: Track,
        override val inUse: Boolean,
        val note: AudioNote?,
        override val choosable: Boolean = true,
    ) : TrackRow {
        override val key = "server-audio-${track.id}"
    }

    // A subtitle track of the version playing from the server, checked only while it is known to show. `asPictures`: it
    // shows as pictures drawn over the film, which a viewer who can't see them is told.
    data class ServerSubtitles(
        val track: Track,
        override val inUse: Boolean,
        val note: SubtitleNote?,
        val asPictures: Boolean,
    ) : TrackRow {
        override val key = "server-subtitles-${track.id}"
        override val choosable get() = note?.choosable ?: true
    }

    // The title's tracks didn't load: Try again, under the message, in place of the rows.
    data object TryAgain : TrackRow {
        override val key = "tracks-try-again"
        override val inUse = false
    }
}

// Off, then each subtitle track this TV can show, by the name the viewer reads, in the order their language gives.
// Two names alike keep the player's order.
// shortcut: the marks sort by their English words; revisit when the words are translated.
internal fun subtitleRows(state: PlayerState, viewer: Locale, unknownLanguage: String): List<TrackRow> {
    val tracks = state.subtitleTracks.filter { it.supported }
    val collator = Collator.getInstance(viewer).apply { strength = Collator.PRIMARY }
    val byName = Comparator<SubtitleTrack> { one, other ->
        collator.compare(shownLanguage(one, viewer, unknownLanguage), shownLanguage(other, viewer, unknownLanguage))
    }.thenBy(::markPlace)
    return listOf(TrackRow.SubtitlesOff(tracks.none { it.selected })) +
        tracks.sortedWith(byName).map { TrackRow.Subtitles(it) }
}

// The language a track's name leads with, or the unknown word it shows in its place.
private fun shownLanguage(track: SubtitleTrack, viewer: Locale, unknownLanguage: String): String =
    languageNamed(track.language, track.name, viewer) ?: unknownLanguage

// Two tracks in one language: the plain one, then the one for the deaf, then the one for signs, as their names read.
// shortcut: the marks read in English, so they sort by the words Octave shows today.
private fun markPlace(track: SubtitleTrack): Int = when {
    track.forced -> 2
    track.forDeaf -> 1
    else -> 0
}

internal fun audioRows(state: PlayerState): List<TrackRow> =
    state.audioTracks.filter { it.supported }.map { TrackRow.Audio(it) }
