package dev.octave.tv.lab

import dev.octave.player.AudioTrack
import dev.octave.player.PictureFacts
import dev.octave.player.PlayerState
import dev.octave.player.SoundFacts
import dev.octave.player.SoundOutput
import java.util.Locale

private const val UNKNOWN = "Unknown"

/** The facts in three columns: playback, picture and sound. Only what the player reports; the rest reads Unknown. */
internal fun factColumns(
    state: PlayerState,
    positionMs: Long,
    askedSpeed: Float,
    reportedPassthrough: List<String>? = null,
): List<List<String>> = listOf(
    playbackFacts(state, positionMs, askedSpeed),
    pictureFacts(state.picture, state.pictureAspectRatio),
    soundFacts(state.sound, state.audioTracks, reportedPassthrough),
)

private fun playbackFacts(state: PlayerState, positionMs: Long, askedSpeed: Float) = listOf(
    "Phase: ${state.phase}",
    "Play when ready: ${yesNo(state.playWhenReady)}",
    "Held back: ${yesNo(state.suppressed)}",
    "Paused for its sound: ${yesNo(state.pausedForSound)}",
    "First frame shown: ${yesNo(state.firstFrameShown)}",
    "Failure: ${state.failure ?: "none"}",
    "Position: ${seconds(positionMs)} of ${state.durationMs?.let(::seconds) ?: UNKNOWN}",
    "Speed: ${decimal(state.speed, 2)}x (asked ${decimal(askedSpeed, 2)}x)",
    "Speed can change: ${yesNo(state.speedChangeable)}",
    "Other speeds decode the sound: ${yesNo(state.speedLosesSurround)}",
    "Switch: ${switchState(state)}",
)

private fun pictureFacts(picture: PictureFacts?, aspectRatio: Float?) = listOf(
    "Video format: ${picture?.format ?: UNKNOWN}",
    "Playback path: ${playbackPath(picture)}",
    "Video decoder: ${picture?.decoder ?: UNKNOWN}",
    "Decoder MIME: ${picture?.decoderMimeType ?: UNKNOWN}",
    "Hardware decoder: ${picture?.hardwareDecoder?.let(::yesNo) ?: UNKNOWN}",
    "Source codecs: ${picture?.codecs ?: UNKNOWN}",
    "Dolby Vision profile: ${picture?.dolbyVisionProfile ?: UNKNOWN}",
    "Color info: ${picture?.colorInfo ?: UNKNOWN}",
    "Decoded size: ${size(picture)}",
    "Pixel shape: ${picture?.pixelAspectRatio?.let { decimal(it, 3) } ?: UNKNOWN}",
    "Picture aspect ratio: ${aspectRatio?.let { decimal(it, 3) } ?: UNKNOWN}",
    "Range shown: ${picture?.range ?: UNKNOWN}",
    "Frame rate: ${picture?.frameRate?.let { "${decimal(it, 3)} fps" } ?: UNKNOWN}",
    "Display rate: ${picture?.displayRefreshRate?.let { "${decimal(it, 3)} Hz" } ?: UNKNOWN}",
    "Frame rate matched: ${picture?.frameRateMatched?.let(::yesNo) ?: UNKNOWN}",
)

private fun playbackPath(picture: PictureFacts?): String {
    val format = picture?.format ?: return UNKNOWN
    val decoderMime = picture.decoderMimeType
    if (format == "video/dolby-vision" && decoderMime != null && decoderMime != "video/dolby-vision") {
        return "HDR10 fallback ($format -> $decoderMime)"
    }
    return "native"
}

private fun soundFacts(sound: SoundFacts?, tracks: List<AudioTrack>, reportedPassthrough: List<String>?) = listOf(
    "Audio format: ${sound?.format ?: UNKNOWN}",
    "Channels: ${sound?.channels ?: UNKNOWN}",
    "Atmos: ${sound?.atmos?.let(::yesNo) ?: UNKNOWN}",
    "Sound output: ${sound?.output?.let(::outputName) ?: UNKNOWN}",
    "AudioTrack encoding: ${sound?.encoding ?: UNKNOWN}",
    "Audio decoder: ${sound?.decoder ?: UNKNOWN}",
    "Reported passthrough: ${passthroughLabel(reportedPassthrough)}",
    "Sound tracks:",
) + tracks.mapIndexed(::trackLine).ifEmpty { listOf("  $UNKNOWN") }

private fun passthroughLabel(reported: List<String>?): String = when {
    reported == null -> UNKNOWN
    reported.isEmpty() -> "none"
    else -> reported.joinToString(", ")
}

private fun switchState(state: PlayerState): String {
    if (state.switchingTrack) return "switching"
    if (state.trackSwitchFailed) return "last switch failed"
    return "none"
}

private fun size(picture: PictureFacts?): String {
    val width = picture?.width ?: return UNKNOWN
    val height = picture.height ?: return UNKNOWN
    return "${width}x$height"
}

private fun outputName(output: SoundOutput) = when (output) {
    SoundOutput.PASSED_THROUGH -> "passed through"
    SoundOutput.DECODED -> "decoded"
}

private fun trackLine(index: Int, track: AudioTrack): String {
    val marker = if (track.selected) ">" else " "
    val details = listOfNotNull(
        track.language,
        track.name,
        track.channels?.let { "$it ch" },
        "default".takeIf { track.isDefault },
        "cannot play".takeIf { !track.supported },
    )
    return "$marker ${index + 1}: ${details.joinToString(", ").ifEmpty { "no details" }}"
}

private fun yesNo(value: Boolean) = if (value) "yes" else "no"

private fun decimal(value: Float, places: Int) = String.format(Locale.ROOT, "%.${places}f", value)

private fun seconds(timeMs: Long) = String.format(Locale.ROOT, "%.1f s", timeMs / 1000.0)
