package dev.octave.player

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.view.SurfaceView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.FileDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import java.io.IOException
import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient

/**
 * The Media3 player. Media is read with [client]; whatever it allows, no redirect is followed, no
 * authentication challenge is answered, no cookie is sent and nothing is cached. Its interceptors are
 * kept, as they may hold the app's address rules, so they must add no credential.
 */
fun VideoPlayer(context: Context, client: OkHttpClient): VideoPlayer = Media3VideoPlayer(context.applicationContext, client)

// shortcut: one fixed buffer size, unmeasured; tune it against the low-memory TV gate on the real box.
private const val BUFFER_BYTES = 32 * 1024 * 1024

// Only Dolby Digital and Dolby Digital Plus passed through have changed speed safely on a device; DTS hung one.
private val SPEED_SAFE_PASSTHROUGH = setOf(MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC)

@OptIn(UnstableApi::class)
private class Media3VideoPlayer(context: Context, client: OkHttpClient) : VideoPlayer, Player.Listener {
    // The folder of the link now loaded, set in load(): every address read for it must stay inside it.
    @Volatile
    private var folderGuard: FolderGuard? = null

    private val mediaClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .authenticator(Authenticator.NONE)
        .proxyAuthenticator(Authenticator.NONE)
        .cookieJar(CookieJar.NO_COOKIES)
        .cache(null)
        .addInterceptor(Interceptor { chain ->
            val guard = folderGuard
            val url = chain.request().url
            if (guard != null && !guard.allows(url)) throw IOException("Refused: outside the media link's folder")
            chain.proceed(chain.request())
        })
        .build()

    private val player: ExoPlayer

    private var listener: ((PlayerState) -> Unit)? = null
    private var failure: PlayerFailure? = null
    private var firstFrameShown = false
    private val subtitles = Subtitles(context)
    private var audioId: String? = null
    private var subtitleChoice: SubtitleChoice = SubtitleChoice.Automatic
    private var chapters: List<Chapter> = emptyList()
    private var wantedSpeed = 1f
    private val screen = Screen(context)
    private val decoders = Decoders(context, screen)
    private val renderers = SurroundRenderers(context, decoders, ::onSoundOutputChanged)
    private val facts = PlayingFacts(decoders, screen, ::publish, ::onSoundStarts, ::onSoundPlays)
    private val frameRate = FrameRate()

    // The sound is off for a moment so that it starts again with a fresh choice of output.
    private var reopeningSound = false
    private var switchPending = false
    private var switchApplied = false
    private var switchFailed = false

    // A new sound can fail once its decoder starts or decodes, so its switch ends when it plays, or when
    // its decoder has started while paused.
    private var switchWaitsForSound = false
    private var beforeSwitch: Choices? = null

    // Asked for during a sound switch, to apply once it ends.
    private var heldAudioId: String? = null
    private var heldSpeed: Float? = null

    private var released = false

    override var state = PlayerState()
        private set

    init {
        // Media3's messages and errors can carry the media link.
        Log.setLogLevel(Log.LOG_LEVEL_OFF)
        val loadControl = DefaultLoadControl.Builder()
            .setTargetBufferBytes(BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        val movieSound = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        player = ExoPlayer.Builder(context, renderers)
            .setLooper(Looper.getMainLooper())
            .setLoadControl(loadControl)
            .setAudioAttributes(movieSound, true)
            .setHandleAudioBecomingNoisy(true)
            // No playback reports to the platform's metrics service.
            .setUsePlatformDiagnostics(false)
            .build()
        // FrameRate asks for the film's rate itself, also where the switch is not seamless.
        player.videoChangeFrameRateStrategy = C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
        player.addListener(this)
        player.addAnalyticsListener(facts)
        screen.listen(::publish)
    }

    override fun setListener(listener: ((PlayerState) -> Unit)?) {
        this.listener = listener
    }

    override fun show(view: SurfaceView?) {
        player.setVideoSurfaceView(view)
        frameRate.show(view)
        publish()
    }

    override fun showSubtitles(container: ViewGroup?) = subtitles.show(container)

    override fun setSubtitleLook(look: SubtitleLook) {
        subtitles.look = look
    }

    override fun selectAudio(id: String) {
        requestAudio(id)
        publish()
    }

    override fun selectSubtitles(choice: SubtitleChoice) {
        startSwitch(subtitleSwitches(choice), sound = false)
        subtitleChoice = choice
        applyChoices()
        publish()
    }

    override fun setSpeed(speed: Float) {
        requestSpeed(speed)
        publish()
    }

    override fun load(media: Media) {
        failure = null
        firstFrameShown = false
        facts.reset()
        frameRate.clear()
        reopeningSound = false
        endSwitch()
        switchFailed = false
        // The speed is kept across loads; a sound track asked for belongs to the media before.
        heldSpeed?.let { wantedSpeed = it }
        forgetHeld()
        audioId = media.audioId
        subtitleChoice = media.subtitles
        chapters = media.chapters
        val link = Uri.parse(media.link)
        val dataSources = dataSourcesFor(link)
        // Every address read for this link must stay in its folder, on its origin. A link at the server's
        // root covers the whole server, so it is refused rather than guarded.
        folderGuard = mediaFolderGuardOf(link)
        val rootLink = folderGuard == null && link.scheme?.lowercase() in setOf("http", "https")
        if (dataSources == null || rootLink) {
            // The previous media's position and length must not outlive it.
            player.clearMediaItems()
            chapters = emptyList()
            fail(PlayerFailure.UNSUPPORTED)
            return
        }
        // A playlist is read as HLS: its segments are named inside its own folder, on the same origin the
        // one client reaches. Anything else is one whole file, which cannot name further addresses.
        val item = MediaItem.fromUri(link)
        val source = if (link.path?.endsWith(".m3u8") == true) {
            HlsMediaSource.Factory(dataSources)
                .setLoadErrorHandlingPolicy(FinalRefusals)
                .createMediaSource(item)
        } else {
            ProgressiveMediaSource.Factory(dataSources, Extractors)
                .setLoadErrorHandlingPolicy(FinalRefusals)
                .createMediaSource(item)
        }
        player.setMediaSource(source, media.startPositionMs)
        applyChoices()
        reportChapterStarts()
        player.playWhenReady = true
        player.prepare()
        // Media3 reports later; the previous media's end or failure must not linger until then.
        publish()
    }

    override fun play() {
        player.playWhenReady = true
    }

    override fun pause() {
        player.playWhenReady = false
    }

    override fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    override fun positionMs(): Long = player.currentPosition

    override fun release() {
        if (released) return
        released = true
        listener = null
        subtitles.show(null)
        frameRate.show(null)
        screen.stopListening()
        player.removeListener(this)
        player.release()
    }

    override fun onRenderedFirstFrame() {
        firstFrameShown = true
    }

    // Fail rather than play sound without picture, or picture without sound.
    override fun onTracksChanged(tracks: Tracks) {
        val undecodable = listOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO)
            .any { type -> tracks.containsType(type) && !tracks.isTypeSupported(type, true) }
        if (undecodable) return fail(PlayerFailure.DECODER_UNAVAILABLE)
        val soundStopped = reopeningSound && !tracks.isTypeSelected(C.TRACK_TYPE_AUDIO)
        if (soundStopped) reopeningSound = false
        if (switchPending && !reopeningSound && !soundStopped) switchApplied = true
        // The file's tracks are known only now.
        applyChoices()
        applySpeed()
    }

    override fun onCues(cueGroup: CueGroup) = subtitles.draw(cueGroup.cues)

    override fun onPlayerError(error: PlaybackException) {
        val fallback = beforeSwitch
        if (!switchPending || fallback == null) return fail(failureFor(error.errorCode))
        // The change broke playback: put back what played before it, where it was, and nothing asked for meanwhile.
        audioId = fallback.audioId
        subtitleChoice = fallback.subtitles
        wantedSpeed = fallback.speed
        forgetHeld()
        // Preparing again starts the sound afresh, so no reopening is needed.
        reopeningSound = false
        endSwitch()
        switchFailed = true
        applyChoices()
        applySpeed(reopens = false)
        player.prepare()
        publish()
    }

    override fun onEvents(player: Player, events: Player.Events) = publish()

    private fun applyChoices() {
        player.trackSelectionParameters = player.trackSelectionParameters.choosing(player.currentTracks, audioId, subtitleChoice, reopeningSound)
    }

    private fun subtitleSwitches(choice: SubtitleChoice): Boolean = when (choice) {
        SubtitleChoice.Automatic -> false
        SubtitleChoice.Off -> player.currentTracks.isTypeSelected(C.TRACK_TYPE_TEXT)
        is SubtitleChoice.Track -> player.currentTracks.wouldSwitchTo(C.TRACK_TYPE_TEXT, choice.id)
    }

    private fun choices() = Choices(audioId, subtitleChoice, wantedSpeed)

    // One sound switch at a time: a sound track or speed asked for during one waits for it to end.
    private fun soundSwitching() = switchPending && switchWaitsForSound

    private fun requestAudio(id: String) {
        if (soundSwitching()) {
            heldAudioId = id
            return
        }
        startSwitch(player.currentTracks.wouldSwitchTo(C.TRACK_TYPE_AUDIO, id), sound = true)
        audioId = id
        applyChoices()
        applySpeed()
    }

    private fun requestSpeed(speed: Float) {
        if (soundSwitching()) {
            heldSpeed = speed
            return
        }
        // Taken before the change, so that a failure goes back to the speed from before it.
        val before = choices()
        wantedSpeed = speed
        applySpeed(before)
    }

    private fun forgetHeld() {
        heldAudioId = null
        heldSpeed = null
    }

    /** The switch worked: what was asked for meanwhile applies now, and so does the speed it held at normal. */
    private fun finishSwitch() {
        endSwitch()
        val audio = heldAudioId
        val speed = heldSpeed
        forgetHeld()
        audio?.let(::requestAudio)
        if (speed == null) return applySpeed()
        requestSpeed(speed)
    }

    private fun startSwitch(switches: Boolean, sound: Boolean, before: Choices = choices()) {
        if (!switches) return
        if (!switchPending) beforeSwitch = before
        switchWaitsForSound = switchWaitsForSound || sound
        switchPending = true
        switchApplied = false
        switchFailed = false
    }

    private fun endSwitch() {
        switchWaitsForSound = false
        switchPending = false
        switchApplied = false
        beforeSwitch = null
    }

    private fun playingSound(): Format? = player.currentTracks.selectedFormat(C.TRACK_TYPE_AUDIO)

    private fun passesThrough(sound: Format?): Boolean = sound?.sampleMimeType?.let { renderers.sink?.passesThrough(it) } == true

    private fun speedUnavailable(sound: Format?): SpeedUnavailable? {
        if (sound == null || !passesThrough(sound)) return null
        if (sound.sampleMimeType !in SPEED_SAFE_PASSTHROUGH) return SpeedUnavailable.FORMAT_PASSED_THROUGH
        if (!decoders.canDecode(sound)) return SpeedUnavailable.CANNOT_DECODE
        return null
    }

    /**
     * Sound passed through keeps its own speed, so other speeds decode it here, or stay normal where they cannot.
     * [reopens] is false where playback is prepared afresh anyway.
     */
    private fun applySpeed(before: Choices = choices(), reopens: Boolean = true) {
        val sound = playingSound()
        val speed = if (speedUnavailable(sound) == null) wantedSpeed else 1f
        val sink = renderers.sink
        val decode = speed != 1f
        // With the sound off, as while it reopens, its format is unknown: flipping now would undo the reopen.
        if (sound != null && sink != null && sink.decodeOnly != decode) {
            sink.decodeOnly = decode
            if (reopens && passesThrough(sound)) reopenSound(before)
        }
        // Sound that may still pass through must not change speed, so another speed waits until the new sound plays.
        player.setPlaybackSpeed(if (soundSwitching()) 1f else speed)
    }

    private fun reopenSound(before: Choices = choices()) {
        if (!player.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO)) return
        startSwitch(true, sound = true, before)
        reopeningSound = true
        applyChoices()
    }

    // A sound system or TV was switched on or off: start the sound again on an output that works now.
    private fun onSoundOutputChanged() {
        // Heard from the sound output, which can tell after the player has gone.
        if (released) return
        // The new output may pass the sound through, so it restarts first and its speed waits for it.
        val encoded = playingSound()?.sampleMimeType.let { it != null && it != MimeTypes.AUDIO_RAW }
        if (encoded && !reopeningSound) reopenSound()
        applySpeed()
        publish()
    }

    private fun onSoundStarts() {
        if (switchApplied && !player.playWhenReady) finishSwitch()
        publish()
    }

    private fun onSoundPlays() {
        if (switchApplied) finishSwitch()
        publish()
    }

    private fun syncFrameRate() {
        val onScreen = failure == null && player.playbackState in setOf(Player.STATE_BUFFERING, Player.STATE_READY)
        frameRate.request(frameRateToAsk(player.videoFormat?.frameRate, onScreen))
    }

    // Playing into a chapter changes nothing else, so the player has to be asked to say when it gets there.
    private fun reportChapterStarts() = chapters.forEach { chapter ->
        player.createMessage { _, _ -> publish() }
            .setPosition(chapter.startMs)
            .setLooper(Looper.getMainLooper())
            .setDeleteAfterDelivery(false)
            .send()
    }

    private fun chapterPlaying(): Int? {
        val position = player.currentPosition
        return chapters.indexOfLast { it.startMs <= position }.takeIf { it >= 0 }
    }

    private fun dataSourcesFor(link: Uri): DataSource.Factory? = when (link.scheme?.lowercase()) {
        "http", "https" -> OkHttpDataSource.Factory(mediaClient)
        "file" -> FileDataSource.Factory()
        else -> null
    }

    private fun fail(reason: PlayerFailure) {
        failure = reason
        endSwitch()
        forgetHeld()
        player.playWhenReady = false
        player.stop()
        publish()
    }

    private fun publish() {
        syncFrameRate()
        val settled = player.playbackState == Player.STATE_ENDED || (!switchWaitsForSound && player.playbackState == Player.STATE_READY)
        if (switchApplied && settled) finishSwitch()
        val sound = playingSound()
        val size = player.videoSize
        val next = PlayerState(
            phase = phase(),
            playWhenReady = player.playWhenReady,
            firstFrameShown = firstFrameShown,
            durationMs = player.duration.takeIf { it != C.TIME_UNSET },
            pictureAspectRatio = (size.width * size.pixelWidthHeightRatio / size.height).takeIf { size.width > 0 && size.height > 0 },
            failure = failure,
            suppressed = player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            audioTracks = player.currentTracks.audioTracks(),
            subtitleTracks = player.currentTracks.subtitleTracks(),
            speed = player.playbackParameters.speed,
            chapter = chapterPlaying(),
            picture = facts.picture(player),
            sound = facts.sound(player),
            speedUnavailable = speedUnavailable(sound),
            speedLosesSurround = passesThrough(sound),
            switchingTrack = switchPending,
            trackSwitchFailed = switchFailed,
        )
        if (next == state) return
        state = next
        listener?.invoke(next)
    }

    private fun phase(): PlayerPhase {
        if (failure != null) return PlayerPhase.FAILED
        return when (player.playbackState) {
            Player.STATE_BUFFERING -> PlayerPhase.BUFFERING
            Player.STATE_READY -> PlayerPhase.READY
            Player.STATE_ENDED -> PlayerPhase.ENDED
            else -> PlayerPhase.IDLE
        }
    }
}

/** What played before a change, to go back to if the change fails. */
private data class Choices(val audioId: String?, val subtitles: SubtitleChoice, val speed: Float)

/**
 * The addresses one media link may read: its own origin and folder only. The link's folder is its path up to
 * and including the last slash; a root folder guards nothing, so such a link has no guard and is refused in
 * load(). Dot segments arrive already resolved, as the client requests them.
 */
private class FolderGuard(
    private val scheme: String,
    private val host: String,
    private val port: Int,
    private val folder: String,
) {
    fun allows(url: HttpUrl): Boolean {
        if (url.scheme != scheme || url.host != host || url.port != port) return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        if (!url.encodedPath.startsWith(folder)) return false
        // An escaped slash or backslash after the folder may be decoded by the server into another folder.
        val afterFolder = url.encodedPath.substring(folder.length)
        return !afterFolder.contains("%2f", ignoreCase = true) && !afterFolder.contains("%5c", ignoreCase = true)
    }
}

private fun mediaFolderGuardOf(link: Uri): FolderGuard? {
    val scheme = link.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = link.host ?: return null
    val path = link.encodedPath ?: return null
    val folder = path.substring(0, path.lastIndexOf('/') + 1)
    if (folder.isEmpty() || folder == "/") return null
    val port = link.port.takeIf { it != -1 } ?: if (scheme == "https") 443 else 80
    return FolderGuard(scheme, host, port, folder)
}
