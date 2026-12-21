@file:OptIn(UnstableApi::class)

package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi

/** The sound formats a viewer can send to the sound output as they are, in the order the design lists them. */
enum class SoundFormat(internal val mimeTypes: Set<String>) {
    DOLBY_DIGITAL(setOf(MimeTypes.AUDIO_AC3)),

    /** Plain and with Atmos, which Media3 names apart. */
    DOLBY_DIGITAL_PLUS(setOf(MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC)),
    DOLBY_TRUEHD(setOf(MimeTypes.AUDIO_TRUEHD)),
    DTS(setOf(MimeTypes.AUDIO_DTS)),
    DTS_HD_MA(setOf(MimeTypes.AUDIO_DTS_HD)),
}

/**
 * The formats this player decodes however the sound output answers, until the viewer chooses otherwise. A Shield sent
 * DTS-HD toward a sound system that takes the DTS core at most, and its sound never started.
 */
val DECODED_UNLESS_CHOSEN: Set<SoundFormat> = setOf(SoundFormat.DTS_HD_MA)

/** The formats among [SoundFormat] that a sound output taking [passthrough] (see [DeviceCapabilities]) takes as they are. */
fun reportedSoundFormats(passthrough: List<String>): Set<SoundFormat> =
    SoundFormat.entries.filterTo(mutableSetOf()) { format -> format.mimeTypes.any { it in passthrough } }

/**
 * What a sound output takes as it is: the [formats] among [SoundFormat], and whether it takes DTS:X, which has no
 * switch of its own but is sent as its DTS core where the output doesn't take it.
 */
internal data class ReportedSound(val formats: Set<SoundFormat>, val dtsX: Boolean)

/** The sample types Media3 sends as their DTS core where the output does not take them as they are. */
internal val SENT_AS_DTS_CORE: Set<String> = setOf(MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS, MimeTypes.AUDIO_DTS_UHD_P2)

/**
 * The sample types to decode rather than pass through. Where the viewer chose, [reported] is what the sound output
 * takes as it is, and a format it doesn't report is decoded too. Media3 sends a DTS-HD stream as its DTS core where the
 * output takes no DTS-HD, and DTS:X as its core where it takes no DTS:X, so a stream whose format is decoded here is
 * refused along with the types that would fall back to the core (see `AudioCapabilities.getEncodingAndChannelConfigForPassthrough`
 * at https://github.com/androidx/media/blob/1.11.1/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/audio/AudioCapabilities.java#L395-L402).
 * DTS:X is refused too wherever the output doesn't report it. Without [reported], the sound output decides, as it
 * always did: only the formats in [notSentAsIs] are refused.
 */
internal fun refusedMimeTypes(notSentAsIs: Set<SoundFormat>, reported: ReportedSound?): Set<String> {
    val mimes = notSentAsIs.flatMapTo(mutableSetOf()) { it.mimeTypes }
    if (reported == null) return mimes
    val decoded = notSentAsIs + (SoundFormat.entries - reported.formats)
    mimes += (decoded - notSentAsIs).flatMap { it.mimeTypes }
    if (SoundFormat.DTS_HD_MA in decoded) mimes += MimeTypes.AUDIO_DTS_EXPRESS
    if (SoundFormat.DTS in decoded || !reported.dtsX) mimes += MimeTypes.AUDIO_DTS_UHD_P2
    return mimes
}
