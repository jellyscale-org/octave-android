package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import dev.octave.contract.Picture
import dev.octave.contract.Track
import dev.octave.playback.FilmChapter
import dev.octave.playback.PictureLimit
import dev.octave.playback.StartedPlayback
import dev.octave.playback.chapterPlaying
import dev.octave.player.DECODED_UNLESS_CHOSEN
import dev.octave.player.DolbyVisionConversionFacts
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import dev.octave.player.SoundFormat
import dev.octave.player.VideoPlayer
import java.util.Locale
import kotlin.math.abs

// The keys the player acts on. Their release is taken too, so that nothing else acts on half a press.
internal val PLAYER_KEYS = setOf(
    Key.DirectionCenter, Key.Enter, Key.NumPadEnter,
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.MediaRewind, Key.MediaFastForward, Key.MediaPrevious,
    Key.MediaNext,
    Key.Info,
)

internal val SELECT_KEYS = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

// What shows over the picture.
internal enum class Shown {
    // The picture alone, with nothing focused: every key acts directly.
    Nothing,

    // The band without its buttons, nothing focused: while "Resumed at" shows by itself.
    Timeline,

    // The whole band, a control focused.
    Band,

    // Subtitles and audio, open over the band.
    Tracks,

    // How it plays, open over the band.
    Info,

    // The film's chapters, in the band's place.
    Chapters,
}

internal enum class InfoLevel { Summary, Technical, Limit }

internal enum class BandControl { Timeline, StartOver, SkipBack, PlayPause, SkipForward, Tracks, Chapters, NextEpisode, Info }

// The band's buttons, left to right, under the timeline. Skip buttons show only while a screen reader owns the remote.
private val BUTTONS = listOf(BandControl.StartOver, BandControl.PlayPause, BandControl.Tracks, BandControl.Info)
private val READER_BUTTONS = listOf(BandControl.StartOver, BandControl.SkipBack, BandControl.PlayPause, BandControl.SkipForward, BandControl.Tracks, BandControl.Info)

// Server playback metadata held on the player controls for How it plays.
internal data class ServerPlaybackInfo(
    val playback: StartedPlayback,
    val tvSound: TvSound? = null,
    val audioTracks: List<Track> = emptyList(),
    val subtitleTracks: List<Track> = emptyList(),
    val versionPictures: Map<String, Picture?> = emptyMap(),
    val switchedAudio: Boolean = false,
    val textSubtitleId: String? = null,
    val pictureSubtitleId: String? = null,
    val restarting: Boolean = false,
    // The title's tracks have not come yet, so what depends on them is not known.
    val tracksPending: Boolean = false,
    // The title's tracks did not come, so the subtitles and sound the server would name are not known.
    val tracksFailed: Boolean = false,
)

internal enum class TrackColumn { Subtitles, Audio }

// Facade over player overlay visibility, seek/hold state, track selection, and How it plays / Picture limit sheets.
internal class PlayerControls(
    startedAtMs: Long,
    viewer: Locale,
    unknownLanguage: String,
    val matchFrameRate: () -> Boolean = { true },
    val soundNotSent: () -> Set<SoundFormat> = { DECODED_UNLESS_CHOSEN },
    val soundChosen: () -> Boolean = { false },
    val pictureLimit: () -> PictureLimit? = { null },
    episodesWithoutPress: Int = 0,
    nextClockMs: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    val skipMs: () -> Long,
) {
    private val overlay = PlayerOverlayState()
    private val seek = SeekHoldState()
    val pictureSkip = PictureSkipState()
    val next = NextEpisodeState(episodesWithoutPress, nextClockMs)
    private val tracks = PlayerTrackSelections(viewer, unknownLanguage)
    private val sheets = PlayerSheetsState(pictureLimit)

    // Kept separate from `callbacks` so a feed replacing track callbacks does not wipe navigation hooks.
    var onPlayNext: (manual: Boolean) -> Unit = {}
    var onBackToShow: () -> Unit = {}

    private var screenReader by mutableStateOf(false)

    fun onScreenReaderChanged(on: Boolean) {
        if (screenReader == on) return
        screenReader = on
        if (!on && shown == Shown.Band && (spot == BandControl.SkipBack || spot == BandControl.SkipForward)) {
            focus(BandControl.PlayPause)
        }
    }

    fun setNextEpisode(episode: NextEpisode?) {
        next.nextEpisode = episode
        if (episode == null && shown == Shown.Band && spot == BandControl.NextEpisode) {
            focus(BandControl.Tracks)
        }
    }

    private fun bandButtons(): List<BandControl> {
        val base = if (screenReader) READER_BUTTONS else BUTTONS
        val afterTracks = listOfNotNull(
            BandControl.Chapters.takeIf { hasChapters },
            BandControl.NextEpisode.takeIf { next.hasNext },
        )
        return base.flatMap { if (it == BandControl.Tracks) listOf(it) + afterTracks else listOf(it) }
    }

    private val loadingNow: Boolean
        get() = state.phase == PlayerPhase.BUFFERING || state.phase == PlayerPhase.IDLE || judging

    var player by mutableStateOf<VideoPlayer?>(null)
    var callbacks = PlayerControlCallbacks()

    // What the player says, as it says it. Once it says what was last asked of it, nothing waits.
    var state: PlayerState
        get() = heard
        set(value) {
            val pausedItself = value.pausedForSound && !heard.pausedForSound
            val firstFrame = value.firstFrameShown && !heard.firstFrameShown
            if (value.phase == PlayerPhase.FAILED && heard.phase != PlayerPhase.FAILED) pausedAtFailure = paused
            heard = value
            value.dolbyVisionFallback?.let { if (dolbyVisionFallbackForLink == null) dolbyVisionFallbackForLink = it }
            value.durationMs?.let { lengthMs = it }
            overlay.onPlayWhenReady(value.playWhenReady)
            if (pausedItself) pausedForSound()
            tracks.onStateChanged(value, playerLink, player, callbacks) { fellBack = it }
            if (firstFrame && value.showsHdr) overlay.onHdrFirstFrame(player)
            if (value.leavesTvAsItIs) overlay.onLeavesTvAsItIs(seek.holdHeld, seek::holdFrame, player)
        }
    private var heard by mutableStateOf(PlayerState())

    // Whether the film was paused when the player failed. The failure itself pauses the player.
    var pausedAtFailure = false
        private set

    // The film's length as the bar shows it: a playback replacing this one keeps it until its own player knows.
    var lengthMs by mutableStateOf<Long?>(null)

    // Set while the film starts again from where it was, with no player yet: whether it was paused.
    var startsAgainPaused by mutableStateOf<Boolean?>(null)

    // What the bar's Pause or Play goes by.
    val showsPlay: Boolean get() = startsAgainPaused ?: waitsOnViewer

    // The link loaded by the player open now, or by the one let go last, whose place the request keeps.
    var playerLink by mutableStateOf<String?>(null)

    // The single per-link fact that conversion was asked for and stopped (or never started).
    // Kept across put-away/return until a different link plays or playback is dropped.
    var dolbyVisionFallbackForLink by mutableStateOf<DolbyVisionConversionFacts?>(null)
        private set

    fun hasDolbyVisionFallbackFor(url: String): Boolean =
        dolbyVisionFallbackForLink != null && playerLink == url

    fun resetLink(link: String) {
        if (playerLink != link) dolbyVisionFallbackForLink = null
        playerLink = link
    }

    fun clearDolbyVisionFallback() {
        dolbyVisionFallbackForLink = null
    }

    var serverAudio: ServerAudio?
        get() = tracks.serverAudio
        set(value) = tracks.setServerAudio(value, heard, playerLink, player, callbacks) { fellBack = it }

    var serverSubtitles: ServerSubtitles?
        get() = tracks.serverSubtitles
        set(value) = tracks.setServerSubtitles(value, heard, player)

    var unmetLanguages: UnmetLanguages
        get() = tracks.unmetLanguages
        set(value) { tracks.unmetLanguages = value }

    var pickedAudio: String?
        get() = tracks.pickedAudio
        set(value) { tracks.pickedAudio = value }

    var pickedSubtitles: String?
        get() = tracks.pickedSubtitles
        set(value) { tracks.pickedSubtitles = value }

    var pictures: ShownPictures?
        get() = tracks.pictures
        set(value) { tracks.pictures = value }

    val tracksUnloaded: Boolean get() = tracks.tracksUnloaded
    val tracksTries: Int get() = tracks.tracksTries
    val rowsReplaced: Int get() = tracks.rowsReplaced
    val column: TrackColumn get() = tracks.column
    val row: Int get() = tracks.row

    // The server's current playback and version metadata for How it plays; none for a bundled film.
    var serverPlayback by mutableStateOf<ServerPlaybackInfo?>(null)

    // Whether what plays is the choice kept for the film or show, which Subtitles and audio says under its heading.
    val keptInUse = KeptInUse()

    val chapterStrip = ChapterStripState()

    // The chapters of the version playing, on the player's clock.
    var chapters: List<FilmChapter>
        get() = chapterStrip.chapters
        set(value) {
            if (value == chapterStrip.chapters) return
            chapterStrip.chapters = value
            when {
                shown == Shown.Chapters && hasChapters -> chapterStrip.focusAgain()
                shown == Shown.Chapters -> showBand(BandControl.Tracks)
                shown == Shown.Band && spot == BandControl.Chapters && !hasChapters -> focus(BandControl.Tracks)
            }
        }

    // One chapter is the whole film, so there is nowhere to jump to.
    val hasChapters: Boolean get() = chapters.size >= 2

    // Whether the server ended the playback of the player open, and the one replacing it has no player yet.
    val beingReplaced: Boolean
        get() = serverPlayback?.let { it.restarting || it.playback.link.url != playerLink } == true

    // Where the film is, read from the player as it plays.
    var positionMs by mutableLongStateOf(startedAtMs)

    // How far the film is loaded, read with the place.
    var bufferedMs by mutableLongStateOf(0L)

    val shown: Shown get() = overlay.shown
    val spot: BandControl get() = overlay.spot
    val presses: Int get() = overlay.presses
    val pausedStart: Boolean get() = overlay.pausedStart
    val switchesTv: VideoPlayer? get() = overlay.switchesTv
    var resumedAt: Long?
        get() = overlay.resumedAt
        set(value) { overlay.resumedAt = value }

    val seekingTo: Long? get() = seek.seekingTo
    val bubbleShows: Boolean get() = seek.bubbleShows && shown == Shown.Band
    val seekSpeed: Int get() = seek.seekSpeed(state.durationMs)
    val seeksForward: Boolean get() = seek.seeksForward
    val seekUnderWay: Boolean get() = seek.underWay(failed)
    val arrowLoads: Boolean get() = pictureSkip.loadsOnPicture && shown == Shown.Nothing

    fun showsO(waiting: Boolean): Boolean = !failed && (waiting || pictureSkip.handedOverToO) && !arrowLoads

    fun onOShown() = pictureSkip.onOShown(loadingNow)

    // Counts the film's jumps to another place, so the system's controls hear of each.
    var jumps by mutableIntStateOf(0)
        private set

    val infoLevel: InfoLevel get() = sheets.infoLevel
    val infoScroll: InfoScroll get() = sheets.infoScroll
    val infoTechnicalScroll: InfoScroll get() = sheets.infoTechnicalScroll
    var infoScrollStep: Float
        get() = sheets.infoScrollStep
        set(value) { sheets.infoScrollStep = value }
    var infoCovers: Float
        get() = sheets.infoCovers
        set(value) { sheets.infoCovers = value }
    var infoCoversTechnical: Boolean
        get() = sheets.infoCoversTechnical
        set(value) { sheets.infoCoversTechnical = value }

    val picture = FocusRequester()
    val requesters = BandControl.entries.associateWith { FocusRequester() }
    val infoDetailsRequester: FocusRequester get() = sheets.infoDetailsRequester
    val infoTechnicalRequester: FocusRequester get() = sheets.infoTechnicalRequester
    val limitRow: LimitRow get() = sheets.limitRow

    val paused: Boolean get() = overlay.isPaused(seek.frameHeld, state.playWhenReady)
    val waitsOnViewer: Boolean get() = overlay.waitsOnViewer(seek.frameHeld, state.playWhenReady)

    var unplayable by mutableStateOf<Unplayable?>(null)
    val endsSoon = EndsSoonWarning()

    // Whether the warning's notice is on screen now.
    val endsSoonShows: Boolean get() = !failed && endsSoon.onScreen(barShows)
    var fellBack by mutableStateOf<FellBack?>(null)
    var subtitleNotice by mutableStateOf<SubtitleNews?>(null)
    var serverJudges = false

    val playerFailedUnjudged: Boolean get() = !serverJudges && state.phase == PlayerPhase.FAILED
    val failed: Boolean get() = unplayable != null || playerFailedUnjudged
    val why: Unplayable? get() = unplayable ?: Unplayable.OnThisDevice.takeIf { playerFailedUnjudged }
    val judging: Boolean get() = serverJudges && unplayable == null && state.phase == PlayerPhase.FAILED
    val keepsScreenOn: Boolean
        get() = !paused && (state.phase == PlayerPhase.READY || state.phase == PlayerPhase.BUFFERING)

    fun rowRequester(row: TrackRow): FocusRequester = tracks.rowRequester(row)

    fun showPictures(shown: ShownPictures) = tracks.showPictures(shown, playerLink, player)

    fun showInFile(trackId: String?) = tracks.showInFile(trackId, player, heard)

    fun focused(control: BandControl) {
        overlay.spot = control
    }

    fun rows(of: TrackColumn): List<TrackRow> = tracks.rows(of, state, playerLink)

    fun tracksLoaded(unloaded: Boolean, show: () -> Unit) =
        tracks.tracksLoaded(unloaded, shown, state, playerLink, show)

    fun focusReplacedRow() = tracks.focusReplacedRow(shown, state, playerLink)

    fun press(key: Key): Boolean {
        seek.clearSuppressed(key)
        overlay.presses++
        otherKey()
        next.onKeyPressed()
        if (next.isShowing) return pressInOffer(key)
        if (pressMedia(key)) return true
        if (key == Key.Info) return pressInfoKey()
        return when (shown) {
            Shown.Nothing, Shown.Timeline -> pressOnPicture(key)
            Shown.Band -> pressInBand(key)
            Shown.Tracks -> tracks.pressInTracks(key, state, playerLink, player, callbacks)
            Shown.Info -> sheets.pressInInfo(key, serverPlayback?.playback?.limit)
            Shown.Chapters -> chapterStrip.press(key, onPlay = ::playChapter)
        }
    }

    fun keyDown(key: Key, repeats: Int, atMs: Long): Boolean {
        if (key !in PLAYER_KEYS) {
            otherKey()
            return false
        }
        if (repeats > 0) {
            if (next.isShowing) return true
            if (seek.isSuppressed(key)) return true
            // Held, Select would play the chapter over and over, from the press that opened the strip on.
            if (shown == Shown.Chapters && key in SELECT_KEYS) return true
            if (seek.ownsActivePress(key)) {
                overlay.presses++
                seek.repeated(key)
                return true
            }
            return if (isSeekStartKey(key)) true else press(key)
        }
        seek.clearSuppressed(key)
        if (next.isShowing) return pressInOffer(key)
        if (!isSeekStartKey(key)) return press(key)
        return startSeek(key, atMs)
    }

    private fun pressInOffer(key: Key): Boolean {
        next.onKeyPressed()
        if (next.isCounting) {
            when (key) {
                Key.MediaPlayPause -> {
                    togglePlay()
                    return true
                }
                Key.MediaPlay -> {
                    play()
                    return true
                }
                Key.MediaPause -> {
                    pause()
                    return true
                }
                else -> Unit
            }
        }
        when (key) {
            Key.DirectionLeft -> next.moveFocus(OfferButton.Primary)
            Key.DirectionRight -> next.moveFocus(OfferButton.Secondary)
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> runOfferAction(next.chooseFocused())
            Key.MediaNext -> if (next.hasNext) {
                next.onKeyPressed()
                onPlayNext(true)
            }
            else -> Unit
        }
        return true
    }

    private fun runOfferAction(action: NextAction?) {
        when (action) {
            NextAction.PlayNextNow -> onPlayNext(true)
            NextAction.BackToShow -> onBackToShow()
            null -> if (!next.isShowing) picture.requestFocus()
        }
    }

    fun direction(key: Key, repeats: Int, atMs: Long): Boolean = keyDown(key, repeats, atMs)

    fun otherKey() = seek.otherKey()

    fun back(): Boolean {
        if (failed) return false
        if (state.phase == PlayerPhase.FAILED) return endsSoon.dismiss(barShows)
        if (next.isCounting) {
            next.dismiss()
            picture.requestFocus()
            return true
        }
        if (next.isStillWatching) {
            next.onKeyPressed()
            onBackToShow()
            return true
        }
        if (seekingTo != null) {
            dropSeek()
            return true
        }
        // A panel is on top of the warning's notice, so Back closes it first.
        if (shown != Shown.Tracks && shown != Shown.Info && endsSoon.dismiss(barShows)) return true
        when (shown) {
            Shown.Nothing -> return false
            Shown.Tracks -> showBand(BandControl.Tracks)
            Shown.Info -> sheets.backInInfo { showBand(BandControl.Info) }
            Shown.Chapters -> showBand(BandControl.Chapters)
            Shown.Band, Shown.Timeline -> hide()
        }
        return true
    }

    private fun isSeekStartKey(key: Key): Boolean = when {
        shown == Shown.Nothing || shown == Shown.Timeline ->
            key == Key.DirectionLeft || key == Key.DirectionRight ||
                key == Key.MediaRewind || key == Key.MediaFastForward
        shown == Shown.Band ->
            key == Key.MediaRewind || key == Key.MediaFastForward ||
                (spot == BandControl.Timeline && (key == Key.DirectionLeft || key == Key.DirectionRight))
        else -> false
    }

    private fun startSeek(key: Key, atMs: Long): Boolean {
        overlay.presses++
        val durationMs = state.durationMs
        val fallback = player?.positionMs() ?: positionMs
        val isMediaSeek = key == Key.MediaRewind || key == Key.MediaFastForward
        if (shown == Shown.Band && (spot == BandControl.Timeline || isMediaSeek)) {
            seek.beginTimeline(key, atMs, durationMs, fallback, skipMs())
            return true
        }
        if ((durationMs ?: 0L) <= 0L) return true
        if (shown == Shown.Timeline) overlay.shown = Shown.Nothing
        val started = seek.beginPicture(key, atMs, durationMs, fallback, skipMs(), pictureSkip.readout) ?: return true
        pictureSkip.onPressStarted(started.readout, started.directionChanged, loadingNow)
        return true
    }

    fun seekFrame(atMs: Long) {
        seek.frame(
            atMs, state.durationMs, paused, player, player?.positionMs() ?: positionMs,
            onHoldOnTimeline = { if (shown != Shown.Band) showBand(BandControl.Timeline) },
            onPictureHold = { readout, speed -> if (shown == Shown.Nothing) pictureSkip.onHoldFrame(readout, speed) },
            onPictureUnheard = { pictureSkip.cancel(loadingNow); letFrameGo() },
        )
    }

    fun released(key: Key, cancelled: Boolean, atMs: Long) {
        seek.release(
            key, cancelled, atMs, ::dropSeek,
            onSeekPicture = { readout ->
                val onPicture = shown == Shown.Nothing
                seekTo(readout.targetMs, fromSeek = true, fromPictureSkip = onPicture)
                positionMs = readout.targetMs
                if (onPicture) pictureSkip.onSeeked(readout, loadingNow)
            },
            onSeekTimeline = { place -> seekTo(place, fromSeek = true, fromPictureSkip = false); positionMs = place },
            onLetFrameGo = ::letFrameGo,
        )
    }

    fun quiet() {
        if (waitsOnViewer || shown == Shown.Tracks || shown == Shown.Info || shown == Shown.Nothing) return
        hide()
    }

    fun opened(opened: VideoPlayer, link: String, returning: Boolean, holds: Holds = Holds.Never, putAway: Boolean = returning) {
        player = opened
        resetLink(link)
        positionMs = opened.positionMs()
        overlay.asked = null
        seek.resetForNewPlayer()
        pictureSkip.reset()
        tracks.onOpened()
        state = opened.state
        startsAgainPaused = null
        overlay.onOpened(opened, state, returning, holds)
        val keepsTracks = tracks.keepsTracksOnOpen(putAway, shown)
        val keepsInfo = !putAway && shown == Shown.Info
        if (returning) {
            overlay.ask(player, play = false)
            when {
                keepsTracks -> tracks.focusRow(column, row, state, playerLink)
                keepsInfo -> focusInfo()
                else -> showBand(BandControl.PlayPause)
            }
            return
        }
        when (shown) {
            Shown.Band -> focus(spot)
            Shown.Tracks -> if (keepsTracks) tracks.focusRow(column, row, state, playerLink) else showBand(BandControl.Tracks)
            Shown.Info -> focusInfo()
            Shown.Chapters -> chapterStrip.focusAgain()
            Shown.Nothing, Shown.Timeline -> picture.requestFocus()
        }
    }

    fun startsAt(placeMs: Long) = overlay.startsAt(placeMs)

    fun filmOpened() = overlay.filmOpened(seek.holdHeld, seek::holdFrame, player)

    fun tryAgain() {
        unplayable = null
        overlay.onTryAgain()
        dropSeek()
        pictureSkip.reset()
        startsAgainPaused = null
        lengthMs = null
    }

    fun seekTo(place: Long, fromSeek: Boolean = false, fromPictureSkip: Boolean = false) {
        val open = player ?: return
        jump(open, place, fromSeek, fromPictureSkip)
        callbacks.onMoved(paused)
    }

    fun activate(control: BandControl) {
        when (control) {
            BandControl.Timeline -> selectOnTimeline()
            BandControl.StartOver -> startOver()
            BandControl.SkipBack -> skip(-skipMs())
            BandControl.PlayPause -> togglePlay()
            BandControl.SkipForward -> skip(skipMs())
            BandControl.Tracks -> openTracks()
            BandControl.Chapters -> openChapters()
            BandControl.NextEpisode -> if (next.hasNext) {
                next.onKeyPressed()
                onPlayNext(true)
            }
            BandControl.Info -> openInfo()
        }
    }

    // Seeks to 0:00 and keeps playing.
    fun startOver() {
        val open = player ?: return
        jump(open, 0L)
        overlay.askToPlay(open)
        callbacks.onMoved(paused)
    }

    fun openLimitMenu() = sheets.openLimitMenu()

    fun limitInUse(): PictureLimit? = sheets.limitInUse()

    fun chooseLimit(limit: PictureLimit?) = sheets.chooseLimit(limit, serverPlayback?.playback?.limit)

    fun openInfo() = sheets.openInfo(onBeforeShow = {
        pictureSkip.dismissForBar(loadingNow)
        seek.drop(::letFrameGo)
    }) { overlay.shown = Shown.Info }

    fun openTechnicalDetails() = sheets.openTechnicalDetails()

    fun focusInfo() = sheets.focusInfo()

    fun choose(choice: TrackRow) = tracks.choose(choice, player, state, playerLink, callbacks)

    fun endFellBack(ended: FellBack) {
        if (fellBack === ended) fellBack = null
    }

    fun focusedOn(of: TrackColumn, index: Int): Boolean = tracks.focusedOn(of, index)

    fun focusedRow(of: TrackColumn, index: Int) = tracks.focusedRow(of, index)

    fun dropSeek() {
        pictureSkip.cancel(loadingNow)
        seek.drop(::letFrameGo)
    }

    fun showBand(control: BandControl) {
        pictureSkip.dismissForBar(loadingNow)
        seek.clearUnheard()
        overlay.shown = Shown.Band
        focus(control)
    }

    fun hide() {
        overlay.shown = Shown.Nothing
        dropSeek()
        picture.requestFocus()
    }

    private fun pressMedia(key: Key): Boolean {
        when (key) {
            Key.MediaPlayPause -> togglePlay()
            Key.MediaPlay -> play()
            Key.MediaPause -> pause()
            Key.MediaRewind -> mediaSkip(-skipMs())
            Key.MediaFastForward -> mediaSkip(skipMs())
            Key.MediaPrevious -> startOver()
            Key.MediaNext -> if (next.hasNext) onPlayNext(true)
            else -> return false
        }
        return true
    }

    private fun play() {
        if (player == null) return
        overlay.askToPlay(player)
        callbacks.onMoved(paused)
    }

    private fun jump(open: VideoPlayer, place: Long, fromSeek: Boolean = false, fromPictureSkip: Boolean = false) {
        if (!fromSeek) {
            dropSeek()
        } else if (!fromPictureSkip) {
            pictureSkip.cancel(loadingNow)
        }
        open.seekTo(place)
        jumps++
        overlay.onJump(place)
    }

    private fun pressOnPicture(key: Key): Boolean {
        when (key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (seekingTo != null) selectOnTimeline() else togglePlay()
            Key.DirectionDown -> showBand(BandControl.Tracks)
            Key.DirectionUp -> showBand(BandControl.Timeline)
            else -> return false
        }
        return true
    }

    private fun pressInBand(key: Key): Boolean {
        if (spot == BandControl.Timeline) return pressOnTimeline(key)
        val buttons = bandButtons()
        val index = buttons.indexOf(spot)
        when (key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> activate(spot)
            Key.DirectionLeft -> buttons.getOrNull(index - 1)?.let(::focus)
            Key.DirectionRight -> buttons.getOrNull(index + 1)?.let(::focus)
            Key.DirectionUp -> focus(BandControl.Timeline)
            Key.DirectionDown -> Unit
            else -> return false
        }
        return true
    }

    private fun pressOnTimeline(key: Key): Boolean {
        when (key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> selectOnTimeline()
            Key.DirectionDown -> focus(BandControl.PlayPause)
            Key.DirectionUp -> Unit
            else -> return false
        }
        return true
    }

    private fun pressInfoKey(): Boolean {
        if (failed) return false
        if (shown != Shown.Info) openInfo()
        return true
    }

    private fun openTracks() {
        pictureSkip.dismissForBar(loadingNow)
        seek.clearUnheard()
        overlay.shown = Shown.Tracks
        tracks.open(state, playerLink)
    }

    private fun openChapters() {
        pictureSkip.dismissForBar(loadingNow)
        seek.clearUnheard()
        overlay.shown = Shown.Chapters
        chapterStrip.focus(chapterPlaying(chapters, positionMs) ?: 0)
    }

    // The place is set at once, so that the chapter reads as playing before the player has reached it.
    fun playChapter(chapter: FilmChapter) {
        if (player == null) return
        seekTo(chapter.startMs)
        positionMs = chapter.startMs
    }

    private fun togglePlay() {
        if (waitsOnViewer) play() else pause()
    }

    private fun pause() {
        overlay.holding = false
        seek.clearFrameHeld()
        if (player != null) {
            overlay.ask(player, play = false)
            callbacks.onMoved(true)
        }
        showPaused()
    }

    private fun pausedForSound() {
        overlay.asked = null
        seek.clearFrameHeld()
        callbacks.onMoved(true)
        showPaused()
    }

    private fun showPaused() {
        if (next.isCounting) return
        if (shown == Shown.Nothing || shown == Shown.Timeline) showBand(BandControl.Timeline)
    }

    private fun mediaSkip(by: Long) {
        if (shown != Shown.Nothing && shown != Shown.Timeline) return skip(by)
        val open = player ?: return
        val started = seek.immediatePictureSkip(
            by > 0, abs(by), state.durationMs, open.positionMs(), pictureSkip.readout, ::letFrameGo,
        ) ?: return
        if (shown == Shown.Timeline) overlay.shown = Shown.Nothing
        pictureSkip.onImmediateSkip(started.readout, started.directionChanged, loadingNow)
        jump(open, started.readout.targetMs, fromSeek = true, fromPictureSkip = true)
        positionMs = started.readout.targetMs
        callbacks.onMoved(paused)
    }

    private fun skip(by: Long) {
        val open = player ?: return
        val end = state.durationMs ?: return
        jump(open, (open.positionMs() + by).coerceIn(0, end))
        positionMs = open.positionMs()
        callbacks.onMoved(paused)
    }

    private fun letFrameGo() {
        if (!seek.frameHeld) return
        seek.clearFrameHeld()
        overlay.ask(player, play = true)
    }

    private fun selectOnTimeline() {
        if (seekingTo == null && !waitsOnViewer) return pause()
        val open = player ?: return
        seek.consumeForPlay()?.let { place ->
            jump(open, place, fromSeek = true, fromPictureSkip = false)
            positionMs = place
        }
        overlay.askToPlay(player)
        callbacks.onMoved(paused)
    }

    private fun focus(control: BandControl) {
        if (control != BandControl.Timeline) dropSeek()
        overlay.spot = control
        requesters.getValue(control).requestFocus()
    }
}
