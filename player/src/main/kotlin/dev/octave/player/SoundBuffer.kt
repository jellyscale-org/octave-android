@file:OptIn(UnstableApi::class)

package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink.AudioTrackBufferSizeProvider

// What Kodi gives TrueHD and DTS-HD passed through:
// https://github.com/xbmc/xbmc/blob/6283d170d055183ada16adf02073e12736dcdb82/xbmc/cores/AudioEngine/Sinks/AESinkAUDIOTRACK.cpp
// shortcut: not measured at a film's loudest on a TV; raise it if sound passed through drops out there.
private const val PASSED_THROUGH_BYTES = 122_880

/**
 * Media3's buffer sizes, but at most [PASSED_THROUGH_BYTES] for sound passed through. Android 11 starts such sound only
 * once the whole buffer is full, and Media3 sizes it for the format's highest rate: 765,625 bytes for TrueHD. A quiet
 * opening under a heavy picture uses up the loading budget before it fills that, so neither would ever move.
 */
internal val soundBufferSizes = AudioTrackBufferSizeProvider { minimum, encoding, outputMode, frameSize, sampleRate, bitrate, maxSpeed ->
    val stock = AudioTrackBufferSizeProvider.DEFAULT
        .getBufferSizeInBytes(minimum, encoding, outputMode, frameSize, sampleRate, bitrate, maxSpeed)
    if (outputMode != DefaultAudioSink.OUTPUT_MODE_PASSTHROUGH) return@AudioTrackBufferSizeProvider stock
    stock.coerceAtMost(maxOf(PASSED_THROUGH_BYTES, minimum))
}
