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

// ffprobe's profiles name the format more precisely than its codec, which calls DTS-HD MA plain DTS. Only the profiles
// the design names are mapped; any other takes its codec's name, and so does a profile ffprobe didn't report.
private val PROFILES = mapOf(
    "Dolby Digital" to SharedR.string.tracks_format_ac3,
    "Dolby Digital Plus" to SharedR.string.tracks_format_eac3,
    "Dolby Digital Plus + Dolby Atmos" to SharedR.string.tracks_format_eac3,
    "Dolby TrueHD" to SharedR.string.tracks_format_truehd,
    "Dolby TrueHD + Dolby Atmos" to SharedR.string.tracks_format_truehd,
    "DTS" to SharedR.string.tracks_format_dts,
    "DTS-HD MA" to SharedR.string.tracks_format_dts_hd_ma,
    "DTS-HD MA + DTS:X" to SharedR.string.tracks_format_dts_hd_ma,
)

private const val MONO = 1
private const val STEREO = 2

// "English 7.1, Dolby TrueHD Atmos, original": language, then purpose or surround channels, then format where it
// matters, then whether it is the title's own main track.
@Composable
internal fun serverAudioName(track: Track): String {
    val language = languageName(track.language, track.title)
    val layout = channelLayout(track.channels)
    val name = when {
        track.audioDescription -> sharedWords(SharedR.string.tracks_audio_description, "language" to language)
        layout != null -> sharedWords(SharedR.string.tracks_with_channels, "language" to language, "channels" to layout)
        else -> language
    }
    val named = spokenFormat(track)?.let { sharedWords(SharedR.string.tracks_with_format, "name" to name, "format" to it) }
        ?: name
    if (!track.default) return named
    return sharedWords(SharedR.string.tracks_original, "name" to named)
}

// None where the track's format has no name here: the app then claims nothing rather than show a codec's own name.
@Composable
internal fun audioNoteWords(note: AudioNote): String? = when (note) {
    AudioNote.Unavailable -> sharedWords(SharedR.string.tracks_unavailable)
    is AudioNote.Decoded -> decodedWords(note.track)
    is AudioNote.DecodedByOctave ->
        formatName(note.track)?.let { sharedWords(SharedR.string.tracks_decoded_by_octave, "format" to it) }
    is AudioNote.ServerConverts ->
        formatName(note.track)?.let { sharedWords(SharedR.string.tracks_server_converts, "format" to it) }
    is AudioNote.SentAsItIs ->
        formatName(note.track)?.let { sharedWords(SharedR.string.tracks_sent_as_it_is, "format" to it) }
    is AudioNote.Converted -> convertedWords(note)
}

// The TV decodes a track its output doesn't list, losing the height an Atmos track carries.
@Composable
private fun decodedWords(track: Track): String? {
    val format = formatName(track) ?: return null
    if (track.atmos == true) return sharedWords(SharedR.string.tracks_decoded_by_tv_without_atmos, "format" to format)
    return sharedWords(SharedR.string.tracks_decoded_by_tv, "format" to format)
}

// From the film's own track and the Play answer's result. The film's sound is named only by a format the design
// names; without both sides, the general wording.
@Composable
private fun convertedWords(note: AudioNote.Converted): String? {
    val from = formatName(note.from)?.let { soundName(it, note.from.channels) }
    val to = sentSound(note.sound)
    if (from != null && to != null) {
        // The server's converted sound carries no Atmos, so a film's own Atmos is lost.
        if (note.from.atmos != true) return sharedWords(SharedR.string.tracks_converted_from_to, "from" to from, "to" to to)
        return sharedWords(SharedR.string.tracks_converted_from_to_without_atmos, "from" to from, "to" to to)
    }
    if (note.fewerChannels) return sharedWords(SharedR.string.tracks_converted_fewer_channels)
    return sharedWords(SharedR.string.tracks_converted_to_play)
}

// What the device gets: "stereo" or "mono" alone, else the format and its channels.
@Composable
private fun sentSound(sound: HowSound): String? {
    val codec = sound.codec ?: return null
    val channels = sound.channels
    if (channels == MONO || channels == STEREO) return channelWords(channels)
    return soundName(formatName(codec), channels)
}

// "Dolby TrueHD 7.1"; a format with no name here goes by its channels alone.
@Composable
private fun soundName(format: String?, channels: Int?): String? {
    val layout = channels?.let { channelWords(it) }
    if (format != null && layout != null) {
        return sharedWords(SharedR.string.tracks_format_with_channels, "format" to format, "channels" to layout)
    }
    return format ?: layout
}

// The track's label format: "Dolby TrueHD Atmos" where the server says the track carries Atmos, and nothing about
// Atmos where it says nothing.
@Composable
private fun spokenFormat(track: Track): String? {
    val format = formatName(track) ?: return null
    if (track.atmos != true) return format
    return sharedWords(SharedR.string.tracks_format_atmos, "format" to format)
}

// The design's name for a track's format, from its profile where that names one, else from its codec.
@Composable
private fun formatName(track: Track): String? = formatName(PROFILES[track.profile] ?: FORMATS[track.codec])

@Composable
private fun formatName(codec: String): String? = formatName(FORMATS[codec])

@Composable
private fun formatName(id: Int?): String? = id?.let { sharedWords(it) }

@Composable
private fun channelWords(channels: Int): String = when (channels) {
    MONO -> sharedWords(SharedR.string.tracks_mono)
    STEREO -> sharedWords(SharedR.string.tracks_stereo)
    6 -> "5.1"
    8 -> "7.1"
    else -> sharedWords(SharedR.string.tracks_channel_count, "count" to channels)
}
