package dev.octave.tv.player

import androidx.compose.runtime.Composable
import dev.octave.contract.HowSound
import dev.octave.contract.Track
import dev.octave.tv.sharedWords
import dev.octave.design.R as SharedR

// The words of a server's audio track in Subtitles and audio: its name with its format, and its note.

// The formats the design names; any other goes by its channels alone.
private val FORMATS = mapOf(
    "ac3" to SharedR.string.tracks_format_ac3,
    "eac3" to SharedR.string.tracks_format_eac3,
    "truehd" to SharedR.string.tracks_format_truehd,
    "dts" to SharedR.string.tracks_format_dts,
    "aac" to SharedR.string.tracks_format_aac,
)

private const val MONO = 1
private const val STEREO = 2

// "English 7.1, Dolby TrueHD": language, then purpose or surround channels, then format.
// shortcut: getTitle's Track has no Atmos field yet, so no label or note names Atmos; read `atmos` once the contract
// is pinned past the commit that adds it, and never from the track's title.
@Composable
internal fun serverAudioName(track: Track): String {
    val language = languageName(track.language, track.title)
    val layout = channelLayout(track.channels)
    val name = when {
        track.audioDescription -> sharedWords(SharedR.string.tracks_audio_description, "language" to language)
        layout != null -> sharedWords(SharedR.string.tracks_with_channels, "language" to language, "channels" to layout)
        else -> language
    }
    val format = formatName(track.codec) ?: return name
    return sharedWords(SharedR.string.tracks_with_format, "name" to name, "format" to format)
}

@Composable
internal fun audioNoteWords(note: AudioNote): String = when (note) {
    AudioNote.Unavailable -> sharedWords(SharedR.string.tracks_unavailable)
    is AudioNote.Converted -> convertedWords(note)
}

// From the film's own track and the Play answer's result. The film's sound is named only by a format the design
// names; without both sides, the general wording.
@Composable
private fun convertedWords(note: AudioNote.Converted): String {
    val from = formatName(note.from.codec)?.let { soundName(note.from.codec, note.from.channels) }
    val to = sentSound(note.sound)
    if (from != null && to != null) return sharedWords(SharedR.string.tracks_converted_from_to, "from" to from, "to" to to)
    if (note.fewerChannels) return sharedWords(SharedR.string.tracks_converted_fewer_channels)
    return sharedWords(SharedR.string.tracks_converted_to_play)
}

// What the device gets: "stereo" or "mono" alone, else the format and its channels.
@Composable
private fun sentSound(sound: HowSound): String? {
    val codec = sound.codec ?: return null
    val channels = sound.channels
    if (channels == MONO || channels == STEREO) return channelWords(channels)
    return soundName(codec, channels)
}

// "Dolby TrueHD 7.1"; a format with no name here goes by its channels alone.
@Composable
private fun soundName(codec: String, channels: Int?): String? {
    val format = formatName(codec)
    val layout = channels?.let { channelWords(it) }
    if (format != null && layout != null) {
        return sharedWords(SharedR.string.tracks_format_with_channels, "format" to format, "channels" to layout)
    }
    return format ?: layout
}

@Composable
private fun formatName(codec: String): String? = FORMATS[codec]?.let { sharedWords(it) }

@Composable
private fun channelWords(channels: Int): String = when (channels) {
    MONO -> sharedWords(SharedR.string.tracks_mono)
    STEREO -> sharedWords(SharedR.string.tracks_stereo)
    6 -> "5.1"
    8 -> "7.1"
    else -> sharedWords(SharedR.string.tracks_channel_count, "count" to channels)
}
