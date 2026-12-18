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
