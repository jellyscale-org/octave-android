package dev.octave.player

import android.content.Context
import android.media.MediaCodec
import android.net.Uri
import android.os.Handler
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
import androidx.media3.exoplayer.ExoPlaybackException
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
    private var pictureFailureDetail: String? = null
    private var nativeDvStatus: NativeDolbyVisionStatus? = null
    @Volatile
    private var nativeAttemptedDecoder: String? = null
    @Volatile
    private var nativeAttemptedInput: String? = null
    private var nativePlayingLogged = false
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
    private val main = Handler(Looper.getMainLooper())
    private var currentMedia: Media? = null
    @Volatile
    private var conversionSession: DolbyVisionConversionSession? = null
    @Volatile
    private var nativeDolbyVisionOnly = false
    @Volatile
    private var loadGeneration = 0L
    private var conversionFallbackFacts: DolbyVisionConversionFacts? = null
    private val screen = Screen(context)
    private var screenShowsHdr = false
    private val decoders = Decoders(context, screen)
    private val renderers = SurroundRenderers(
        context = context,
        decoders = decoders,
        onOutputChanged = ::onSoundOutputChanged,
        currentConversion = { conversionSession },
        requireDolbyVisionOnly = { nativeDolbyVisionOnly },
        onVideoDecoderAttempted = ::onVideoDecoderAttempted,
        onVideoDecoderConfigured = ::onVideoDecoderConfigured,
        onVideoOutputFormatChanged = ::onVideoOutputFormatChanged,
    )
    private val facts = PlayingFacts(decoders, screen, ::currentConversionFacts, ::publish, ::onSoundStarts, ::onSoundPlays)
    private val frameRate = FrameRate()
    private val soundRestarts = SoundRestarts()
    private val streamMoves = StreamMoves()
    private val hlsRenditions = HlsRenditionIndex()

    // The film's frame rate, kept while Media3 turns the picture off for a moment to recover or prepare again: a TV
    // changing mode can drop its HDMI sound, which would kill the sound output once more.
    private var filmFps: Float? = null

    // The sound track that played before a change of sound track, while the new one may still fail, and any
    // in-flight switch, audio reopen, rollback snapshot, and queued audio/speed requests.
    private val switches = PlaybackSwitches()
    private val soundTrial = SoundTrial()
    private var failedAudioId: String? = null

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
        val movieSound = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        player = ExoPlayer.Builder(context, renderers)
            .setLooper(Looper.getMainLooper())
            .setLoadControl(playerLoadControl())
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
        switches.start(subtitleSwitches(choice), sound = false, before = choices())
        subtitleChoice = choice
        applyChoices()
        publish()
    }

    override fun setSpeed(speed: Float) {
        requestSpeed(speed)
        publish()
    }

    override fun load(media: Media) {
        loadMedia(
            media = media,
            allowConversion = true,
            fallbackFacts = null,
            initialPlayWhenReady = true,
            preservedPictures = null,
            preservedText = null,
        )
    }

    private fun loadMedia(
        media: Media,
        allowConversion: Boolean,
        fallbackFacts: DolbyVisionConversionFacts?,
        initialPlayWhenReady: Boolean,
        preservedPictures: SubtitlePictures?,
        preservedText: SubtitleText?,
    ) {
        loadGeneration++
        currentMedia = media
        conversionFallbackFacts = fallbackFacts
        nativeDolbyVisionOnly = usesNativeDolbyVisionOnly(media.dolbyVisionProfile7Mode)
        failure = null
        pictureFailureDetail = null
        nativeDvStatus = null
        nativeAttemptedDecoder = null
        nativeAttemptedInput = null
        nativePlayingLogged = false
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
        // The speed is kept across loads; a sound track asked for belongs to the media before.
        switches.resetForLoad()?.let { wantedSpeed = it }
        soundTrial.end()
        failedAudioId = null
        audioId = media.audioId
        hlsRenditions.reset()
        pictureSubtitles.pictures = preservedPictures
        textSubtitles.text = preservedText
        subtitleChoice = media.subtitles
        chapters = media.chapters
        val link = Uri.parse(media.link)
        // Every address read for this link stays in its folder, on its origin, however long its loads run.
        val dataSources = mediaDataSources(mediaClient, link)
        if (dataSources == null) {
            // The previous media's position and length must not outlive it.
            conversionSession = null
            player.clearMediaItems()
            chapters = emptyList()
            fail(PlayerFailure.UNSUPPORTED)
            return
        }
        var createdSession: DolbyVisionConversionSession? = null
        val session = if (allowConversion && usesDolbyVisionConversion(media.dolbyVisionProfile7Mode)) {
            if (!decoders.canConvertProfile7To81()) {
                markNeverConverted("Device cannot convert Profile 7 to 8.1")
                null
            } else {
                DolbyVisionConversionSession(
                    mode = media.dolbyVisionProfile7Mode,
                    onStatsChanged = { main.post { if (!released && conversionSession === createdSession) publish() } },
                    onAbort = { reason -> main.post { createdSession?.let { fallBackFromConversion(it, reason) } } },
                ).takeIf { it.active }?.also { createdSession = it }
                    ?: run {
                        markNeverConverted("Device cannot convert Profile 7 to 8.1")
                        null
                    }
            }
        } else {
            null
        }
        conversionSession = session
        // A playlist is read as HLS: its segments are named inside its own folder, on the same origin the
        // one client reaches. Anything else is one whole file, which cannot name further addresses.
        val item = MediaItem.fromUri(link)
        val source = if (link.path?.endsWith(".m3u8") == true) {
            HlsMediaSource.Factory(dataSources)
                .setPlaylistParserFactory(hlsRenditions.factory)
                .setLoadErrorHandlingPolicy(FinalRefusals)
                .setCompositeSequenceableLoaderFactory(playerLoaders())
                .createMediaSource(item)
        } else {
            ProgressiveMediaSource.Factory(dataSources, extractorsFor(session))
                .setLoadErrorHandlingPolicy(FinalRefusals)
                .createMediaSource(item)
        }
        player.setMediaSource(source, media.startPositionMs)
        applyChoices()
        reportChapterStarts()
        wantsToPlay = initialPlayWhenReady
        player.playWhenReady = false
        player.prepare()
        // Media3 reports later; the previous media's end or failure must not linger until then.
        publish()
    }

    private fun currentConversionFacts(): DolbyVisionConversionFacts? =
        conversionSession?.snapshot() ?: conversionFallbackFacts

    private fun markNeverConverted(reason: String, sourceCodecs: String? = null) {
        if (conversionFallbackFacts != null) return
        conversionSession = null
        conversionFallbackFacts = DolbyVisionConversionFacts(
            sourceCodecs = sourceCodecs.orEmpty(),
            targetCodecs = "",
            fellBackToHdr10 = true,
            fallbackReason = reason,
        )
    }

    private fun fallBackFromConversion(failedSession: DolbyVisionConversionSession, reason: String) {
        // Ignore stale callbacks from an earlier load or sessions that never rewrote a Profile 7 track.
        if (released || conversionSession !== failedSession || !failedSession.wasRewritten) return
        val media = currentMedia ?: return
        failedSession.markFallback(reason)
        val snapshot = failedSession.snapshot()
        conversionSession = null
        val reload = buildConversionFallbackReload(
            media = media,
            positionMs = player.currentPosition,
            playWhenReady = wantsToPlay,
            audioId = audioId,
            subtitles = subtitleChoice,
            chapters = chapters,
            subtitlePictures = pictureSubtitles.pictures,
            subtitleText = textSubtitles.text,
        )
        loadMedia(
            media = reload.media,
            allowConversion = false,
            fallbackFacts = snapshot,
            initialPlayWhenReady = reload.playWhenReady,
            preservedPictures = reload.subtitlePictures,
            preservedText = reload.subtitleText,
        )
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
        textSubtitles.release()
        frameRate.show(null)
        screen.stopListening()
        player.removeListener(this)
        player.release()
    }

    override fun onRenderedFirstFrame() {
        firstFrameShown = true
        updateNativeDvPlaying()
    }

    // Fail rather than play sound without picture, or picture without sound.
    override fun onTracksChanged(tracks: Tracks) {
        // A sound nothing here reads doesn't count: the picture plays on without it.
        val read = Tracks(tracks.groups.filterNot { it.getTrackFormat(0).sampleMimeType == UNREAD_SOUND })
        val activeSession = conversionSession
        if (activeSession != null && !activeSession.wasRewritten && read.containsType(C.TRACK_TYPE_VIDEO)) {
            markNeverConverted("Track format cannot be converted", read.selectedFormat(C.TRACK_TYPE_VIDEO)?.codecs)
        }
        val videoUnsupported = read.containsType(C.TRACK_TYPE_VIDEO) && !read.isTypeSupported(C.TRACK_TYPE_VIDEO, true)
        if (videoUnsupported) {
            if (activeSession != null && shouldTriggerConversionFallback(activeSession, PlayerFailure.DECODER_UNAVAILABLE, videoTrackUnavailable = true)) {
                fallBackFromConversion(activeSession, "Dolby Vision decoder failed (video track unsupported)")
                return
            }
            if (nativeDolbyVisionOnly && read.videoIsDolbyVision()) {
                val reason = if (!decoders.displaySupportsDolbyVision()) {
                    "this display does not report Dolby Vision support"
                } else {
                    "no Dolby Vision decoder was available"
                }
                val status = NativeDolbyVisionStatus.NoDecoderTried(reason)
                nativeDvStatus = status
                pictureFailureDetail = nativeDolbyVisionStatusText(status)
                android.util.Log.w(LOG_TAG, "Native DV: $pictureFailureDetail")
            }
            return fail(PlayerFailure.DECODER_UNAVAILABLE)
        }
        val audioUnsupported = read.containsType(C.TRACK_TYPE_AUDIO) && !read.isTypeSupported(C.TRACK_TYPE_AUDIO, true)
        if (audioUnsupported) return fail(PlayerFailure.DECODER_UNAVAILABLE)
        switches.tracksChanged(tracks.isTypeSelected(C.TRACK_TYPE_AUDIO))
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
        // Transformation-scoped recovery: only picture-decoder failures (including decoder init failures)
        // on a rewritten Profile 7 -> 8.1 session drop back to Media3's HDR10 base-layer path.
        val activeSession = conversionSession
        val playerFailure = failureOf(error, passesThrough(sound))
        val videoTrackUnavailable = (error as? ExoPlaybackException)?.rendererFormat?.sampleMimeType?.let(MimeTypes::isVideo) == true
        if (activeSession != null && shouldTriggerConversionFallback(activeSession, playerFailure, videoTrackUnavailable)) {
            fallBackFromConversion(activeSession, "Dolby Vision decoder failed (${error.errorCodeName})")
            return
        }
        if (nativeDolbyVisionOnly && isNativeDolbyVisionFailure(playerFailure, videoTrackUnavailable)) {
            val initError = error.cause as? androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException
            val codecError = error.cause as? MediaCodec.CodecException ?: initError?.cause as? MediaCodec.CodecException
            val decoderName = nativeAttemptedDecoder ?: state.picture?.decoder ?: initError?.codecInfo?.name
            val detail = codecError?.diagnosticInfo ?: initError?.diagnosticInfo ?: error.cause?.javaClass?.simpleName
            val errorText = if (detail != null) "${error.errorCodeName}: $detail" else error.errorCodeName
            val status = if (decoderName == null) {
                val reason = if (!decoders.displaySupportsDolbyVision()) {
                    "this display does not report Dolby Vision support"
                } else {
                    errorText
                }
                NativeDolbyVisionStatus.NoDecoderTried(reason)
            } else {
                NativeDolbyVisionStatus.DecoderRefused(
                    decoder = decoderName,
                    error = errorText,
                    inputFormat = nativeAttemptedInput ?: state.picture?.decoderInputFormat,
                )
            }
            nativeDvStatus = status
            pictureFailureDetail = nativeDolbyVisionStatusText(status)
            android.util.Log.w(LOG_TAG, "Native DV: $pictureFailureDetail")
        }
        val fallback = switches.before
        if (!switches.pending || fallback == null) return failOrRestart(error, passesThrough(sound))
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
        // Preparing again starts the sound afresh, so no reopening is needed.
        switches.failRollback()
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
        val soundOff = switches.reopeningSound || screenSwitch.holdsSound
        val renditionIds = if (audioId == null) currentMedia?.audioRenditionIds.orEmpty() else emptyList()
        player.trackSelectionParameters = player.trackSelectionParameters.choosing(
            tracks = player.currentTracks,
            audioId = audioId,
            subtitle = subtitleChoice,
            soundOff = soundOff,
            audioRenditionIds = renditionIds,
            renditionIdOf = hlsRenditions::of,
        )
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

    private fun requestAudio(id: String) {
        failedAudioId = null
        if (switches.soundSwitching) {
            switches.holdAudio(id)
            return
        }
        val switchesAudio = player.currentTracks.wouldSwitchTo(C.TRACK_TYPE_AUDIO, id)
        switches.start(switchesAudio, sound = true, before = choices())
        if (switchesAudio) soundTrial.switched(from = audioId, to = id, positionMs = player.currentPosition)
        audioId = id
        applyChoices()
        applySpeed()
    }

    private fun requestSpeed(speed: Float) {
        if (switches.soundSwitching) {
            switches.holdSpeed(speed)
            return
        }
        // Taken before the change, so that a failure goes back to the speed from before it.
        val before = choices()
        wantedSpeed = speed
        applySpeed(before)
    }

    /** The switch worked: what was asked for meanwhile applies now, and so does the speed it held at normal. */
    private fun finishSwitch() {
        val next = switches.finish()
        val audio = next.audioId
        val speed = next.speed
        if (audio == null) {
            if (speed == null) return applySpeed()
            return requestSpeed(speed)
        }
        requestAudio(audio)
        if (speed == null) return
        // Keep the queued speed held if the new audio track started another switch; never change speed mid-switch.
        if (switches.soundSwitching) return switches.holdSpeed(speed)
        requestSpeed(speed)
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
        player.setPlaybackSpeed(if (switches.soundSwitching) 1f else speed)
    }

    private fun reopenSound(before: Choices = choices()) {
        if (!player.currentTracks.isTypeSelected(C.TRACK_TYPE_AUDIO)) return
        switches.reopenSound(before)
        applyChoices()
    }

    // A sound system or TV was switched on or off: start the sound again on an output that works now.
    private fun onSoundOutputChanged() {
        // Heard from the sound output, which can tell after the player has gone.
        if (released) return
        // The new output may pass the sound through, so it restarts first and its speed waits for it.
        soundOutputChanges++
        val encoded = playingSound()?.sampleMimeType.let { it != null && it != MimeTypes.AUDIO_RAW }
        if (encoded && !switches.reopeningSound) reopenSound()
        applySpeed()
        publish()
    }

    private fun onVideoDecoderAttempted(decoderName: String, describeInputFormat: () -> String?) {
        if (!nativeDolbyVisionOnly) return
        val inputFormatSummary = describeInputFormat()
        val generation = loadGeneration
        nativeAttemptedDecoder = decoderName
        nativeAttemptedInput = inputFormatSummary
        android.util.Log.i(LOG_TAG, "Native DV: opening decoder=$decoderName input=${inputFormatSummary ?: "unknown"}")
        main.post {
            if (released || generation != loadGeneration) return@post
            if (player.currentTracks.videoIsDolbyVision() && !decoders.isDolbyVision(decoderName)) {
                val status = NativeDolbyVisionStatus.NoDecoderTried("refused non-Dolby Vision decoder $decoderName")
                nativeDvStatus = status
                pictureFailureDetail = nativeDolbyVisionStatusText(status)
                android.util.Log.w(LOG_TAG, "Native DV: $pictureFailureDetail")
                fail(PlayerFailure.DECODER_UNAVAILABLE)
                return@post
            }
            if (nativeDvStatus == null || nativeDvStatus is NativeDolbyVisionStatus.Opening) {
                nativeDvStatus = NativeDolbyVisionStatus.Opening(decoderName, inputFormatSummary)
                publish()
            }
        }
    }

    private fun onVideoDecoderConfigured(decoderName: String, inputFormatSummary: String?) {
        val generation = loadGeneration
        main.post {
            if (released || generation != loadGeneration) return@post
            if (nativeDolbyVisionOnly && player.currentTracks.videoIsDolbyVision() && !decoders.isDolbyVision(decoderName)) {
                val status = NativeDolbyVisionStatus.NoDecoderTried("refused non-Dolby Vision decoder $decoderName")
                nativeDvStatus = status
                pictureFailureDetail = nativeDolbyVisionStatusText(status)
                android.util.Log.w(LOG_TAG, "Native DV: $pictureFailureDetail")
                fail(PlayerFailure.DECODER_UNAVAILABLE)
                return@post
            }
            facts.onVideoDecoderConfigured(decoderName, inputFormatSummary)
            if (firstFrameShown) updateNativeDvPlaying()
        }
    }

    private fun onVideoOutputFormatChanged(outputColorSummary: String?) {
        val generation = loadGeneration
        main.post {
            if (released || generation != loadGeneration) return@post
            facts.onVideoOutputFormatChanged(outputColorSummary)
            if (firstFrameShown) updateNativeDvPlaying()
        }
    }

    private fun updateNativeDvPlaying() {
        if (!nativeDolbyVisionOnly || failure != null) return
        val picture = facts.picture(player)
        val decoder = picture?.decoder ?: nativeAttemptedDecoder ?: return
        val input = picture?.decoderInputFormat ?: nativeAttemptedInput
        val status = NativeDolbyVisionStatus.Playing(
            decoder = decoder,
            inputFormat = input,
            profile = picture?.dolbyVisionProfile,
        )
        nativeDvStatus = status
        if (!nativePlayingLogged) {
            nativePlayingLogged = true
            android.util.Log.i(
                LOG_TAG,
                "Native DV: ${nativeDolbyVisionStatusText(status)} outputColor=${picture?.decoderOutputColorInfo ?: "unknown"}",
            )
        }
    }

    private fun Tracks.videoIsDolbyVision(): Boolean = groups.any { group ->
        group.type == C.TRACK_TYPE_VIDEO && (0 until group.length).any { index ->
            group.getTrackFormat(index).sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION
        }
    }

    private fun isNativeDolbyVisionFailure(playerFailure: PlayerFailure, videoTrackUnavailable: Boolean): Boolean =
        playerFailure == PlayerFailure.PICTURE_DECODER_FAILED ||
            (videoTrackUnavailable && (playerFailure == PlayerFailure.DECODER_UNAVAILABLE || playerFailure == PlayerFailure.DECODER_FAILED))

    private fun onSoundStarts() {
        if (switches.applied && !player.playWhenReady) finishSwitch()
        publish()
    }

    private fun onSoundPlays() {
        soundRestarts.refill()
        if (switches.applied) finishSwitch()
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
        switches.clear()
        player.playWhenReady = false
        player.stop()
        publish()
    }

    private fun publish() {
        syncFrameRate()
        val settled = player.playbackState == Player.STATE_ENDED || (!switches.waitsForSound && player.playbackState == Player.STATE_READY)
        if (switches.applied && settled) finishSwitch()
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
            pictureFailureDetail = pictureFailureDetail,
            nativeDolbyVisionStatus = nativeDvStatus,
            suppressed = player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE,
            pausedForSound = pausedForSound,
            audioTracks = player.currentTracks.audioTracks(hlsRenditions::of),
            subtitleTracks = player.currentTracks.subtitleTracks(),
            tracksKnown = !player.currentTracks.isEmpty,
            speed = player.playbackParameters.speed,
            chapter = chapterPlaying(),
            picture = facts.picture(player),
            dolbyVisionFallback = conversionFallbackFacts,
            screenShowsHdr = screenShowsHdr,
            tvTakesRate = screenSwitch.holdsSound,
            sound = facts.sound(player),
            speedUnavailable = speedUnavailable(sound),
            speedLosesSurround = passesThrough(sound),
            switchingTrack = switches.pending,
            trackSwitchFailed = switches.failed,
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

    companion object {
        init {
            // Media3's messages and errors can carry the media link; silence it once per process.
            Log.setLogLevel(Log.LOG_LEVEL_OFF)
        }
    }
}
