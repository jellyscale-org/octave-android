@file:OptIn(UnstableApi::class)

package dev.octave.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.CompositeSequenceableLoaderFactory
import androidx.media3.exoplayer.source.DefaultCompositeSequenceableLoaderFactory
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.SequenceableLoader
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.DefaultAllocator

// shortcut: neither size is measured on a low-memory TV; tune them against its memory limits on the real box.
private const val BUFFER_BYTES = 32 * 1024 * 1024

// No load starts past this, though one under way finishes. The budget and a 6 s segment at 100 Mb/s need 104 MiB.
private const val CEILING_BYTES = 128 * 1024 * 1024

// Streams this close load side by side, as their segments seldom end at the same instant.
private const val LEVEL_US = 1_000_000L

// What Media3 needs buffered to play again after running out.
private const val RUNNING_OUT_US = DefaultLoadControl.DEFAULT_BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS * 1_000L

internal fun playerLoadControl(): LoadControl {
    val allocator = DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE)
    val budgeted = DefaultLoadControl.Builder()
        .setAllocator(allocator)
        .setTargetBufferBytes(BUFFER_BYTES)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()
    return LoadsWhenRunningOut(budgeted, allocator)
}

internal fun playerLoaders(): CompositeSequenceableLoaderFactory = StragglerAloneFactory()

/**
 * Media3's loader for a film in several streams, except while one stream is behind the others. Media3 starts that one,
 * and in the same call any stream it thereby drew level with, so after a sound change the picture stays a segment ahead
 * of the sound for the rest of the film and holds a segment more memory. Here the stream behind loads alone until it has
 * caught up. Remove this if Media3 changes that:
 * https://github.com/androidx/media/blob/1.11.1/libraries/exoplayer/src/main/java/androidx/media3/exoplayer/source/CompositeSequenceableLoader.java
 */
private class StragglerAloneFactory : CompositeSequenceableLoaderFactory {
    private val stock = DefaultCompositeSequenceableLoaderFactory()

    override fun empty() = stock.empty()

    // The interface still requires it.
    @Deprecated("Media3 asks through create.")
    @Suppress("DEPRECATION")
    override fun createCompositeSequenceableLoader(vararg loaders: SequenceableLoader) =
        stock.createCompositeSequenceableLoader(*loaders)

    override fun create(loaders: List<SequenceableLoader>, loaderTrackTypes: List<List<Int>>): SequenceableLoader {
        val together = stock.create(loaders, loaderTrackTypes)
        if (loaders.size < 2) return together
        return StragglerAlone(loaders, together)
    }
}

private class StragglerAlone(
    private val streams: List<SequenceableLoader>,
    private val together: SequenceableLoader,
) : SequenceableLoader by together {
    override fun continueLoading(loadingInfo: LoadingInfo): Boolean {
        val positions = streams.map { it.nextLoadPositionUs }.filter { it != C.TIME_END_OF_SOURCE }
        if (positions.isEmpty() || positions.max() - positions.min() <= LEVEL_US) {
            return together.continueLoading(loadingInfo)
        }
        val behind = behind(positions.min(), loadingInfo.playbackPositionUs)
        // Counted rather than `any`, so that every one of them is asked.
        val started = behind.count { it.continueLoading(loadingInfo) } > 0
        // A stream that finds its end starts no load, so nothing would ask the others again.
        if (started && behind.none { it.isLoading }) continueLoading(loadingInfo)
        return started
    }

    // Media3's own choice: the stream furthest behind, and any already behind playback.
    private fun behind(furthestBehindUs: Long, playbackPositionUs: Long) = streams.filter {
        val next = it.nextLoadPositionUs
        next != C.TIME_END_OF_SOURCE && (next == furthestBehindUs || next <= playbackPositionUs)
    }
}

/**
 * Media3 1.11.1 workaround: `DefaultLoadControl` shares one buffer budget across all streams, so a large picture
 * stream alone could fill it and starve a newly picked separate sound stream. This allows loading past the budget
 * while playback is running out (up to [CEILING_BYTES]); past the budget, [playerLoaders] loads only the stream behind.
 *
 * Every call is written out because Kotlin's `by` does not forward a Java interface's default methods.
 */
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
