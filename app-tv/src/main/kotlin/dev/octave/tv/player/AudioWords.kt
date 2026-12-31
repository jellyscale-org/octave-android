package dev.octave.tv.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import dev.octave.contract.Track
import dev.octave.contract.baseLanguage
import dev.octave.tv.R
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
// matters, then whether it is the title's own main track. Commentaries use their speaker title instead.
@Composable
internal fun serverAudioName(track: Track, allTracks: List<Track> = emptyList()): String {
    if (track.commentary) {
        val labels = rememberCommentaryLabels(allTracks.ifEmpty { listOf(track) })
        return labels[track.id]?.inline ?: ordinaryAudioName(track, allTracks)
    }
    return ordinaryAudioName(track, allTracks)
}

@Composable
internal fun rememberCommentaryLabels(allTracks: List<Track>): Map<String, AudioRowLabel> {
    val viewer = LocalConfiguration.current.locales[0]
    val only = stringResource(R.string.tracks_commentary_only)
    val unknownLanguage = stringResource(R.string.how_unknown_language)
    val mono = sharedWords(SharedR.string.tracks_mono)
    val stereo = sharedWords(SharedR.string.tracks_stereo)
    val ac3 = sharedWords(SharedR.string.tracks_format_ac3)
    val eac3 = sharedWords(SharedR.string.tracks_format_eac3)
    val truehd = sharedWords(SharedR.string.tracks_format_truehd)
    val dts = sharedWords(SharedR.string.tracks_format_dts)
    val dtsHdMa = sharedWords(SharedR.string.tracks_format_dts_hd_ma)
    val aac = sharedWords(SharedR.string.tracks_format_aac)
    val audioDescription = stringResource(R.string.tracks_purpose_audio_description)
    val hardOfHearing = stringResource(R.string.tracks_purpose_hard_of_hearing)
    val numberedPattern = stringResource(R.string.tracks_commentary_numbered)
    val prefixedPattern = stringResource(R.string.tracks_commentary_prefixed)
    val duplicatePattern = stringResource(SharedR.string.tracks_numbered)
    val channelCountPattern = stringResource(SharedR.string.tracks_channel_count)
    val atmosPattern = stringResource(SharedR.string.tracks_format_atmos)
    val strings = remember(
        only, unknownLanguage, mono, stereo, ac3, eac3, truehd, dts, dtsHdMa, aac,
        audioDescription, hardOfHearing, numberedPattern, prefixedPattern, duplicatePattern,
        channelCountPattern, atmosPattern,
    ) {
        CommentaryStrings(
            only = only,
            numbered = { n -> numberedPattern.replace("{number}", n.toString()) },
            prefixed = { t -> prefixedPattern.replace("{title}", t) },
            duplicate = { name, n -> duplicatePattern.replace("{name}", name).replace("{number}", n.toString()) },
            unknownLanguage = unknownLanguage,
            mono = mono,
            stereo = stereo,
            channels = { count -> channelCountPattern.replace("{count}", count.toString()) },
            ac3 = ac3,
            eac3 = eac3,
            truehd = truehd,
            dts = dts,
            dtsHdMa = dtsHdMa,
            aac = aac,
            atmos = { format -> atmosPattern.replace("{format}", format) },
            audioDescription = audioDescription,
            hardOfHearing = hardOfHearing,
        )
    }
    return remember(allTracks, viewer, strings) { commentaryLabels(allTracks, viewer, strings) }
}

// Whether ", original" shows on an audio track: only when the server marks `original` true, the track has no other
// purpose, and the list also has an ordinary audio track in another language (region ignored). The default flag never
// stands in for it.
internal fun showsOriginal(track: Track, allTracks: List<Track>): Boolean {
    if (track.original != true) return false
    if (track.commentary || track.audioDescription || track.hearingImpaired) return false
    val own = track.language?.let(::comparableLanguage) ?: return false
    return allTracks.any { other ->
        other.kind == "audio" &&
            !other.commentary &&
            !other.audioDescription &&
            !other.hearingImpaired &&
            other.language?.let(::comparableLanguage)?.let { it != own } == true
    }
}

private fun comparableLanguage(tag: String): String? {
    val base = baseLanguage(tag).trim()
    return base.takeUnless { it.isEmpty() || it == "und" }
}

@Composable
private fun ordinaryAudioName(track: Track, allTracks: List<Track>): String {
    val language = languageName(track.language, track.title)
    val layout = channelLayout(track.channels)
    val name = when {
        track.audioDescription -> sharedWords(SharedR.string.tracks_audio_description, "language" to language)
        layout != null -> sharedWords(SharedR.string.tracks_with_channels, "language" to language, "channels" to layout)
        else -> language
    }
    val named = spokenFormat(track)?.let { sharedWords(SharedR.string.tracks_with_format, "name" to name, "format" to it) }
        ?: name
    if (!showsOriginal(track, allTracks)) return named
    return sharedWords(SharedR.string.tracks_original, "name" to named)
}

// A terse outcome only: a note where sound is lost, the passthrough hint once chosen, or a refused track. Nothing
// where nothing is lost, and nothing where a fact is unknown.
@Composable
internal fun audioNoteWords(note: AudioNote): String? = when (note) {
    AudioNote.Loading -> sharedWords(SharedR.string.tracks_subtitles_loading)
    AudioNote.Unavailable -> sharedWords(SharedR.string.tracks_unavailable)
    AudioNote.CouldNotPlayHere -> sharedWords(SharedR.string.tracks_could_not_play_here)
    is AudioNote.Decoded -> lostAtmosWords(note.track)
    is AudioNote.DecodedByOctave -> lostAtmosWords(note.track)
    is AudioNote.ServerConverts -> lostAtmosWords(note.track)
    is AudioNote.SentAsItIs -> sharedWords(SharedR.string.tracks_no_sound_try_another_track)
    is AudioNote.Converted -> convertedWords(note)
}

// Decoded here or converted by the server, an Atmos track plays without Atmos; no Atmos, no note.
@Composable
private fun lostAtmosWords(track: Track): String? =
    if (track.atmos == true) sharedWords(SharedR.string.tracks_plays_without_atmos) else null

// From the film's own track and the Play answer's result: fewer channels names what plays, only Atmos lost names
// that, and no loss is silent. The converted sound carries no Atmos, so a film's own Atmos is lost there too.
@Composable
private fun convertedWords(note: AudioNote.Converted): String? {
    val delivered = note.sound.channels ?: return null
    val original = note.from.channels ?: note.sound.filmChannels ?: return null
    if (delivered < original) {
        return sharedWords(SharedR.string.tracks_plays_in, "channels" to channelWords(delivered))
    }
    return lostAtmosWords(note.from)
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
private fun formatName(id: Int?): String? = id?.let { sharedWords(it) }

@Composable
private fun channelWords(channels: Int): String = when (channels) {
    MONO -> sharedWords(SharedR.string.tracks_mono)
    STEREO -> sharedWords(SharedR.string.tracks_stereo)
    else -> channelLayout(channels) ?: sharedWords(SharedR.string.tracks_channel_count, "count" to channels)
}
