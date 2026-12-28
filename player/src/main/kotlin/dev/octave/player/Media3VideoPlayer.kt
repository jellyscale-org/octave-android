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
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import okhttp3.Authenticator
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import java.io.IOException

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
    private val mediaClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .authenticator(Authenticator.NONE)
        .proxyAuthenticator(Authenticator.NONE)
        .cookieJar(CookieJar.NO_COOKIES)
        .cache(null)
        .build()

    private val player: ExoPlayer
    private val pictureSubtitles: PictureTimeline
    private val textSubtitles: TextTimeline

    private var listener: ((PlayerState) -> Unit)? = null
    private var failure: PlayerFailure? = null
    private var firstFrameShown = false
    private val subtitles = Subtitles(context)
    private var audioId: String? = null
    private var subtitleChoice: SubtitleChoice = SubtitleChoice.Automatic
        set(value) {
            field = value
            textSubtitles.chosen = value == SubtitleChoice.Text
            pictureSubtitles.chosen = value == SubtitleChoice.Pictures
            drawSubtitles()
        }
    private var chapters: List<Chapter> = emptyList()
    private var wantedSpeed = 1f
    private val screen = Screen(context)
    private var screenShowsHdr = false
    private val decoders = Decoders(context, screen)
    private val renderers = SurroundRenderers(context, decoders, ::onSoundOutputChanged)
    private val facts = PlayingFacts(decoders, screen, ::publish, ::onSoundStarts, ::onSoundPlays)
    private val frameRate = FrameRate()
    private val soundRestarts = SoundRestarts()
    private val streamMoves = StreamMoves()

    // The film's frame rate, kept while Media3 turns the picture off for a moment to recover or prepare again: a TV
    // changing mode can drop its HDMI sound, which would kill the sound output once more.
    private var filmFps: Float? = null

    // The sound is off for a moment so that it starts again with a fresh choice of output.
    private var reopeningSound = false
    private var switchPending = false
    private var switchApplied = false
    private var switchFailed = false

    // A new sound can fail once its decoder starts or decodes, so its switch ends when it plays, or when
    // its decoder has started while paused.
    private var switchWaitsForSound = false
    private var beforeSwitch: Choices? = null

    // The sound track that played before a change of sound track, while the new one may still fail.
    private val soundTrial = SoundTrial()
    private var failedAudioId: String? = null

    // Asked for during a sound switch, to apply once it ends.
    private var heldAudioId: String? = null
    private var heldSpeed: Float? = null

    private var released = false

    // The film opens once the TV has taken its frame rate. Until then it says what the viewer asked, play or pause.
    private val screenSwitch = ScreenSwitch(::openFilm)
    private var wantsToPlay = false

    // Media3 paused the film itself for its sound, until asked to play or pause.
    private var pausedForSound = false

    // Counts the changes of the sound output, so a viewer of the state can read the output's facts again.
    private var soundOutputChanges = 0

    // What the last failed load of the film showed, until a load of its picture or sound completes or it can play again.
    private var loadTrouble: LoadTrouble? = null

    // Each load's end, heard for what a failed one showed: the last answer, or its absence, is what the film waits on.
    private val loads = object : AnalyticsListener {
        override fun onLoadError(
            eventTime: AnalyticsListener.EventTime,
            loadEventInfo: LoadEventInfo,
            mediaLoadData: MediaLoadData,
            error: IOException,
            wasCanceled: Boolean,
        ) {
            loadTrouble = troubleAfterFailed(loadTrouble, mediaLoadData, error)
            publish()
        }

        override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo, mediaLoadData: MediaLoadData) {
            val after = troubleAfterLoaded(loadTrouble, mediaLoadData)
            if (after == loadTrouble) return
            loadTrouble = after
            publish()
        }
    }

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
        pictureSubtitles = PictureTimeline(player, ::drawSubtitles)
        textSubtitles = TextTimeline(player, ::drawSubtitles)
        player.addListener(this)
        player.addAnalyticsListener(facts)
        player.addAnalyticsListener(loads)
        screen.listen(::onScreenChanged)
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

    override fun setSubtitlePictures(pictures: SubtitlePictures?) {
        if (released) return
        pictureSubtitles.pictures = pictures
    }

    override fun setSubtitleText(text: SubtitleText?) {
        if (released) return
        textSubtitles.text = text
    }

    override fun setSubtitleLook(look: SubtitleLook) {
        subtitles.look = look
    }

    override fun setSubtitlesCovered(share: Float) {
        subtitles.covered = share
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
        loadTrouble = null
        pausedForSound = false
        screenSwitch.begin()
        firstFrameShown = false
        screenShowsHdr = screen.ranges().isNotEmpty()
        soundRestarts.refill()
        streamMoves.reset()
        facts.reset()
        frameRate.clear()
        frameRate.forced = media.matchFrameRate
        renderers.sink?.let {
            it.notSentAsIs = media.notSentAsIs
            it.onlyReported = media.onlyReported
        }
        filmFps = null
        reopeningSound = false
        endSwitch()
        switchFailed = false
        soundTrial.end()
        failedAudioId = null
        // The speed is kept across loads; a sound track asked for belongs to the media before.
        heldSpeed?.let { wantedSpeed = it }
        forgetHeld()
        audioId = media.audioId
        pictureSubtitles.pictures = null
        textSubtitles.text = null
        subtitleChoice = media.subtitles
        chapters = media.chapters
        val link = Uri.parse(media.link)
        // Every address read for this link stays in its folder, on its origin, however long its loads run.
        val dataSources = mediaDataSources(mediaClient, link)
        if (dataSources == null) {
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
        wantsToPlay = true
        player.playWhenReady = false
        player.prepare()
        // Media3 reports later; the previous media's end or failure must not linger until then.
        publish()
    }

    override fun play() = setPlaying(true)

    override fun pause() = setPlaying(false)

    private fun setPlaying(play: Boolean) {
        wantsToPlay = play
        pausedForSound = false
        if (!screenSwitch.waiting) {
            player.playWhenReady = play
            return
        }
        // Media3 is held back meanwhile, so it says nothing of this.
        publish()
    }

    override fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    override fun positionMs(): Long = player.currentPosition

    // Media3 promises nothing of a released player, so a late read gets the start.
    override fun bufferedMs(): Long {
        if (released) return 0
        return player.bufferedPosition
    }

    override fun release() {
        if (released) return
        released = true
        listener = null
        screenSwitch.stop()
        subtitles.show(null)
        pictureSubtitles.release()
        textSubtitles.text = null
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
        // A sound nothing here reads doesn't count: the picture plays on without it.
        val read = Tracks(tracks.groups.filterNot { it.getTrackFormat(0).sampleMimeType == UNREAD_SOUND })
        val undecodable = listOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO)
            .any { type -> read.containsType(type) && !read.isTypeSupported(type, true) }
        if (undecodable) return fail(PlayerFailure.DECODER_UNAVAILABLE)
        val soundStopped = reopeningSound && !tracks.isTypeSelected(C.TRACK_TYPE_AUDIO)
        if (soundStopped) reopeningSound = false
        if (switchPending && !reopeningSound && !soundStopped) switchApplied = true
        // The file's tracks are known only now.
        applyChoices()
        applySpeed()
    }

    // Once Media3 has lost the audio focus, it says so of every later pause too, a failure's included: only a film
    // meant to play now counts. onEvents publishes it.
    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        val playing = wantsToPlay && !screenSwitch.waiting && failure == null
        if (!soundPaused(playWhenReady, reason, playing)) return
        pausedForSound = true
        wantsToPlay = false
    }

    override fun onCues(cueGroup: CueGroup) = drawSubtitles()

    // The one place that says whether the film's own subtitles or those handed in are drawn, so never both.
    private fun drawSubtitles() {
        // The player still holds the film's own line for a moment after Off.
        if (subtitleChoice == SubtitleChoice.Off) return subtitles.draw(emptyList(), ownPlaces = false)
        if (subtitleChoice == SubtitleChoice.Pictures) return subtitles.draw(pictureSubtitles.cues, ownPlaces = true)
        if (subtitleChoice == SubtitleChoice.Text) return subtitles.draw(textSubtitles.cues, ownPlaces = false)
        val format = player.currentTracks.selectedFormat(C.TRACK_TYPE_TEXT)
        subtitles.draw(player.currentCues.cues, ownPlaces = format?.hasOwnStyle() == true)
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) =
        soundTrial.jumped(newPosition.positionMs - oldPosition.positionMs)

    override fun onPlayerError(error: PlaybackException) {
        val sound = playingSound()
        android.util.Log.w(LOG_TAG, describe(error, sound?.sampleMimeType, passesThrough(sound)))
        // Before any switch is judged: a moved stream says nothing of the sound or the picture.
        if (streamMoves.take(error, player.currentPosition)) return prepareAgain()
        val fallback = beforeSwitch
        if (!switchPending || fallback == null) return failOrRestart(error, passesThrough(sound))
        // The change broke playback: put back what played before it, where it was, and nothing asked for meanwhile.
        goBack(fallback, soundFailed = failedOnSound(error, passesThrough(sound)))
    }

    // Back on the sound before, it gets its restarts: it may change the output's format, which can drop the TV's sound
    // again. Only a failure of the sound says the track switched to failed. A sound gone back to that is still on trial
    // stays on it, so its own failure goes back further; back on the sound before the trial, a failure ends the film.
    private fun goBack(to: Choices, soundFailed: Boolean) {
        if (to.audioId != audioId) {
            if (soundFailed) failedAudioId = audioId
            if (to.audioId == soundTrial.before) soundTrial.end()
            soundRestarts.refill()
        }
        audioId = to.audioId
        subtitleChoice = to.subtitles
        wantedSpeed = to.speed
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

    // The film can play again: whatever a load showed before is over.
    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_READY) loadTrouble = null
    }

    override fun onEvents(player: Player, events: Player.Events) {
        // Ask for the film's rate as soon as its tracks are known: the TV changes its mode while the film still loads.
        // A film loaded again may bring the same tracks, which Media3 does not report as a change.
        if (!player.currentTracks.isEmpty) {
            syncFrameRate()
            screenSwitch.rateKnown(filmFps, frameRate.switching())
            if (screenSwitch.holdsSound) applyChoices()
        }
        pictureSubtitles.sync()
        textSubtitles.sync()
        publish()
    }

    // The same source, read again from where playback stands, with the choices and the paused state it had.
    private fun prepareAgain() {
        player.prepare()
        publish()
    }

    // A sound output that died, as when the TV drops its HDMI sound, is opened again where playback stands. Past that,
    // a sound switched to that fails while on trial goes back to the one before it, with the subtitles and speed since.
    private fun failOrRestart(error: PlaybackException, soundPassedThrough: Boolean) {
        if (soundRestarts.take(error.errorCode)) return prepareAgain()
        val onTrial = soundTrial.onTrial(player.currentPosition)
        if (!onTrial || !failedOnSound(error, soundPassedThrough)) return fail(failureOf(error, soundPassedThrough))
        goBack(choices().copy(audioId = soundTrial.before), soundFailed = true)
    }

    private fun applyChoices() {
        val soundOff = reopeningSound || screenSwitch.holdsSound
        player.trackSelectionParameters = player.trackSelectionParameters.choosing(player.currentTracks, audioId, subtitleChoice, soundOff)
    }

    // The TV has taken the film's rate and settled: its sound opens on the output the TV ends with, and it plays if asked.
    private fun openFilm() {
        applyChoices()
        applySpeed()
        player.playWhenReady = wantsToPlay
        publish()
    }

    private fun onScreenChanged() {
        screenSwitch.displayChanged(screen.refreshRate())
        publish()
    }

    private fun subtitleSwitches(choice: SubtitleChoice): Boolean = when (choice) {
        SubtitleChoice.Automatic -> false
        SubtitleChoice.Off, SubtitleChoice.Text, SubtitleChoice.Pictures ->
            player.currentTracks.isTypeSelected(C.TRACK_TYPE_TEXT)
        is SubtitleChoice.Track ->
            player.currentTracks.wouldSwitchTo(C.TRACK_TYPE_TEXT, player.currentTracks.subtitleGroupId(choice))
    }

    private fun choices() = Choices(audioId, subtitleChoice, wantedSpeed)

    // One sound switch at a time: a sound track or speed asked for during one waits for it to end.
    private fun soundSwitching() = switchPending && switchWaitsForSound

    private fun requestAudio(id: String) {
        failedAudioId = null
        if (soundSwitching()) {
            heldAudioId = id
            return
        }
        val switches = player.currentTracks.wouldSwitchTo(C.TRACK_TYPE_AUDIO, id)
        startSwitch(switches, sound = true)
        if (switches) soundTrial.switched(from = audioId, to = id, positionMs = player.currentPosition)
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
        soundOutputChanges++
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
        soundRestarts.refill()
        if (switchApplied) finishSwitch()
        publish()
    }

    private fun syncFrameRate() {
        // The track's rate, stated by the file, is known before the picture's own.
        listOf(player.videoFormat, player.currentTracks.selectedFormat(C.TRACK_TYPE_VIDEO))
            .firstNotNullOfOrNull { format -> format?.frameRate?.takeIf { it > 0f } }
            ?.let { filmFps = it }
        val onScreen = failure == null && player.playbackState in setOf(Player.STATE_BUFFERING, Player.STATE_READY)
        frameRate.request(frameRateToAsk(filmFps, onScreen))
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

    private fun fail(reason: PlayerFailure) {
        failure = reason
        screenSwitch.stop()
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
        val opening = screenSwitch.waiting
        val next = PlayerState(
            phase = if (opening) PlayerPhase.BUFFERING else phase(),
            playWhenReady = if (opening) wantsToPlay else player.playWhenReady,
            firstFrameShown = firstFrameShown && !opening,
            durationMs = player.duration.takeIf { it != C.TIME_UNSET },
            pictureAspectRatio = (size.width * size.pixelWidthHeightRatio / size.height).takeIf { size.width > 0 && size.height > 0 },
            failure = failure,
            suppressed = player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            pausedForSound = pausedForSound,
            audioTracks = player.currentTracks.audioTracks(),
            subtitleTracks = player.currentTracks.subtitleTracks(),
            tracksKnown = !player.currentTracks.isEmpty,
            speed = player.playbackParameters.speed,
            chapter = chapterPlaying(),
            picture = facts.picture(player),
            screenShowsHdr = screenShowsHdr,
            tvTakesRate = screenSwitch.holdsSound,
            sound = facts.sound(player),
            speedUnavailable = speedUnavailable(sound),
            speedLosesSurround = passesThrough(sound),
            switchingTrack = switchPending,
            trackSwitchFailed = switchFailed,
            failedAudioId = failedAudioId,
            soundOutputChanges = soundOutputChanges,
            loading = player.isLoading,
            loadTrouble = loadTrouble,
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
