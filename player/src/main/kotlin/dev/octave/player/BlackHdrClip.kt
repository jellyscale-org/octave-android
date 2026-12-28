@file:OptIn(UnstableApi::class)

package dev.octave.player

import android.content.Context
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource

/** Whether the display says, now, that it can show HDR in any format. */
fun displayShowsHdr(context: Context): Boolean = Screen(context).ranges().isNotEmpty()

/**
 * Two seconds of silent black in HDR10, bundled with the app, played at once on [view], where its last frame stays.
 * A surface takes one decoder at a time, so [release] it before another player shows there. Main thread only.
 */
class BlackHdrClip(context: Context, view: SurfaceView, onShown: () -> Unit, onFailed: () -> Unit) {
    private val player = ExoPlayer.Builder(context.applicationContext).setUsePlatformDiagnostics(false).build()

    init {
        player.videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() = onShown()

            override fun onPlayerError(error: PlaybackException) = onFailed()
        })
        player.setVideoSurfaceView(view)
        val files = DefaultDataSource.Factory(context.applicationContext)
        val clip = MediaItem.fromUri("asset:///black-hdr10.mp4")
        player.setMediaSource(ProgressiveMediaSource.Factory(files, Extractors).createMediaSource(clip))
        player.playWhenReady = true
        player.prepare()
    }

    fun release() = player.release()
}
