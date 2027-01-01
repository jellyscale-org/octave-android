package dev.octave.player

import android.media.AudioTrack
import android.os.SystemClock
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadows.ShadowAudioTrack

/**
 * Robolectric's audio output plays everything the moment it is written, so a short clip can end before a test acts on it.
 * It also counts sound passed through in bytes, not frames, so Media3 never hears it start playing and a switch to it
 * never ends. This one plays sound only as fast as the test moves the clock, and only while playing.
 */
@Implements(AudioTrack::class)
open class PacedAudioTrack : ShadowAudioTrack() {
    @RealObject
    protected lateinit var track: AudioTrack

    private var playedFrames = 0L
    private var lastAskedMs = SystemClock.elapsedRealtime()

    @Implementation
    override fun getPlaybackHeadPosition(): Int {
        val nowMs = SystemClock.elapsedRealtime()
        val writtenFrames = super.getPlaybackHeadPosition().toLong()
        if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
            playedFrames = minOf(writtenFrames, playedFrames + (nowMs - lastAskedMs) * track.sampleRate / 1000)
        }
        lastAskedMs = nowMs
        return playedFrames.toInt()
    }

    @Implementation
    override fun flush() {
        super.flush()
        playedFrames = 0
    }
}
