package dev.octave.tv.player

import android.content.Context
import dev.octave.contract.AudioCapability
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementFile
import dev.octave.contract.DeviceStatementHl
import dev.octave.contract.DeviceStatementSubtitles
import dev.octave.contract.Track
import dev.octave.player.DECODED_UNLESS_CHOSEN
import dev.octave.player.DeviceCapabilities
import dev.octave.player.SoundFormat
import dev.octave.player.deviceCapabilities
import dev.octave.player.profile7To81ConverterAvailable
import dev.octave.player.reportedSoundFormats

// What this TV plays, as jellyscale's device statement says it: what its decoders, display and sound output report
// when asked, in ffprobe's names, as the contract asks. Slow: call it off the main thread.
// What failed here is added to the statement where the viewing is made, not here.
internal fun deviceStatement(context: Context): DeviceStatement =
    statementOf(deviceCapabilities(context), PlatformCodecs)

// What this TV does with sound, by ffprobe's codec names: the formats its sound output takes as a bitstream, for a
// sound system to decode, and every format it plays itself, its own decoders and the player's bundled one together.
// `reported`: the formats the sound output says it takes as they are, by the design's names. `notSentAsIs`: the
// formats Octave decodes instead of sending them as they are, whatever the output says.
internal data class TvSound(
    val passedThrough: Set<String>,
    val plays: Set<String>,
    val reported: Set<SoundFormat> = emptySet(),
    val notSentAsIs: Set<SoundFormat> = DECODED_UNLESS_CHOSEN,
) {
    // Whether the TV hands the track to its output as a bitstream.
    fun passesThrough(track: Track): Boolean = track.codec in passedThrough && !decodedHere(track)

    // Whether the player decodes the track here whatever the output takes, because DTS-HD is never sent as it is unless
    // the viewer chooses it: nothing is claimed about what this TV lists. The output's own facts are not the reason, and
    // the note says only what Octave does.
    fun needsOctavesDecoder(track: Track): Boolean = soundFormatOf(track) == SoundFormat.DTS_HD_MA && decodedHere(track)

    // Whether Octave's own decoder plays a track the output doesn't take as it is, as it does the Dolby and DTS formats.
    // The TV's platform decoders play the rest, which need no note.
    fun decodesHere(track: Track): Boolean = !passesThrough(track) && track.codec in OCTAVE_DECODED

    // Whether the TV plays the track at all, decoded here or passed through; otherwise the server converts it.
    fun plays(track: Track): Boolean = passesThrough(track) || track.codec in plays

    // What this TV does once the viewer's choice is in: where they chose, a format the TV doesn't report is decoded here too.
    fun decodingFor(notSent: Set<SoundFormat>, chosen: Boolean): TvSound {
        if (!chosen) return copy(notSentAsIs = notSent)
        return copy(notSentAsIs = notSent + (SoundFormat.entries - reported))
    }

    private fun decodedHere(track: Track): Boolean = soundFormatOf(track) in notSentAsIs
}

// A track's sound format among those a viewer can send as it is, by ffprobe's codec and profile; none for any other. The
// player never sends the DTS-HD sample type, its high-resolution profiles included, unless the viewer chooses.
private fun soundFormatOf(track: Track): SoundFormat? = when (track.codec) {
    "ac3" -> SoundFormat.DOLBY_DIGITAL
    "eac3" -> SoundFormat.DOLBY_DIGITAL_PLUS
    "truehd" -> SoundFormat.DOLBY_TRUEHD
    "dts" -> if (isDtsHd(track.profile)) SoundFormat.DTS_HD_MA else SoundFormat.DTS
    else -> null
}

// A DTS-HD track by ffprobe's profile name.
private fun isDtsHd(profile: String?): Boolean = profile?.contains("DTS-HD", ignoreCase = true) == true

// Reads the sound output and this device's decoders now. Slow: call it off the main thread.
// shortcut: the column reads this once for the film, so a sound system switched on while the panel is open changes no
// note until the film is played again; upgrade when the player reports a new output and the column can hear it.
internal fun readTvSound(context: Context): TvSound {
    val device = deviceCapabilities(context)
    return TvSound(
        passedThrough = device.passthrough.mapNotNull(AUDIO_CODECS::get).toSet(),
        plays = (device.audioDecoders + device.passthrough + BUNDLED_AUDIO).mapNotNull(AUDIO_CODECS::get).toSet(),
        reported = reportedSoundFormats(device.passthrough),
    )
}

internal fun statementOf(
    device: DeviceCapabilities,
    limits: CodecLimits,
    onReject: ((String) -> Unit)? = null,
    converterAvailable: Boolean = profile7To81ConverterAvailable(),
): DeviceStatement = DeviceStatement(
    audio = audioOf(device, limits),
    cannotPlay = emptyList(),
    // The Player library plays a whole file and, through Media3's HLS module, a converted HLS stream.
    delivery = listOf("file", "hls"),
    file = DeviceStatementFile(
        choosesAudio = true,
        containers = CONTAINERS,
        subtitlesByContainer = SUBTITLES,
    ),
    // The player reads the playlist again where the server moves a playing film to another stream, and plays separate
    // video and audio HLS streams where the server offers them. Leaving `audio` and `video` unset keeps the top-level
    // capabilities (including surround sound) in force for HLS.
    hls = DeviceStatementHl(separateAudio = true, streamMove = true),
    // What the app draws from a link of its own, beside the film. Naming either kind leaves out the other unless it is
    // named too.
    subtitles = DeviceStatementSubtitles(externalBitmap = listOf("bitmap-cues-png"), externalText = listOf("webvtt")),
    video = videoOf(device, limits, onReject, converterAvailable),
)

// Media3 reads all three as files (https://developer.android.com/media/media3/exoplayer/supported-formats).
private val CONTAINERS = listOf("mkv", "mp4", "ts")

// What the player was seen to show from each container, by ffprobe's names. The rest come beside the film: PGS in MP4,
// which Media3 doesn't read; WebVTT in Matroska, which has two forms under one name, one of them unread; and everything
// in MPEG-TS, whose tracks it numbers in a way the app can't match to the server's.
private val SUBTITLES = mapOf(
    "mkv" to listOf("subrip", "ass", "hdmv_pgs_subtitle", "dvd_subtitle", "dvb_subtitle"),
    "mp4" to listOf("mov_text", "dvd_subtitle"),
)

private const val SURROUND_CHANNELS = 8
private const val STEREO = 2

private val AUDIO_CODECS = mapOf(
    "audio/mp4a-latm" to "aac",
    "audio/mpeg" to "mp3",
    "audio/ac3" to "ac3",
    "audio/eac3" to "eac3",
    "audio/eac3-joc" to "eac3",
    "audio/ac4" to "ac4",
    "audio/true-hd" to "truehd",
    "audio/vnd.dts" to "dts",
    "audio/vnd.dts.hd" to "dts",
    "audio/flac" to "flac",
    "audio/alac" to "alac",
    "audio/opus" to "opus",
    "audio/vorbis" to "vorbis",
)

// The Player library bundles its own decoder for these (its FFmpeg build), so they play wherever nothing passes them
// through. Unverified at run time: the statement trusts the library's build.
private val BUNDLED_AUDIO = listOf("audio/ac3", "audio/eac3", "audio/vnd.dts", "audio/true-hd")

// The formats the player's bundled FFmpeg decodes, whatever this TV's own decoders do.
private val OCTAVE_DECODED = BUNDLED_AUDIO.mapNotNull(AUDIO_CODECS::get).toSet()

private fun audioOf(device: DeviceCapabilities, limits: CodecLimits): List<AudioCapability> {
    val decoded = device.audioDecoders.map { it to (limits.channels(it) ?: STEREO) }
    val passedThrough = device.passthrough.map { it to SURROUND_CHANNELS }
    val bundled = BUNDLED_AUDIO.map { it to SURROUND_CHANNELS }
    return (decoded + passedThrough + bundled)
        .mapNotNull { (format, channels) -> AUDIO_CODECS[format]?.let { it to channels } }
        .groupBy({ it.first }, { it.second })
        .map { (codec, channels) -> AudioCapability(codec = codec, maxChannels = channels.max()) }
}
