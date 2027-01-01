package dev.octave.tv.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.session.MediaSession
import dev.octave.playback.PictureLimit
import dev.octave.player.DolbyVisionProfile7Mode
import dev.octave.player.LoadTrouble
import dev.octave.player.Media
import dev.octave.player.PlayerPhase
import dev.octave.player.VideoPlayer
import dev.octave.player.displayShowsHdr
import dev.octave.player.giveBackFrameRate
import dev.octave.tv.rememberOpenGate
import dev.octave.tv.title.TitleSubject
import dev.octave.tv.title.VersionChoice
import dev.octave.tv.title.pageColor
import dev.octave.tv.title.screenRow
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.isScreenReaderOn
import dev.octave.tv.ui.theme.TitleRowTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import kotlin.coroutines.CoroutineContext
import dev.octave.design.OctaveTokensTvDark as Tokens

// How the player screen makes its player. Tests hand in their own.
internal object Players {
    // The client reads a link from the server; Session's for that server, which holds no credential.
    var make: (Context, OkHttpClient) -> VideoPlayer = { context, client -> VideoPlayer(context, client) }

    // Whether the TV shows HDR, asked before there is a player to say so.
    var showsHdr: (Context) -> Boolean = ::displayShowsHdr

    // Where the test film's link is read: off the main thread. Tests read it in step with the screen.
    var linkContext: CoroutineContext = Dispatchers.IO

    // The test film is a file on this device, so its client reaches nothing.
    val fileClient: OkHttpClient by lazy { OkHttpClient() }

    // The media session open now, which tests send the system's commands; null while none is.
    var session: MediaSession? = null
}

// What the player loads: a link, the client it is read with, and where the first player for it starts. A player made
// again for the same link, after Octave was put away, starts where the last one was.
internal class FilmLink(
    val url: String,
    val client: OkHttpClient,
    val startMs: Long,
    val startPaused: Boolean = false,
    val dolbyVisionProfile7Mode: DolbyVisionProfile7Mode = DolbyVisionProfile7Mode.OFF,
    val audioRenditionIds: List<String> = emptyList(),
) {
    // A link from the server is secret.
    override fun toString(): String = "FilmLink([redacted])"
}

// Where the player's film comes from, as the screen sees it.
internal interface FilmFeed {
    // What to load now; null while there is nothing to load.
    val link: FilmLink?

    // The viewer's Try again, after the message's own.
    fun tryAgain()

    // The viewer's Play without the limit, said before the Try again that sends it.
    fun playWithoutLimit() {}

    // The viewer chose another picture limit during the film, which has been saved.
    fun relimit(limit: PictureLimit?) {}

    // Stops playback at once before checking the server, so nothing plays again while the check runs.
    fun halt() {}

    // Checks whether the server still answers for the current playback after a wait with no answer.
    suspend fun checkServerAnswers(): Boolean = false

    // A wait passed its bound: the film stops where it is, and nothing plays until Try again.
    fun stopHere()

    // Counts the playbacks asked for in place of the one before, before a player has come for them.
    val attempt: Int

    // Whether the picture is sent in HDR; null until that is known.
    val sentHdr: Boolean?

    // The server's address as the viewer knows it; none for a film on this device.
    val address: String?
}

private const val BAND_HIDES_MS = 5_000L
private const val POSITION_EVERY_MS = 250L

// A film playing over the whole screen. The player is made when Octave
// is in front and released when it is put away, the screen goes off or the viewer leaves; Back reaches the player
// through `back`, from the app's one Back handler. A film from the server is reported to it (ServerFilm.kt).
//
// shortcut: nothing plays next.
@Composable
internal fun PlayerScreen(
    request: PlayRequest,
    controls: PlayerControls,
    onLeave: () -> Unit,
    onSignInEnded: () -> Unit = {},
    onBackToTitle: (PlayRequest, reload: Boolean) -> Unit = { _, _ -> onLeave() },
    onChooseAnotherVersion: (PlayRequest, VersionChoice) -> Unit = { _, _ -> },
    onPlayNext: (PlayAsk) -> Unit = {},
) {
    val context = LocalContext.current
    val surface = remember { SurfaceView(context) }
    val subtitles = remember { FrameLayout(context) }
    val leave by rememberUpdatedState(onLeave)
    val backToTitle by rememberUpdatedState(onBackToTitle)
    val playNextAsk by rememberUpdatedState(onPlayNext)
    val launchNext: (episodesWithoutPress: Int) -> Unit = { streak ->
        controls.next.nextEpisode?.let { next -> playNextAsk(next.toPlayAsk(request.art, streak)) }
    }
    SideEffect {
        controls.onPlayNext = { manual -> launchNext(if (manual) 0 else controls.next.nextStreakForAutoPlay()) }
        controls.onBackToShow = { backToTitle(request, false) }
    }
    // A request's source never changes: the app shell keys the player screen by its request.
    val feed = when (val source = request.source) {
        is PlaySource.Bundled -> bundledFeed(request, source.film, controls)
        is PlaySource.Server -> serverFeed(request, source, controls, onSignInEnded)
    }
    val link = feed.link
    val start = filmStart(isReducedMotion())
    val screenReader = isScreenReaderOn()
    val opening = remember(request) { Opening() }
    val lift = rememberSubtitleLift(controls)

    LaunchedEffect(controls, screenReader) { controls.onScreenReaderChanged(screenReader) }

    // Each player leaves the TV at the film's rate for the next one, as after a pick of another sound track. The TV goes
    // back to its own once the film is left, put away or can't play.
    LifecycleStartEffect(surface) { onStopOrDispose { giveBackFrameRate(surface) } }
    LaunchedEffect(surface, controls.failed) { if (controls.failed) giveBackFrameRate(surface) }

    // Declared before PlayerLifecycle so disposal runs after player.release().
    DisposableEffect(surface) {
        onDispose {
            surface.keepScreenOn = false
            surface.context.findActivity()?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    PlayerLifecycle(request, controls, surface, subtitles, lift, link) { returning, startMs ->
        val holds = opening.playerOpened(returning, start)
        if (opening.isStart) controls.startsAt(startMs)
        holds
    }
    PlayerTimers(request, controls, opened = opening.done) {
        launchNext(controls.next.nextStreakForAutoPlay())
    }
    SeekClock(controls)
    Watch(controls, feed)
    SystemControls(request, controls)
    OpeningFocus(controls)
    // Waiting for the film to open, however long, is waiting to watch: the screen stays on, unless it can't play.
    SideEffect { surface.keepScreenOn = controls.keepsScreenOn || (!opening.done && !controls.failed) }
    LaunchedEffect(controls.state.phase) {
        if (controls.state.phase != PlayerPhase.ENDED) return@LaunchedEffect
        val action = controls.next.updateTiming(
            controls.positionMs,
            controls.lengthMs,
            PlayerPhase.ENDED,
            controls.shown,
            controls.failed,
        )
        when {
            action == NextAction.PlayNextNow -> launchNext(controls.next.nextStreakForAutoPlay())
            !controls.next.isStillWatching -> leave()
        }
    }

    // The player takes the playing title's color, once: its band, the sheets and menus over it. Nothing is drawn on
    // the picture, so the color reaches it only there.
    val screen = screenRow(TitleSubject(request.showName ?: request.title, request.art))

    // The band and the overlay stay composed under the message, so that a player made afresh can focus them at once.
    // The message is the player's own black screen, not the title's color.
    Box(Modifier.fillMaxSize()) {
        TitleRowTheme(screen.row) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .onPreviewKeyEvent { event -> !controls.failed && controls.handle(event) }
                    .semantics { pageColor = screen.shown },
            ) {
                Picture(request.title, controls, surface)
                val onBlack = startsOnBlack(request, feed, controls, opening)
                val loading = isLoading(link, controls)
                PictureSkipOverlay(controls, loading, opening.done)
                Loader(controls, opening, waiting = waiting(loading), onBlack, feed.attempt)
                Band(request.title, controls, lift)
                NextEpisodeOverlay(
                    controls,
                    lift,
                    onPlayNext = {
                        if (controls.next.choosePrimary() == NextAction.PlayNextNow) launchNext(0)
                    },
                    onDismiss = {
                        controls.next.chooseSecondary()
                        if (!controls.next.isShowing) controls.picture.requestFocus()
                    },
                    onBackToShow = {
                        if (controls.next.chooseSecondary() == NextAction.BackToShow) backToTitle(request, false)
                    },
                )
                SubtitleLines(controls, subtitles, lift, opening = !opening.done)
                TracksOverlay(controls)
                HowItPlaysOverlay(controls)
                PictureLimitMenu(controls, feed)
                if (controls.endsSoon && controls.why == null) EndsSoonNotice(feed.address)
                AudioFallbackNotice(controls)
                SubtitleNotice(controls)
            }
        }
        controls.why?.let { why ->
            CantPlay(
                why,
                request,
                onTryAgain = {
                    if (why is Unplayable.OverLimit) feed.playWithoutLimit()
                    // A start of its own, though no player had yet brought the film back.
                    request.returning = false
                    opening.again()
                    controls.tryAgain()
                    feed.tryAgain()
                },
                onBack = {
                    val toTitle = why is Unplayable.TooSlow || why is Unplayable.RenditionUnavailable ||
                        why is Unplayable.ConversionStopped || why is Unplayable.OverLimit ||
                        (why is Unplayable.Refused && why.backsToTitle())
                    val reload = why is Unplayable.Refused && why.reloadsTitleOnBack()
                    if (toTitle) onBackToTitle(request, reload) else leave()
                },
                onChooseAnotherVersion = { choice -> onChooseAnotherVersion(request, choice) },
            )
        }
    }
}

// The test film, read out of the app off the main thread, and again on Try again, as it may not have been readable
// the first time.
private class BundledFeed : FilmFeed {
    override var link by mutableStateOf<FilmLink?>(null)
    override var attempt by mutableIntStateOf(0)
        private set

    override val sentHdr = false

    override val address: String? = null

    override fun tryAgain() {
        link = null
        attempt++
    }

    override fun stopHere() {
        link = null
    }
}

@Composable
private fun bundledFeed(request: PlayRequest, film: TestFilm, controls: PlayerControls): FilmFeed {
    val context = LocalContext.current
    val feed = remember(request) { BundledFeed() }
    LaunchedEffect(feed, feed.attempt) {
        val read = withContext(Players.linkContext) { runCatching { film.link(context) } }
        feed.link = read.getOrNull()?.let { FilmLink(it, Players.fileClient, request.positionMs ?: 0L) }
        if (read.isFailure) controls.unplayable = Unplayable.OnThisDevice
    }
    return feed
}

private fun PlayerControls.handle(event: KeyEvent): Boolean {
    if (event.type == KeyEventType.KeyDown) next.onKeyPressed()
    if (event.key !in PLAYER_KEYS) {
        if (event.type == KeyEventType.KeyDown) otherKey()
        return false
    }
    if (event.type == KeyEventType.KeyUp) {
        released(event.key, event.nativeKeyEvent.isCanceled, event.nativeKeyEvent.eventTime)
        return true
    }
    if (event.type != KeyEventType.KeyDown) return false
    return keyDown(event.key, event.nativeKeyEvent.repeatCount, event.nativeKeyEvent.eventTime)
}

// The player, made each time Octave comes to the front and released each time it goes, keeping the place between.
// A new link gets a new player. `holds` hears whether a player brings the film back and where it starts, and answers
// whether it holds its first frame for the film's opening.
@Composable
private fun PlayerLifecycle(
    request: PlayRequest,
    controls: PlayerControls,
    surface: SurfaceView,
    subtitles: FrameLayout,
    lift: SubtitleLift,
    link: FilmLink?,
    holds: (returning: Boolean, startMs: Long) -> Holds,
) {
    val opened = remember { OpenedLink() }
    // Octave leaving the front ends a hold of Left or Right, whose release may never come.
    LifecycleResumeEffect(controls) { onPauseOrDispose { controls.dropSeek() } }
    LifecycleStartEffect(link) {
        if (link == null) return@LifecycleStartEffect onStopOrDispose {}
        val first = opened.link !== link
        opened.link = link
        // The server was told that a film still opening is paused, so the playback replacing it starts paused too, though
        // nothing waits on the viewer. Read before the new player says how it stands.
        val returning = request.returning || (first && link.startPaused && controls.waitsOnViewer)
        val player = Players.make(surface.context, link.client)
        player.setListener { controls.state = it }
        player.show(surface)
        player.showSubtitles(subtitles)
        player.setSubtitlesCovered(lift.share)
        val startMs = if (first) link.startMs else request.positionMs ?: link.startMs
        val mode = if (controls.hasDolbyVisionFallbackFor(link.url)) {
            DolbyVisionProfile7Mode.OFF
        } else {
            link.dolbyVisionProfile7Mode
        }
        val media = Media(
            link.url,
            startPositionMs = startMs,
            subtitles = startingSubtitles(request, link, controls.pickedSubtitles, controls.pictures),
            matchFrameRate = controls.matchFrameRate(),
            notSentAsIs = controls.soundNotSent(),
            onlyReported = controls.soundChosen(),
            dolbyVisionProfile7Mode = mode,
            audioRenditionIds = link.audioRenditionIds,
        )
        player.load(media)
        controls.opened(player, link.url, returning, holds(returning, startMs), putAway = request.returning)
        onStopOrDispose {
            request.positionMs = player.positionMs()
            controls.player = null
            // Put away, as opposed to a try again or a new link making a new player.
            request.returning = !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            if (request.returning) controls.resumedAt = null
            player.release()
        }
    }
}

// The link the last player was made for.
private class OpenedLink {
    var link: FilmLink? = null
}

// Where the film is and how far it is loaded, read as it plays; the band hiding after five quiet seconds, and
// "Resumed at" going with it once the film has `opened`, so that nothing on the band moves while it shows.
@Composable
private fun PlayerTimers(request: PlayRequest, controls: PlayerControls, opened: Boolean, onAutoPlayNext: () -> Unit) {
    val autoPlayNext by rememberUpdatedState(onAutoPlayNext)
    LaunchedEffect(controls) {
        while (true) {
            controls.player?.let { player ->
                controls.positionMs = player.positionMs()
                controls.bufferedMs = player.bufferedMs()
                request.positionMs = controls.positionMs
            }
            if (controls.state.phase == PlayerPhase.READY) {
                val action = controls.next.updateTiming(
                    controls.positionMs,
                    controls.lengthMs,
                    controls.state.phase,
                    controls.shown,
                    controls.failed,
                )
                if (action == NextAction.PlayNextNow) autoPlayNext()
            }
            delay(POSITION_EVERY_MS)
        }
    }
    LaunchedEffect(controls.shown, controls.next.nextEpisode, controls.state.phase, controls.failed, controls.next.streak) {
        if (controls.state.phase == PlayerPhase.READY || controls.next.isStillWatching) {
            controls.next.updateTiming(
                controls.positionMs,
                controls.lengthMs,
                controls.state.phase,
                controls.shown,
                controls.failed,
            )
        }
    }
    LaunchedEffect(controls.shown, controls.presses, controls.waitsOnViewer) {
        delay(BAND_HIDES_MS)
        controls.quiet()
    }
    LaunchedEffect(controls.shown, opened) {
        if (opened && controls.shown == Shown.Nothing) controls.resumedAt = null
    }
}

// A wait that passes its bound stops the film where it is, and says why as far as Octave saw. Each attempt, from Play
// or Try again, is watched afresh, as the message goes; the watch rests while Octave is put away and while the server
// judges a player's error, which is its own to answer.
@Composable
private fun Watch(controls: PlayerControls, feed: FilmFeed) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(controls.failed) {
        if (controls.failed) return@LaunchedEffect
        val watchdog = Watchdog()
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            watchdog.rest()
            while (true) {
                delay(WATCH_EVERY_MS)
                if (controls.judging) {
                    watchdog.rest()
                    continue
                }
                val open = controls.player
                val sight = Sight(controls.state.takeIf { open != null }, open?.positionMs(), controls.waitsOnViewer, controls.pausedStart)
                val gaveUp = watchdog.look(sight) ?: continue
                val serverAnswered = if (gaveUp.trouble == LoadTrouble.NO_ANSWER && feed.address != null) {
                    feed.halt()
                    feed.checkServerAnswers()
                } else {
                    false
                }
                // Said before the film stops: stopping lets the player go, and what it saw with it.
                controls.unplayable = stoppedBy(gaveUp, feed.address, serverAnswered)
                feed.stopHere()
            }
        }
    }
}

// Presses wait until the picture has focus.
@Composable
private fun OpeningFocus(controls: PlayerControls) {
    val openGate = rememberOpenGate()
    LaunchedEffect(controls) {
        controls.picture.requestFocus()
        withFrameNanos {}
        openGate()
    }
}

private fun isLoading(link: FilmLink?, controls: PlayerControls): Boolean {
    val phase = controls.state.phase
    return link == null || phase == PlayerPhase.BUFFERING || phase == PlayerPhase.IDLE || controls.judging
}

// Mid-film the O shows only once a wait has lasted `duration.patience`, the server's judging of a player's error too.
@Composable
private fun waiting(loading: Boolean): Boolean {
    val waited by produceState(false, loading) {
        value = false
        if (!loading) return@produceState
        delay(Tokens.sysMotionDurationPatience.toLong())
        value = true
    }
    return waited
}

// The picture's own shape, or the whole screen until it is known.
internal val PlayerControls.pictureShape: Modifier
    get() = state.pictureAspectRatio?.let { Modifier.aspectRatio(it) } ?: Modifier.fillMaxSize()

// The picture at its own shape, centred on black. It holds focus while nothing is on screen. Nothing else in the player
// may be focusable round the band: Compose turns a Back no one takes into a move to the focusable around what has
// focus, and Back would then never reach the app.
@Composable
private fun BoxScope.Picture(title: String, controls: PlayerControls, surface: SurfaceView) {
    Box(
        Modifier
            .matchParentSize()
            .zIndex(PICTURE_LAYER)
            .focusRequester(controls.picture)
            .focusProperties { canFocus = !controls.failed }
            .focusable()
            .semantics { contentDescription = title },
    ) {
        AndroidView(factory = { surface }, modifier = Modifier.align(Alignment.Center).then(controls.pictureShape))
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
