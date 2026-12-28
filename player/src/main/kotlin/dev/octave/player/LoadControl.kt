package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.DefaultAllocator

// shortcut: neither size is measured on a low-memory TV; tune them against its memory limits on the real box.
private const val BUFFER_BYTES = 32 * 1024 * 1024
private const val CEILING_BYTES = 128 * 1024 * 1024

// What Media3 needs buffered to play again after running out.
@OptIn(UnstableApi::class)
private const val RUNNING_OUT_US = DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS * 1_000L

@OptIn(UnstableApi::class)
internal fun playerLoadControl(): LoadControl {
    val allocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)
    val budgeted = DefaultLoadControl.Builder()
        .setAllocator(allocator)
        .setTargetBufferBytes(BUFFER_BYTES)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()
    return LoadsWhenRunningOut(budgeted, allocator)
}

/**
 * Media3's load control with its one buffer budget, passed only while playback is running out and never past a ceiling.
 * The budget counts all streams together, so a large picture alone could fill it, and a newly picked sound in its own
 * stream would never load. Past the budget Media3 still reads only the stream furthest behind.
 *
 * Every call is written out because Kotlin's `by` does not forward a Java interface's default methods.
 */
@OptIn(UnstableApi::class)
private class LoadsWhenRunningOut(
    private val budgeted: DefaultLoadControl,
    private val allocator: DefaultAllocator,
) : LoadControl {
    // The budgeted answer comes first so it is asked every time: it remembers its last one.
    override fun shouldContinueLoading(parameters: LoadControl.Parameters) =
        budgeted.shouldContinueLoading(parameters) || isRunningOut(parameters)

    private fun isRunningOut(parameters: LoadControl.Parameters) =
        parameters.bufferedDurationUs < RUNNING_OUT_US && allocator.totalBytesAllocated < CEILING_BYTES

    override fun shouldStartPlayback(parameters: LoadControl.Parameters) = budgeted.shouldStartPlayback(parameters)

    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaPeriodId,
        bufferedDurationUs: Long,
    ) = budgeted.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)

    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = budgeted.onTracksSelected(parameters, trackGroups, trackSelections)

    override fun onPrepared(playerId: PlayerId) = budgeted.onPrepared(playerId)

    override fun onStopped(playerId: PlayerId) = budgeted.onStopped(playerId)

    override fun onReleased(playerId: PlayerId) = budgeted.onReleased(playerId)

    override fun getAllocator(playerId: PlayerId) = budgeted.getAllocator(playerId)

    override fun getBackBufferDurationUs(playerId: PlayerId) = budgeted.getBackBufferDurationUs(playerId)

    override fun retainBackBufferFromKeyframe(playerId: PlayerId) = budgeted.retainBackBufferFromKeyframe(playerId)
}
