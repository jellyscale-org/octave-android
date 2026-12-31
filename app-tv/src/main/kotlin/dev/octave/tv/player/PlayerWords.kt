package dev.octave.tv.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.octave.contract.Track
import dev.octave.player.AudioTrack
import dev.octave.player.SubtitleTrack
import dev.octave.tv.R
import dev.octave.tv.languageNamed
import dev.octave.tv.sharedWords
import java.util.Locale
import dev.octave.design.R as SharedR

private const val SECOND_MS = 1000L

// A place in a film: h:mm:ss, or m:ss under an hour.
internal fun clockOf(ms: Long): String {
    val seconds = ms / SECOND_MS
    val hours = seconds / 3600
    val minutes = seconds / 60 % 60
    if (hours == 0L) return String.format(Locale.getDefault(), "%d:%02d", minutes, seconds % 60)
    return String.format(Locale.getDefault(), "%d:%02d:%02d", hours, minutes, seconds % 60)
}

// The same place in words, for a screen reader: "1 hour 2 minutes 15 seconds".
@Composable
internal fun spokenClockOf(ms: Long): String {
    val seconds = (ms / SECOND_MS).toInt()
    val parts = listOfNotNull(
        (seconds / 3600).takeIf { it > 0 }?.let { pluralStringResource(R.plurals.a11y_hours, it, it) },
        (seconds / 60 % 60).takeIf { it > 0 }?.let { pluralStringResource(R.plurals.a11y_minutes, it, it) },
        pluralStringResource(R.plurals.a11y_seconds, seconds % 60, seconds % 60),
    )
    return parts.joinToString(" ")
}

// The timeline's value: "12 minutes 45 seconds of 51 minutes 0 seconds", or the time alone while the length is
// unknown.
@Composable
internal fun spokenTimeOf(at: Long, duration: Long?): String {
    val elapsed = spokenClockOf(at)
    if (duration == null) return elapsed
    return sharedWords(SharedR.string.player_time_of, "elapsed" to elapsed, "total" to spokenClockOf(duration))
}

// A row's name in Subtitles and audio: the language with the track's marks, as the shared words give them.
@Composable
internal fun trackName(row: TrackRow, allAudioTracks: List<Track> = emptyList()): String = when (row) {
    is TrackRow.SubtitlesOff -> sharedWords(SharedR.string.tracks_off)
    is TrackRow.Subtitles -> subtitleName(row.track)
    is TrackRow.Audio -> audioName(row.track)
    is TrackRow.ServerAudio -> serverAudioName(row.track, allAudioTracks)
    is TrackRow.ServerSubtitles -> serverSubtitleName(row.track)
    TrackRow.TryAgain -> sharedWords(SharedR.string.action_try_again)
}

// "English", "English · Signs & foreign", "English · Deaf & hard of hearing",
// "English · Signs & foreign, deaf & hard of hearing": language, then purpose.
@Composable
internal fun serverSubtitleName(track: Track): String =
    subtitleLabel(languageName(track.language, track.title), track.forced, track.hearingImpaired)

@Composable
internal fun subtitleNoteWords(note: SubtitleNote): String = when (note) {
    SubtitleNote.CannotShow -> sharedWords(SharedR.string.tracks_cannot_show_subtitles)
    SubtitleNote.NotYet -> sharedWords(SharedR.string.tracks_subtitles_not_available_yet)
    SubtitleNote.Unavailable -> sharedWords(SharedR.string.tracks_unavailable)
    SubtitleNote.NotDelivered -> sharedWords(SharedR.string.tracks_unavailable)
    SubtitleNote.NotLoaded -> sharedWords(SharedR.string.tracks_subtitles_not_loaded)
    SubtitleNote.Loading -> sharedWords(SharedR.string.tracks_subtitles_loading)
}

@Composable
private fun subtitleName(track: SubtitleTrack): String =
    subtitleLabel(languageName(track.language, track.name), track.forced, track.forDeaf)

@Composable
private fun subtitleLabel(language: String, forced: Boolean, forDeaf: Boolean): String = when {
    forced && forDeaf -> sharedWords(R.string.how_subtitles_forced_and_deaf, "language" to language)
    forced -> sharedWords(R.string.how_subtitles_forced, "language" to language)
    forDeaf -> sharedWords(R.string.how_subtitles_for_deaf, "language" to language)
    else -> language
}

@Composable
private fun audioName(track: AudioTrack): String {
    val language = languageName(track.language, track.name)
    if (track.audioDescription) return sharedWords(SharedR.string.tracks_audio_description, "language" to language)
    val layout = channelLayout(track.channels) ?: return language
    return sharedWords(SharedR.string.tracks_channels, "language" to language, "channels" to layout)
}

// Only surround is named; stereo and mono are what a track is unless it says otherwise.
internal fun channelLayout(channels: Int?): String? = when (channels) {
    6 -> "5.1"
    7 -> "6.1"
    8 -> "7.1"
    else -> null
}

// The language in the viewer's own, "French"; else the track's own name; else Unknown language.
// shortcut: two tracks in one language read alike; tell them apart once jellyscale names tracks.
@Composable
internal fun languageName(tag: String?, name: String?): String {
    val viewer = LocalConfiguration.current.locales[0]
    return languageNamed(tag, name, viewer) ?: stringResource(R.string.how_unknown_language)
}
