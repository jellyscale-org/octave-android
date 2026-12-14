package dev.octave.tv.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import dev.octave.player.AudioTrack
import dev.octave.player.SubtitleTrack
import dev.octave.tv.R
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
internal fun trackName(row: TrackRow): String = when (row) {
    is TrackRow.SubtitlesOff -> sharedWords(SharedR.string.tracks_off)
    is TrackRow.Subtitles -> subtitleName(row.track)
    is TrackRow.Audio -> audioName(row.track)
    is TrackRow.ServerAudio -> serverAudioName(row.track)
}

@Composable
private fun subtitleName(track: SubtitleTrack): String {
    val language = languageName(track.language, track.name)
    if (track.forced) return sharedWords(SharedR.string.tracks_forced, "language" to language)
    if (track.forDeaf) return sharedWords(SharedR.string.tracks_for_deaf, "language" to language)
    return language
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
    8 -> "7.1"
    else -> null
}

// The language in the viewer's own, "French"; else the track's own name; else null.
internal fun languageNamed(tag: String?, name: String?, viewer: Locale): String? {
    val language = tag?.let { Locale.forLanguageTag(it) }?.getDisplayName(viewer)?.takeIf { it.isNotBlank() && it != tag }
    return language?.replaceFirstChar { it.titlecase(viewer) } ?: name
}

// The language in the viewer's own, "French"; else the track's own name; else Unknown.
// shortcut: two tracks in one language read alike; tell them apart once jellyscale names tracks.
@Composable
internal fun languageName(tag: String?, name: String?): String {
    val viewer = LocalConfiguration.current.locales[0]
    return languageNamed(tag, name, viewer) ?: sharedWords(SharedR.string.info_unknown)
}
