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
import dev.octave.playback.PictureLimit
import dev.octave.playback.StartedPlayback
import dev.octave.player.DECODED_UNLESS_CHOSEN
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import dev.octave.player.SoundFormat
import dev.octave.player.VideoPlayer
import java.util.Locale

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
}

internal enum class InfoLevel { Summary, Technical, Limit }

internal enum class BandControl { Timeline, SkipBack, PlayPause, SkipForward, Tracks, Info }

// The band's buttons, left to right, under the timeline. Skip buttons show only while a screen reader owns the remote.
private val BUTTONS = listOf(BandControl.PlayPause, BandControl.Tracks, BandControl.Info)
private val READER_BUTTONS = listOf(
    BandControl.SkipBack,
    BandControl.PlayPause,
    BandControl.SkipForward,
    BandControl.Tracks,
    BandControl.Info,
)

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
    val matchFrameRate: () -> Boolean = { false },
    val soundNotSent: () -> Set<SoundFormat> = { DECODED_UNLESS_CHOSEN },
    val soundChosen: () -> Boolean = { false },
    val pictureLimit: () -> PictureLimit? = { null },
    val skipMs: () -> Long,
) {
    private val overlay = PlayerOverlayState()
    private val seek = SeekHoldState()
    val pictureSkip = PictureSkipState()
    private val tracks = PlayerTrackSelections(viewer, unknownLanguage)
    private val sheets = PlayerSheetsState(pictureLimit)

    private var screenReader by mutableStateOf(false)

    fun onScreenReaderChanged(on: Boolean) {
        if (screenReader == on) return
        screenReader = on
        if (!on && shown == Shown.Band && (spot == BandControl.SkipBack || spot == BandControl.SkipForward)) {
            focus(BandControl.PlayPause)
        }
    }

    private fun bandButtons(): List<BandControl> = if (screenReader) READER_BUTTONS else BUTTONS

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
            heard = value
            value.durationMs?.let { lengthMs = it }
            overlay.onPlayWhenReady(value.playWhenReady)
            if (pausedItself) pausedForSound()
            tracks.onStateChanged(value, playerLink, player, callbacks) { fellBack = it }
            if (firstFrame && value.showsHdr) overlay.onHdrFirstFrame(player)
            if (value.leavesTvAsItIs) overlay.onLeavesTvAsItIs(seek.holdHeld, seek::holdFrame, player)
        }
    private var heard by mutableStateOf(PlayerState())

    // The film's length as the bar shows it: a playback replacing this one keeps it until its own player knows.
    var lengthMs by mutableStateOf<Long?>(null)

    // Set while the film starts again from where it was, with no player yet: whether it was paused.
    var startsAgainPaused by mutableStateOf<Boolean?>(null)

    // What the bar's Pause or Play goes by.
    val showsPlay: Boolean get() = startsAgainPaused ?: waitsOnViewer

    // The link loaded by the player open now, or by the one let go last, whose place the request keeps.
    var playerLink by mutableStateOf<String?>(null)

    var serverAudio: ServerAudio?
        get() = tracks.serverAudio
        set(value) = tracks.setServerAudio(value, heard, playerLink, player, callbacks) { fellBack = it }

    var serverSubtitles: ServerSubtitles?
        get() = tracks.serverSubtitles
        set(value) = tracks.setServerSubtitles(value, heard, player)

    var unmetLanguages: UnmetLanguages
        get() = tracks.unmetLanguages
        set(value) {
            tracks.unmetLanguages = value
        }

    var pickedAudio: String?
        get() = tracks.pickedAudio
        set(value) {
            tracks.pickedAudio = value
        }

    var pickedSubtitles: String?
        get() = tracks.pickedSubtitles
        set(value) {
            tracks.pickedSubtitles = value
        }

    var pictures: ShownPictures?
        get() = tracks.pictures
        set(value) {
            tracks.pictures = value
        }

    val tracksUnloaded: Boolean get() = tracks.tracksUnloaded
    val tracksTries: Int get() = tracks.tracksTries
    val rowsReplaced: Int get() = tracks.rowsReplaced
    val column: TrackColumn get() = tracks.column
    val row: Int get() = tracks.row

    // The server's current playback and version metadata for How it plays; none for a bundled film.
    var serverPlayback by mutableStateOf<ServerPlaybackInfo?>(null)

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
        set(value) {
            overlay.resumedAt = value
        }

    val seekingTo: Long? get() = seek.seekingTo
    val bubbleShows: Boolean get() = seek.bubbleShows
    val seekSpeed: Int get() = seek.seekSpeed(state.durationMs)
    val seeksForward: Boolean get() = seek.seeksForward
    val seekUnderWay: Boolean get() = seek.underWay(failed)

    // Counts the film's jumps to another place, so the system's controls hear of each.
    var jumps by mutableIntStateOf(0)
        private set

    val infoLevel: InfoLevel get() = sheets.infoLevel
    val infoScroll: InfoScroll get() = sheets.infoScroll
    val infoTechnicalScroll: InfoScroll get() = sheets.infoTechnicalScroll
    var infoScrollStep: Float
        get() = sheets.infoScrollStep
        set(value) {
            sheets.infoScrollStep = value
        }
    var infoCovers: Float
        get() = sheets.infoCovers
        set(value) {
            sheets.infoCovers = value
        }
    var infoCoversTechnical: Boolean
        get() = sheets.infoCoversTechnical
        set(value) {
            sheets.infoCoversTechnical = value
        }

    val picture = FocusRequester()
    val requesters = BandControl.entries.associateWith { FocusRequester() }
    val infoDetailsRequester: FocusRequester get() = sheets.infoDetailsRequester
    val infoTechnicalRequester: FocusRequester get() = sheets.infoTechnicalRequester
    val limitRow: LimitRow get() = sheets.limitRow

    val paused: Boolean get() = overlay.isPaused(seek.frameHeld, state.playWhenReady)
    val waitsOnViewer: Boolean get() = overlay.waitsOnViewer(seek.frameHeld, state.playWhenReady)

    var unplayable by mutableStateOf<Unplayable?>(null)
    var endsSoon by mutableStateOf(false)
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
        overlay.presses++
        otherKey()
        if (pressMedia(key)) return true
        if (key == Key.Info) return pressInfoKey()
        return when (shown) {
            Shown.Nothing, Shown.Timeline -> pressOnPicture(key)
            Shown.Band -> pressInBand(key)
            Shown.Tracks -> tracks.pressInTracks(key, state, playerLink, player, callbacks)
            Shown.Info -> sheets.pressInInfo(key, serverPlayback?.playback?.limit)
        }
    }

    fun otherKey() = seek.otherKey()

    fun back(): Boolean {
        if (failed || state.phase == PlayerPhase.FAILED) return false
        if (seekingTo != null) {
            dropSeek()
            return true
        }
        when (shown) {
            Shown.Nothing -> return false
            Shown.Tracks -> showBand(BandControl.Tracks)
            Shown.Info -> sheets.backInInfo { showBand(BandControl.Info) }
            Shown.Band, Shown.Timeline -> hide()
        }
        return true
    }

    fun direction(key: Key, repeats: Int, atMs: Long): Boolean {
        val onTimeline = shown == Shown.Band && spot == BandControl.Timeline
        if (!onTimeline && shown != Shown.Nothing && shown != Shown.Timeline) return press(key)
        overlay.presses++
        val durationMs = state.durationMs
        val fallback = player?.positionMs() ?: positionMs
        var pictureAnchor: Long? = null
        var pictureTarget: Long? = null
        if (!onTimeline && repeats == 0 && (durationMs ?: 0L) > 0L) {
            if (shown == Shown.Timeline) overlay.shown = Shown.Nothing
            pictureTarget = pictureSkip.beginPress(
                forward = key == Key.DirectionRight || key == Key.MediaFastForward,
                skipMs = skipMs(),
                fallbackPositionMs = fallback,
                durationMs = durationMs!!,
            )
            pictureAnchor = pictureSkip.holdAnchorMs
        }
        seek.begin(
            key = key,
            repeats = repeats,
            atMs = atMs,
            durationMs = durationMs,
            fallbackPositionMs = fallback,
            skipMs = skipMs(),
            onShowTimeline = {},
            pictureAnchorMs = pictureAnchor,
            pictureTargetMs = pictureTarget,
        )
        return true
    }

    fun seekFrame(atMs: Long) {
        seek.frame(
            atMs = atMs,
            durationMs = state.durationMs,
            paused = paused,
            player = player,
            fallbackPositionMs = player?.positionMs() ?: positionMs,
            onHoldOnTimeline = { if (shown != Shown.Band || spot != BandControl.Timeline) showBand(BandControl.Timeline) },
            onPictureHold = pictureSkip::updateHold,
            onPictureUnheard = ::cancelPictureHold,
        )
    }

    fun released(key: Key, cancelled: Boolean, atMs: Long) {
        seek.release(
            key = key,
            cancelled = cancelled,
            atMs = atMs,
            onDrop = ::dropSeek,
            onSeek = { place ->
                val fromPictureSkip = shown == Shown.Nothing
                seekTo(place, fromPictureSkip)
                positionMs = place
                if (fromPictureSkip) {
                    pictureSkip.onSeeked(
                        soughtMs = place,
                        fallbackForward = key == Key.DirectionRight || key == Key.MediaFastForward,
                        fallbackAnchorMs = fallbackBeforeSeek(place, key),
                    )
                }
            },
            onLetFrameGo = ::letFrameGo,
        )
    }

    fun quiet() {
        if (waitsOnViewer || shown == Shown.Tracks || shown == Shown.Info || shown == Shown.Nothing) return
        hide()
    }

    fun opened(
        opened: VideoPlayer,
        link: String,
        returning: Boolean,
        holds: Holds = Holds.Never,
        putAway: Boolean = returning,
    ) {
        player = opened
        playerLink = link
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

    fun seekTo(place: Long, fromPictureSkip: Boolean = false) {
        val open = player ?: return
        jump(open, place, fromPictureSkip)
        callbacks.onMoved(paused)
    }

    fun activate(control: BandControl) {
        when (control) {
            BandControl.Timeline -> selectOnTimeline()
            BandControl.SkipBack -> skip(-skipMs())
            BandControl.PlayPause -> togglePlay()
            BandControl.SkipForward -> skip(skipMs())
            BandControl.Tracks -> openTracks()
            BandControl.Info -> openInfo()
        }
    }

    fun openLimitMenu() = sheets.openLimitMenu()

    fun limitInUse(): PictureLimit? = sheets.limitInUse()

    fun chooseLimit(limit: PictureLimit?) = sheets.chooseLimit(limit, serverPlayback?.playback?.limit)

    fun openInfo() = sheets.openInfo(onBeforeShow = {
        pictureSkip.dismissForBar(loadingNow)
        dropSeek()
    }) { overlay.shown = Shown.Info }

    fun openTechnicalDetails() = sheets.openTechnicalDetails()

    fun focusInfo() = sheets.focusInfo()

    fun choose(choice: TrackRow) = tracks.choose(choice, player, state, playerLink, callbacks)

    fun endFellBack(ended: FellBack) {
        if (fellBack === ended) fellBack = null
    }

    fun focusedRow(of: TrackColumn, index: Int) = tracks.focusedRow(of, index)

    fun dropSeek() {
        pictureSkip.cancel()
        seek.drop(::letFrameGo)
    }

    private fun fallbackBeforeSeek(place: Long, key: Key): Long {
        val forward = key == Key.DirectionRight || key == Key.MediaFastForward
        return if (forward) (place - skipMs()).coerceAtLeast(0L) else place + skipMs()
    }

    private fun cancelPictureHold() {
        pictureSkip.cancel()
        seek.stopPictureHold(::letFrameGo)
    }

    fun showBand(control: BandControl) {
        pictureSkip.dismissForBar(loadingNow)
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
            Key.MediaPrevious -> seekTo(0)
            else -> return false
        }
        return true
    }

    private fun play() {
        if (player == null) return
        overlay.askToPlay(player)
        callbacks.onMoved(paused)
    }

    private fun jump(open: VideoPlayer, place: Long, fromPictureSkip: Boolean = false) {
        if (!fromPictureSkip) pictureSkip.cancel()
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
        overlay.shown = Shown.Tracks
        tracks.openColumn(TrackColumn.Subtitles, state, playerLink)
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
        if (shown == Shown.Nothing || shown == Shown.Timeline) showBand(BandControl.Timeline)
    }

    private fun mediaSkip(by: Long) {
        if (shown != Shown.Nothing && shown != Shown.Timeline) return skip(by)
        val open = player ?: return
        val end = state.durationMs ?: return
        if (shown == Shown.Timeline) overlay.shown = Shown.Nothing
        val target = pictureSkip.mediaPress(
            forward = by > 0,
            skipMs = kotlin.math.abs(by),
            fallbackPositionMs = open.positionMs(),
            durationMs = end,
        )
        jump(open, target, fromPictureSkip = true)
        positionMs = target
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
            jump(open, place)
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
