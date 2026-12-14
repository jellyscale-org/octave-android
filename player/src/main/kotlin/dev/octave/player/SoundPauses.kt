package dev.octave.player

import android.util.Log
import androidx.media3.common.Player

private const val TAG = "OctavePlayer"

// Media3 pauses the film itself for these. Losing the HDMI sound counts as becoming noisy, so a TV changing its mode
// may cause one: the log tells.
private val SOUND_PAUSES = mapOf(
    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY to "the sound output went away",
    Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS to "another app took the sound",
)

/**
 * Whether Media3 paused a film meant to play ([wantedToPlay]) because of its sound. Every such reason is logged, also
 * where the film was already paused or held, as while the TV changes its mode.
 */
internal fun soundPaused(playWhenReady: Boolean, reason: Int, wantedToPlay: Boolean): Boolean {
    val why = SOUND_PAUSES[reason]
    if (playWhenReady || why == null) return false
    Log.i(TAG, "Media3 paused the film: $why")
    return wantedToPlay
}
