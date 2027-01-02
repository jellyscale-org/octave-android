package dev.octave.tv.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.octave.catalog.Catalog
import dev.octave.catalog.CatalogResult
import dev.octave.catalog.TitleDetails
import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.playback.PictureLimit
import dev.octave.playback.PlaybackState
import dev.octave.playback.PlayerPoint
import dev.octave.playback.StartedPlayback
import dev.octave.playback.delivering
import dev.octave.player.PlayerFailure
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import dev.octave.session.serverClient
import dev.octave.tv.library.GENERAL_REASON
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SignedInCall
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.signin.shownAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

// How often the session is asked whether a report is due; a bad Play answer cannot ask for faster than this
// deliberate one-second engineering minimum. Playback sends reports at the cadence Play asks for.
private const val TICK_MS = 1_000L

// A title's own film from the signed-in server, as the Playback library says it plays: its link loaded into the
// player, and reports as the binding gate asks. The library is asked about once a second, in front and hidden,
// whether a report is due; it reports at once when the viewer pauses, plays or moves, when Octave is put away and
// when it comes back; and a last time as the viewer leaves, before the playback ends.
internal class ServerFeed(
    private val request: PlayRequest,
    private val source: PlaySource.Server,
    private val controls: PlayerControls,
    private val device: () -> DeviceStatement,
    readTvSound: () -> TvSound,
    private val failed: FailedPaths,
    pictureLimit: () -> PictureLimit? = { null },
) : FilmFeed {
    override var link by mutableStateOf<FilmLink?>(null)
        private set

    override var attempt by mutableIntStateOf(0)
        private set

    // The server said the TV must sign in again.
    var signInEnded by mutableStateOf(false)
        private set

    // What failed on this TV is kept for the server the viewing is with, and every Play of the viewing states it.
    private val signedIn = source.signIns.active.value
    private val serverUrl = signedIn?.server?.url

    private val viewing = ServerViewing(
        source,
        request.positionMs,
        request.subtitleTrackId,
        request.subtitlesOff,
        request.limitOff,
        pictureLimit,
    ) { failed.stated(serverUrl, device()) }

    override val address: String? = viewing.server?.let(::shownAddress)

    override val sentHdr: Boolean? get() = viewing.sentHdr

    // The film waited past its bound and stopped: what the server says is not for the screen until Try again.
    private var halted = false

    // Where a change of limit, or a return to the sound before a pick, was made from, until the film it asked for plays.
    private var leftAt: PlayerPoint? = null

    // Session's client for the server's media links: it sends no credential, reaches only the server's origin and
    // follows no redirect.
    private val client: OkHttpClient? = viewing.server?.let(::serverClient)

    // Whether the viewer has seen the film start, whether Octave is in front, and whether it has been before.
    private var begun = false
    private var front by mutableStateOf(false)
    private var inFrontBefore = false

    private var playing: StartedPlayback? = null

    // The server ended the playback and a new one is asked: no track is known to play until it comes.
    private var restarting by mutableStateOf(false)

    val tracks = ServerFeedTracks(
        request = request,
        controls = controls,
        viewing = viewing,
        keeper = ChoiceKeeper(signedIn, request, controls.keptInUse),
        client = client,
        readTvSound = readTvSound,
        isFront = { front },
        isRestarting = { restarting },
        currentPlaying = { playing },
        point = ::point,
        onChanged = ::changed,
    )

    fun start() = viewing.start()

    suspend fun lookUpSound() = tracks.lookUpSound()

    suspend fun lookUpTracks(again: Boolean = false) = tracks.lookUpTracks(again)

    suspend fun lookUpNextEpisode() {
        if (request.kind != KIND_EPISODE) return
        val signIn = signedIn ?: return
        val catalog = Catalog(SignedInCall { signIn })
        val showId = request.showId
            ?: (viewing.title(again = false) as? TitleDetails.Episode)?.details?.showId
            ?: return
        val show = withContext(Dispatchers.IO) {
            (catalog.getTitle(showId) as? CatalogResult.Ok)?.value as? TitleDetails.Show
        } ?: return
        val next = nextEpisodeAfter(show.details, source.titleId) ?: return
        controls.setNextEpisode(next)
        val details = withContext(Dispatchers.IO) {
            (catalog.getTitle(next.id) as? CatalogResult.Ok)?.value as? TitleDetails.Episode
        }?.details ?: return
        if (!details.ready) {
            controls.setNextEpisode(null)
            return
        }
        if (!details.still.isNullOrBlank()) {
            controls.setNextEpisode(next.copy(still = details.still))
        }
    }

    suspend fun followSoundOutput() = tracks.followSoundOutput()

    suspend fun drawPictures() = tracks.drawPictures()

    suspend fun tellOfPictures() = tracks.tellOfPictures()

    suspend fun timePendingAudio() = tracks.timePendingAudio()

    suspend fun readPictures() = tracks.readPictures()

    // Follows what the server says plays, on the screen's own thread, each state heard to its end, in order.
    suspend fun follow() {
        for (state in viewing.states) heard(state)
    }

    fun stop() {
        val last = point(paused = true)
        viewing.stop(last.positionMs, last.link)
    }

    // Hidden, the player is gone, so the place is the last one the session was given; the report still says paused.
    // While what replaces it is on its way no player plays, so whether the film is paused is what was read before.
    fun tick() = viewing.tick(point(paused = !front || leftAt?.paused ?: controls.paused))

    // The viewer paused, played or moved: `paused` is what they asked for, which the player's state may not show yet.
    fun changed(paused: Boolean) = viewing.changed(point(paused))

    // Put away, the player is let go, so the film is paused where it was.
    fun putAway() {
        front = false
        viewing.putAway()
        viewing.changed(point(paused = true))
    }

    // Back in front, the film waits paused; the server hears at once, and says if it ended the playback meanwhile.
    fun inFront() {
        viewing.comeBack()
        if (inFrontBefore) viewing.changed(point(paused = true))
        inFrontBefore = true
        front = true
        // A playback taken while Octave was put away asked for no new one then.
        playing.takeUnless { restarting }?.let(tracks::askForTrackLeftInFile)
    }

    // The player stopped with an error. Where the sound the viewer picked can't play, the film goes on with the one
    // before it; otherwise the session says whether it was a confirmed failure of the picture's decoder.
    fun playerFailed() {
        val at = point(controls.pausedAtFailure)
        if (controls.state.soundFailed && tracks.goBackToSoundBefore(at)) {
            leftAt = at
            return
        }
        viewing.playerFailed(
            point(paused = true),
            onPicture = controls.state.failure == PlayerFailure.PICTURE_DECODER_FAILED,
        )
    }

    // The picture of the playback playing showed its first frame, so the way it was sent works: a failure kept for that
    // version and way is forgotten. The player may still hold the playback before, so its link has to be this one's.
    fun picturePlays() {
        val started = playing ?: return
        val url = serverUrl ?: return
        if (controls.playerLink != started.link.url) return
        val transform = started.how.picture.transform
        if (transform == TRANSFORM_76_TO_81) {
            if (controls.hasDolbyVisionFallbackFor(started.link.url)) {
                failedTransformationEntry(started.versionId, TRANSFORM_76_TO_HDR10)
                    ?.let { failed.transformationPlayed(url, it) }
                return
            }
            if (isActivelyConvertingTo81(controls.state.picture, fellBack = false)) {
                failedTransformationEntry(started.versionId, TRANSFORM_76_TO_81)
                    ?.let { failed.transformationPlayed(url, it) }
            }
            return
        }
        if (transform != null) {
            failedTransformationEntry(started.versionId, transform)?.let { failed.transformationPlayed(url, it) }
            return
        }
        failed.played(url, started.versionId, started.how.picture.sent)
    }

    // The player fell back from Profile 7 -> 8.1 conversion to HDR10 in the same file: record 7.6->8.1 as failed.
    suspend fun dolbyVisionFallback() {
        val started = playing ?: return
        val url = serverUrl ?: return
        if (controls.playerLink != started.link.url) return
        if (started.how.picture.transform != TRANSFORM_76_TO_81) return
        val fallback = controls.dolbyVisionFallbackForLink ?: return
        if (!shouldRecordFailedTransformation(fallback.fallbackReason)) return
        val reason = failedTransformationReason(fallback.fallbackReason)
        withContext(Dispatchers.IO) {
            val entry = failedTransformationEntry(started.versionId, TRANSFORM_76_TO_81, reason) ?: return@withContext
            failed.failedTransformation(url, entry, device())
        }
    }

    // A sample bound to the link of the player it was read from, so the session drops it once a new playback has
    // replaced that player's. A new link can be heard before the screen replaces the player, so it is never the
    // link heard last.
    private fun point(paused: Boolean) = PlayerPoint(
        positionMs(),
        paused,
        controls.playerLink,
        hlsRenditionId = controls.state.audioTracks.firstOrNull { it.selected }?.hlsRenditionId,
    )

    override fun tryAgain() {
        halted = false
        drop()
        viewing.retry(paused = false)
    }

    override fun playWithoutLimit() {
        request.limitOff = true
        viewing.playWithoutLimit()
    }

    // The film starts again under the limit just saved, from where it was, unless it already plays under it.
    override fun relimit(limit: PictureLimit?) {
        val current = playing
        if (current != null && current.limit == limit) return
        request.limitOff = false
        halted = false
        // A change made while the last one is on its way starts from the same place.
        val at = leftAt ?: point(paused = current != null && controls.paused)
        leftAt = at
        controls.startsAgainPaused = at.paused
        drop()
        viewing.relimit(at)
    }

    override fun halt() {
        halted = true
        viewing.halt()
    }

    override suspend fun checkServerAnswers(): Boolean =
        withContext(Dispatchers.IO) { viewing.checkDelivery() }

    override fun stopHere() {
        val last = point(paused = true)
        halted = true
        drop()
        viewing.stopHere(last)
    }

    private fun positionMs(): Long? = controls.player?.positionMs() ?: request.positionMs

    private suspend fun heard(state: PlaybackState) {
        if (halted) return
        when (state) {
            PlaybackState.Starting -> {
                attempt++
                drop()
            }
            PlaybackState.Restarting -> {
                attempt++
                restarting = true
                tracks.showAudio()
                tracks.showSubtitles()
            }
            is PlaybackState.Playing -> {
                leftAt = null
                play(state)
            }
            is PlaybackState.Refused -> refused(state)
            is PlaybackState.LimitNotMet -> {
                drop()
                controls.unplayable = Unplayable.OverLimit(state.limit, state.largerPicked)
            }
            is PlaybackState.EndsSoon -> controls.endsSoon.hear(state.coming, state.alreadySaid)
            is PlaybackState.DeliveryChanged -> delivered(state)
            is PlaybackState.ConversionStopped -> {
                drop()
                controls.unplayable = Unplayable.ConversionStopped(address, state.placeMs)
            }
            is PlaybackState.FilmChanged -> {
                drop()
                controls.unplayable = Unplayable.Refused(
                    Loaded.Problem(FILM_CHANGED, Action.PLAY_AGAIN),
                    address,
                    midFilm = true,
                    placeMs = state.placeMs,
                )
            }
            is PlaybackState.AudioRefused -> {
                tracks.audioRefused(state.trackId)
                // The sound before a pick that failed can't come either, so nothing is left to play.
                if (controls.judging) playerFailed()
            }
            is PlaybackState.SubtitlesRefused -> tracks.subtitlesRefused(state)
            is PlaybackState.SignsNotShown -> tracks.signsNotShown(state)
            is PlaybackState.SignsChanged -> tracks.signsChanged(state.signs)
            is PlaybackState.SubtitlesReady ->
                viewing.takeOver(state.playback.link.url, point(leftAt?.paused ?: controls.paused))
            PlaybackState.UnknownDelivery -> {
                drop()
                controls.unplayable = Unplayable.Refused(Loaded.Problem(GENERAL_REASON, Action.CHOOSE_ANOTHER), address)
            }
            PlaybackState.Failed -> couldNotPlay()
            is PlaybackState.PictureFailed -> {
                holdAgainstDevice(state)
                couldNotPlay()
            }
        }
    }

    private fun couldNotPlay() {
        drop()
        controls.unplayable = Unplayable.OnThisDevice
    }

    // Kept before Try again can show, so the Play it sends already states it. Reading the device is slow, so it is off
    // the main thread.
    private suspend fun holdAgainstDevice(failure: PlaybackState.PictureFailed) {
        val url = serverUrl ?: return
        val fellBack = playing?.link?.url?.let(controls::hasDolbyVisionFallbackFor) == true
        val effectiveTransform = effectiveFailureTransform(failure.transform, fellBack)
        withContext(Dispatchers.IO) {
            if (effectiveTransform != null) {
                val reason = if (effectiveTransform == TRANSFORM_76_TO_81) "decoder-failed" else null
                val transform = failedTransformationEntry(failure.versionId, effectiveTransform, reason)
                    ?: return@withContext
                failed.failedTransformation(url, transform, device())
                return@withContext
            }
            val entry = failedPictureEntry(failure.versionId, failure.picture) ?: return@withContext
            failed.failed(url, entry, device())
        }
    }

    // The same playback, delivered another way: what says how the film plays follows, and the player goes on.
    private fun delivered(change: PlaybackState.DeliveryChanged) {
        val current = playing ?: return
        val delivered = current.delivering(change)
        val subtitleChanged = delivered.selectedSubtitleTrackId != current.selectedSubtitleTrackId ||
            (delivered.versionId != current.versionId && delivered.selectedSubtitleTrackId != null)
        // Another version lists other tracks, so the row under focus may go, as when the title's tracks first come.
        controls.tracksLoaded(unloaded = tracks.unloaded) {
            playing = delivered
            tracks.deliverySubtitleChanged(delivered, subtitleChanged)
            tracks.showAudio()
            tracks.showSubtitles()
            tracks.showUnmetLanguages()
        }
    }

    // A new playback replaces the one before it, as after the server ended one while the viewer watched.
    private fun play(state: PlaybackState.Playing) {
        val reader = client ?: return
        val started = state.playback
        tracks.subtitlesPlaying(started)
        if (!begun) controls.positionMs = started.playerStartMs
        begun = true
        playing = started
        restarting = false
        tracks.onPlay(started)
        // With no player open, the new playback's start is the place, on its own clock. An open player keeps the place
        // until the screen replaces it.
        if (controls.player == null) {
            request.positionMs = started.playerStartMs
            controls.resetLink(started.link.url)
        }
        link = FilmLink(
            started.link.url,
            reader,
            started.playerStartMs,
            state.startPaused,
            dolbyVisionProfile7Mode = dolbyVisionProfile7ModeFor(started.how.picture.transform),
            audioRenditionIds = started.selectedAudioRenditionIds(),
        )
        tracks.askForTrackLeftInFile(started)
    }

    private suspend fun refused(state: PlaybackState.Refused) {
        val midFilm = playing != null
        val placeMs = positionMs()
        drop()
        if (state.action == Action.SIGN_IN) {
            signInEnded = true
            return
        }
        if (state.reason == MACHINES_TOO_SLOW || state.reason == RENDITION_UNAVAILABLE) {
            val ready = request.readyVersionIds ?: if (request.versionChoiceOffered) {
                withContext(Dispatchers.IO) { titleReadyVersionIds(source.signIns, source.titleId) }
            } else {
                null
            }
            val tried = triedVersions(ready.orEmpty(), request.askedVersionId, request.triedVersionIds)
            val other = if (request.versionChoiceOffered) untriedVersion(ready.orEmpty(), tried) else null
            val current = request.askedVersionId ?: ready?.firstOrNull()
            controls.unplayable = if (state.reason == MACHINES_TOO_SLOW) {
                Unplayable.TooSlow(address, tried, other, current)
            } else {
                Unplayable.RenditionUnavailable(tried, other, current)
            }
            return
        }
        controls.unplayable = Unplayable.Refused(
            Loaded.Problem(state.reason, state.action),
            address,
            midFilm = midFilm,
            placeMs = placeMs,
        )
    }

    // The picture stops: nothing plays until the server says what does.
    private fun drop() {
        link = null
        playing = null
        controls.pictures = null
        controls.endsSoon.clear()
        controls.clearDolbyVisionFallback()
        tracks.clearPendingAudio()
        tracks.showAudio()
        tracks.showSubtitles()
        controls.state = PlayerState()
    }
}

@Composable
internal fun serverFeed(
    request: PlayRequest,
    source: PlaySource.Server,
    controls: PlayerControls,
    onSignInEnded: () -> Unit,
): FilmFeed {
    val context = LocalContext.current.applicationContext
    val feed = remember(request) {
        ServerFeed(
            request,
            source,
            controls,
            { ServerPlaying.device(context) },
            { ServerPlaying.tvSound(context).decodingFor(controls.soundNotSent(), controls.soundChosen()) },
            ServerPlaying.failed,
            { KeptSettings.of(context).pictureLimitNow() },
        )
    }
    val pictureSource = LocalPictureSource.current
    val chapterPictures = remember(feed, pictureSource) { ChapterPictures(controls, pictureSource) }
    val signInEnded by rememberUpdatedState(onSignInEnded)
    DisposableEffect(feed) {
        controls.serverJudges = true
        controls.callbacks = PlayerControlCallbacks(
            onMoved = feed::changed,
            onPickAudio = feed.tracks::pickAudio,
            onKeepAudio = feed.tracks::keepAudio,
            onAudioLeft = feed.tracks::audioLeft,
            onPickSubtitles = feed.tracks::pickSubtitles,
            onKeepSubtitles = feed.tracks::keepSubtitles,
            onSubtitlesOff = feed.tracks::subtitlesOff,
        )
        feed.start()
        onDispose { feed.stop() }
    }
    LaunchedEffect(feed) { feed.follow() }
    LaunchedEffect(feed) { feed.lookUpSound() }
    LaunchedEffect(feed) { feed.lookUpNextEpisode() }
    LaunchedEffect(feed, controls.tracksTries) {
        if (controls.tracksTries > 0) feed.lookUpTracks(again = true)
    }
    LaunchedEffect(feed) { feed.followSoundOutput() }
    LaunchedEffect(feed) { feed.timePendingAudio() }
    LaunchedEffect(feed) { feed.drawPictures() }
    LaunchedEffect(feed) { feed.readPictures() }
    LaunchedEffect(feed) { feed.tellOfPictures() }
    LaunchedEffect(chapterPictures) { chapterPictures.download() }
    LifecycleStartEffect(feed) {
        feed.inFront()
        onStopOrDispose {
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) feed.putAway()
        }
    }
    LaunchedEffect(feed) {
        while (true) {
            delay(TICK_MS)
            feed.tick()
        }
    }
    LaunchedEffect(feed, controls.state.phase) {
        if (controls.state.phase == PlayerPhase.FAILED) feed.playerFailed()
    }
    val activeConversion = isActivelyConvertingTo81(controls.state.picture, controls.dolbyVisionFallbackForLink != null)
    LaunchedEffect(feed, controls.state.firstFrameShown, activeConversion) {
        if (controls.state.firstFrameShown) feed.picturePlays()
    }
    LaunchedEffect(feed, controls.dolbyVisionFallbackForLink) {
        if (controls.dolbyVisionFallbackForLink != null) feed.dolbyVisionFallback()
    }
    LaunchedEffect(feed.signInEnded) {
        if (feed.signInEnded) signInEnded()
    }
    return feed
}
