package dev.octave.tv.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.octave.contract.Track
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
    is TrackRow.ServerSubtitles -> serverSubtitleName(row.track)
    TrackRow.TryAgain -> sharedWords(SharedR.string.action_try_again)
}

// "English", "English (signs and foreign words only)", "English, for deaf and hard of hearing": language, then purpose.
@Composable
internal fun serverSubtitleName(track: Track): String {
    val language = languageName(track.language, track.title)
    if (track.forced) return sharedWords(SharedR.string.tracks_forced, "language" to language)
    if (track.hearingImpaired) return sharedWords(SharedR.string.tracks_for_deaf, "language" to language)
    return language
}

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

// The language in the viewer's own, "French"; else the track's own name, trimmed, if it has one; else null.
internal fun languageNamed(tag: String?, name: String?, viewer: Locale): String? {
    val language = tag?.let(::localeOf)?.let { spokenName(it, viewer) }
    return language ?: name?.trim()?.takeIf { it.isNotEmpty() }
}

// The viewer's name for the language, or null where the locale data has none: it answers with the code itself then.
private fun spokenName(locale: Locale, viewer: Locale): String? {
    val language = locale.getDisplayLanguage(viewer)
    if (language.isBlank() || language == locale.language) return null
    return locale.getDisplayName(viewer).replaceFirstChar { it.titlecase(viewer) }
}

// The contract names a language by its ISO 639-3 code, "deu", "fra" and "nld" rather than the old aliases "ger", "fre"
// and "dut". Locale reads a tag's two-letter ISO 639-1 code and a three-letter one only where it knows it
// (https://developer.android.com/reference/java/util/Locale#forLanguageTag(java.lang.String)), so a three-letter code
// is first taken to the two-letter one the locale data has for it
// (https://developer.android.com/reference/java/util/Locale#getISO3Language()). A code neither names keeps its own, and
// nothing is claimed for it. The script and region the file gave are kept: "zho-Hant" reads "Chinese (Traditional)".
internal fun localeOf(tag: String): Locale {
    val language = tag.substringBefore('-')
    val known = if (language.length == 3) LANGUAGES_BY_ISO_3[language.lowercase()] else language
    if (known == null) return Locale.forLanguageTag(language)
    return Locale.forLanguageTag(known + tag.drop(language.length))
}

// Each two-letter code the locale data has, by the three-letter name it gives it. Built once, on first use.
internal val LANGUAGES_BY_ISO_3: Map<String, String> by lazy {
    Locale.getISOLanguages().mapNotNull { code ->
        val name: String? = runCatching { Locale.forLanguageTag(code).getISO3Language() }.getOrNull()
        if (name.isNullOrEmpty()) null else name to code
    }.toMap()
}

// The language in the viewer's own, "French"; else the track's own name; else Unknown language.
// shortcut: two tracks in one language read alike; tell them apart once jellyscale names tracks.
@Composable
internal fun languageName(tag: String?, name: String?): String {
    val viewer = LocalConfiguration.current.locales[0]
    return languageNamed(tag, name, viewer) ?: stringResource(R.string.how_unknown_language)
}
