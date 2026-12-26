package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
import dev.octave.player.AudioTrack
import dev.octave.player.DECODED_UNLESS_CHOSEN
import dev.octave.player.DynamicRange
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import dev.octave.player.SoundFormat
import dev.octave.player.SoundOutput
import dev.octave.player.SubtitleChoice
import dev.octave.player.VideoPlayer
import dev.octave.tv.settings.LIMIT_CHOICES
import java.util.Locale

// What shows over the picture.
internal enum class Shown {
    // The picture alone, with nothing focused: every key acts directly.
    Nothing,

    // The band without its buttons, nothing focused: while a skip shows where the film is.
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

// The band's buttons, left to right, under the timeline.
private val BUTTONS = listOf(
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

// What shows over the picture, where focus is, and how the remote moves it.
// `player` is the one open now, none while Octave is put away. `skipMs` is the skip step chosen in Settings,
// read at each press, `matchFrameRate` the Match frame rate chosen there, and `soundNotSent` the sound formats chosen
// there to decode here rather than send as they are, with `soundChosen` whether the viewer chose them, so that a format
// the TV doesn't report is decoded too; all read as each film loads. `viewer` is the language the track names are shown in, and `unknownLanguage` the word a track with neither a language nor a name
// shows.
internal class PlayerControls(
    startedAtMs: Long,
    private val viewer: Locale,
    private val unknownLanguage: String,
    val matchFrameRate: () -> Boolean = { false },
    val soundNotSent: () -> Set<SoundFormat> = { DECODED_UNLESS_CHOSEN },
    val soundChosen: () -> Boolean = { false },
    val pictureLimit: () -> PictureLimit? = { null },
    val skipMs: () -> Long,
) {
    var player by mutableStateOf<VideoPlayer?>(null)

    // What the player says, as it says it. Once it says what was last asked of it, nothing waits.
    var state: PlayerState
        get() = heard
        set(value) {
            val pausedItself = value.pausedForSound && !heard.pausedForSound
            val firstFrame = value.firstFrameShown && !heard.firstFrameShown
            heard = value
            value.durationMs?.let { lengthMs = it }
            if (asked == value.playWhenReady) asked = null
            if (pausedItself) pausedForSound()
            leavePlayersAudio(value)
            keepPlayersAudio(value)
            selectWantedAudio(value)
            selectWantedSubtitles(value)
            pickLeft(value)
            if (firstFrame && covered && value.showsHdr) waitForTheTv()
            if (playsUnlessTvSwitches && value.leavesTvAsItIs) letFilmGo()
        }
    private var heard by mutableStateOf(PlayerState())

    // The film's length as the bar shows it: a playback replacing this one keeps it until its own player knows.
    var lengthMs by mutableStateOf<Long?>(null)

    // Set while the film starts again from where it was, with no player yet: whether it was paused.
    var startsAgainPaused by mutableStateOf<Boolean?>(null)

    // What the bar's Pause or Play goes by.
    val showsPlay: Boolean get() = startsAgainPaused ?: waitsOnViewer

    // Play (true) or pause (false), as this screen last asked the player, until its state says so: the player acts at
    // once, and says so a moment later.
    private var asked by mutableStateOf<Boolean?>(null)

    // The link loaded by the player open now, or by the one let go last, whose place the request keeps. A sample of
    // that player, its place or its state is bound to this link, not to whatever link has come since.
    var playerLink by mutableStateOf<String?>(null)

    // The server's audio tracks for the Audio column, where its Play takes a pick; none for the test film, or a server
    // that takes none, whose column lists the player's own tracks.
    var serverAudio: ServerAudio?
        get() = shownAudio
        set(value) {
            shownAudio = value
            // Tracks that come after the player opened: the pick waiting for them is switched to now, before the viewer
            // can switch, never by the state that follows their switch.
            keepPlayersAudio(heard)
            selectWantedAudio(heard)
        }
    private var shownAudio by mutableStateOf<ServerAudio?>(null)

    // The server's tracks didn't load: the message and Try again stand where the rows would be, until they do.
    var tracksUnloaded by mutableStateOf<UnloadedTracks?>(null)
        private set

    // Counts each Try again, for the title's tracks to be asked for again.
    var tracksTries by mutableIntStateOf(0)
        private set

    // Counts each time the rows and Try again replace each other under focus, for focus to go to the row in use, or to
    // Try again, once they show.
    var rowsReplaced by mutableIntStateOf(0)
        private set

    // Hears the viewer pick a server's audio track that the player can't switch to itself: a new Play asks for it.
    var onPickAudio: (trackId: String) -> Unit = {}

    // Hears the viewer switch to a track inside the file playing, so a later Play of this viewing asks for it.
    var onKeepAudio: (trackId: String) -> Unit = {}

    // Hears that the player went back from a track switched to in the file, and to which: none where which one plays
    // isn't known for sure. `failedId`: the track left, where its sound couldn't play on this TV.
    var onAudioLeft: (failedId: String?, playing: String?) -> Unit = { _, _ -> }

    // The server's audio track picked for this viewing, as it plays: switched to in the file, or the one the playback
    // was asked for. None until a pick plays, and none once the server plays its own choice again.
    var pickedAudio: String? = null

    // The pick a new player switches to in the file once it lists its tracks.
    private var wantedAudio: String? = null

    // One of the player's own tracks, picked before the title's tracks came to say which of the server's it is.
    private var playersAudio: String? = null

    // The server's subtitle tracks for the Subtitles column, where its Play takes a pick; none for the test film, or a
    // server that takes none, whose column lists the player's own tracks.
    var serverSubtitles: ServerSubtitles?
        get() = shownSubtitles
        set(value) {
            shownSubtitles = value
            // As for sound: tracks that come after the player opened switch it to the ones waiting for them.
            selectWantedSubtitles(heard)
        }
    private var shownSubtitles by mutableStateOf<ServerSubtitles?>(null)

    // The profile's languages the film playing has nothing in, each said under its column's heading.
    var unmetLanguages by mutableStateOf(UnmetLanguages())

    // The server's current playback and version metadata for How it plays; none for a bundled film.
    var serverPlayback by mutableStateOf<ServerPlaybackInfo?>(null)

    // Whether the server ended the playback of the player open, and the one replacing it has no player yet.
    val beingReplaced: Boolean
        get() = serverPlayback?.let { it.restarting || it.playback.link.url != playerLink } == true

    // Hear the viewer pick a server's subtitle track that a new Play brings; switch to one inside the file playing; and
    // turn subtitles off.
    var onPickSubtitles: (trackId: String) -> Unit = {}
    var onKeepSubtitles: (trackId: String) -> Unit = {}
    var onSubtitlesOff: () -> Unit = {}

    // The server's subtitle track in the file that shows for this viewing, which a new player switches to once it lists
    // its tracks.
    var pickedSubtitles: String? = null
    private var wantedSubtitles: String? = null

    // The picture subtitle that shows beside the film, read a part at a time; none while no such track does.
    var pictures by mutableStateOf<ShownPictures?>(null)

    // The player open now shows them at once, in place of a track it showed itself; one still to open starts with them.
    fun showPictures(shown: ShownPictures) {
        pictures = shown
        pickedSubtitles = null
        wantedSubtitles = null
        if (playerLink == shown.link) player?.selectSubtitles(SubtitleChoice.Pictures)
    }

    // Where the film is, read from the player as it plays.
    var positionMs by mutableLongStateOf(startedAtMs)

    // How far the film is loaded, read with the place.
    var bufferedMs by mutableLongStateOf(0L)

    // A film opens with nothing over it: the O's opening is its start.
    var shown by mutableStateOf(Shown.Nothing)
        private set

    // The control focused in the band.
    var spot by mutableStateOf(BandControl.PlayPause)
        private set

    // Where the marker is while Left or Right is down: the film seeks there once, on release. The playing place stays
    // marked until then.
    var seekingTo by mutableStateOf<Long?>(null)
        private set

    private val hold = SeekHold()

    // Where the press itself put the marker, before any hold moved it on.
    private var skippedTo: Long? = null

    // Left or Right is held with the marker set: the bubble shows over it, and the title makes room.
    val bubbleShows: Boolean get() = hold.held && seekingTo != null

    // How fast a hold moves the marker, from 1, and which way. 0 while the marker stands still: at the title's start or
    // end, or with the key not known to be down.
    val seekSpeed: Int get() = if (hold.underWay && !markerAtItsEnd) hold.speed else 0
    private val markerAtItsEnd: Boolean get() = seekingTo == if (hold.forward) state.durationMs else 0L
    val seeksForward: Boolean get() = hold.forward

    // Left or Right is down, so each frame drawn may move the marker.
    val seekUnderWay: Boolean get() = hold.underWay && !failed

    // A film that was playing holds its frame while Left or Right is held, still meaning to play.
    private var frameHeld by mutableStateOf(false)

    // "Resumed at" on the band after a start partway through, until the band hides.
    var resumedAt by mutableStateOf<Long?>(null)

    // The film hasn't opened yet, so where it is taken to is where it starts.
    private var starting = false

    // Counts presses, so the band's five seconds start again at each.
    var presses by mutableIntStateOf(0)
        private set

    // Counts the film's jumps to another place, so the system's controls hear of each.
    var jumps by mutableIntStateOf(0)
        private set

    var column by mutableStateOf(TrackColumn.Subtitles)
        private set
    var row by mutableIntStateOf(0)
        private set

    var infoLevel by mutableStateOf(InfoLevel.Summary)
        private set

    // How it plays, and Technical details inside it, each scroll when what they say is taller than the panel; Up and Down
    // move them by `infoScrollStep`, in pixels, which the panel sets once it knows its scale.
    val infoScroll = InfoScroll()
    val infoTechnicalScroll = InfoScroll()
    var infoScrollStep = 0f

    // How much of the picture, from its foot, How it plays covers: its panel grows with what it says.
    var infoCovers by mutableFloatStateOf(0.5f)

    // Whether that was measured with Technical details showing.
    var infoCoversTechnical by mutableStateOf(false)

    val picture = FocusRequester()
    val requesters = BandControl.entries.associateWith { FocusRequester() }
    val infoDetailsRequester = FocusRequester()
    val infoTechnicalRequester = FocusRequester()
    val limitRow = LimitRow()
    private val rowRequesters = mutableMapOf<String, FocusRequester>()

    fun rowRequester(row: TrackRow): FocusRequester = rowRequesters.getOrPut(row.key) { FocusRequester() }

    // Paused, as the player was last asked, or as it says: the one answer the bar and the reports both read. A frame
    // held for a seek is not a pause.
    val paused: Boolean get() = !frameHeld && !(asked ?: state.playWhenReady)

    // The player opened to wait paused, as one brought back after Octave was put away: it waits on the viewer until
    // they play it.
    var pausedStart = false
        private set

    // The film is still opening through the O, which covers it: it stays paused on its first frame until `filmOpened`,
    // whatever is pressed, and says so.
    private var covered = false

    // It plays once it has opened, unless the viewer has paused it meanwhile.
    private var holding by mutableStateOf(false)

    // It is held only in case it turns the TV to HDR, and plays as soon as it is known not to.
    private var playsUnlessTvSwitches = false

    // The player whose first frame, held for the opening, turns the TV to HDR. Kept however the TV answers for its screen
    // while it switches.
    //
    // shortcut: Android does not report whether the TV is already in HDR, so a film that starts with it there waits
    // without need; open at once when something reliable does.
    var switchesTv by mutableStateOf<VideoPlayer?>(null)
        private set

    // Paused until the viewer plays it, as a film that plays by itself once it has opened is not.
    val waitsOnViewer: Boolean get() = paused && !holding

    // Why the film can't play, set by where it comes from: the test film couldn't be read out of the app, or the
    // server refused or said the player can't go on.
    var unplayable by mutableStateOf<Unplayable?>(null)

    // The server warns the conversion may stop soon: the notice shows over the film, whatever else does.
    var endsSoon by mutableStateOf(false)

    // The sound switched to couldn't play on this TV and the one before it plays on: the notice says so until it is
    // cleared.
    var fellBack by mutableStateOf<FellBack?>(null)

    // The notice about a subtitle track that is still loading, or didn't load, until it has been read or gives way.
    var subtitleNotice by mutableStateOf<SubtitleNews?>(null)

    // From the server, a player that stops with an error is the server's to judge: it may start the film afresh.
    var serverJudges = false

    // How many first-playback subtitles are loading before the player opens (a cancelled load finishes after the next
    // begins). A load has its own bound, so the film's wait isn't counted meanwhile.
    var subtitleLoads = 0

    // Hears the viewer pause, play or move the film, as soon as the player is asked, with whether it is now paused. The
    // player's state says so only once it has acted, a moment later.
    var onMoved: (paused: Boolean) -> Unit = {}

    // A player stopped with an error that is not for this screen to judge.
    val playerFailedUnjudged: Boolean get() = !serverJudges && state.phase == PlayerPhase.FAILED

    // The film can't play: only the message's buttons can take focus.
    val failed: Boolean get() = unplayable != null || playerFailedUnjudged

    // What the message says, while the film can't play.
    val why: Unplayable? get() = unplayable ?: Unplayable.OnThisDevice.takeIf { playerFailedUnjudged }

    // The server is deciding what a player's error means.
    val judging: Boolean get() = serverJudges && unplayable == null && state.phase == PlayerPhase.FAILED

    // While the film plays or is meant to, waiting for more of it included; never paused, ended or failed.
    val keepsScreenOn: Boolean
        get() = !paused && (state.phase == PlayerPhase.READY || state.phase == PlayerPhase.BUFFERING)

    fun focused(control: BandControl) {
        spot = control
    }

    fun rows(of: TrackColumn): List<TrackRow> {
        if (unloaded(of)) return listOf(TrackRow.TryAgain)
        return when (of) {
            TrackColumn.Subtitles -> serverSubtitles
                ?.let { serverSubtitleRows(it, playerLink, state.subtitleTracks, viewer, unknownLanguage) }
                ?: subtitleRows(state, viewer, unknownLanguage)
            TrackColumn.Audio -> serverAudio?.let(::serverAudioRows) ?: audioRows(state)
        }
    }

    private fun unloaded(of: TrackColumn): Boolean = when (tracksUnloaded) {
        null -> of == TrackColumn.Audio && audioUnmatched
        UnloadedTracks.Both -> true
        UnloadedTracks.Audio -> of == TrackColumn.Audio
    }

    // The title's audio tracks came, but none of the file's can be matched to the player's own and the Play answer names
    // none: Audio says its tracks didn't load, as when they don't come, and Try again asks for them and matches again.
    val audioUnmatched: Boolean
        get() = serverAudio?.let { it.unmatched(playerTracks(it)) } == true

    // Try again took the place of Audio's rows, or they took its place, under focus: focus goes to the row in use.
    fun audioMatchChanged() {
        if (shown != Shown.Tracks || column != TrackColumn.Audio) return
        focusRow(column, rows(column).indexOfFirst { it.inUse }.coerceAtLeast(0))
    }

    private fun serverAudioRows(audio: ServerAudio): List<TrackRow> = serverAudioRows(
        audio,
        playingTrackId(audio, playerLink, state.audioTracks),
        bitstream = state.sound?.output == SoundOutput.PASSED_THROUGH,
        playerTracks = playerTracks(audio),
    )

    // Only the player of this playback's link says which of its tracks is which.
    private fun playerTracks(audio: ServerAudio): List<AudioTrack> =
        state.audioTracks.takeIf { playerLink == audio.playback.link.url }.orEmpty()

    // The title's tracks were asked for: `unloaded` says which didn't come, and `show` puts those that came in the
    // columns. Where the rows replace Try again under focus, focus goes to the row in use once they show, and where Try
    // again replaces the rows, to it; where nothing changes under focus, as when Try again fails again, focus stays.
    // One message across both columns is drawn apart from the columns, so moving to or from it moves focus too.
    fun tracksLoaded(unloaded: UnloadedTracks?, show: () -> Unit) {
        val focusedKey = rows(column).getOrNull(row)?.key
        val spannedBoth = tracksUnloaded == UnloadedTracks.Both
        show()
        tracksUnloaded = unloaded
        if (shown != Shown.Tracks) return
        val rows = rows(column)
        val sameLayout = spannedBoth == (unloaded == UnloadedTracks.Both)
        if (sameLayout && rows.getOrNull(row)?.key == focusedKey) return
        row = rows.indexOfFirst { it.inUse }.coerceAtLeast(0)
        rowsReplaced++
    }

    // The rows, or Try again, have shown in place of the other.
    fun focusReplacedRow() {
        if (shown == Shown.Tracks) focusRow(column, row)
    }

    // A key pressed with no overlay of Octave's own over the player. Answers whether the player took it.
    fun press(key: Key): Boolean {
        presses++
        otherKey()
        if (pressMedia(key)) return true
        if (key == Key.Info) return pressInfoKey()
        return when (shown) {
            Shown.Nothing, Shown.Timeline -> pressOnPicture(key)
            Shown.Band -> pressInBand(key)
            Shown.Tracks -> pressInTracks(key)
            Shown.Info -> pressInInfo(key)
        }
    }

    // A key other than Left or Right is down, the player's or not, as the volume's.
    fun otherKey() = hold.otherKey()

    // Back: cancels a seek before its key is released, steps back inside How it plays or closes a panel, or hides the
    // band. With nothing on screen it answers false, and the player is left.
    fun back(): Boolean {
        if (failed || state.phase == PlayerPhase.FAILED) return false
        if (seekingTo != null) {
            dropSeek()
            return true
        }
        when (shown) {
            Shown.Nothing -> return false
            Shown.Tracks -> closeTracks()
            Shown.Info -> backInInfo()
            Shown.Band, Shown.Timeline -> hide()
        }
        return true
    }

    // Left or Right down at `atMs`, `repeats` times repeated so far. On the picture or the timeline it moves the marker
    // by the skip step at once, and `seekFrame` moves it on while the key is held; the film seeks on release. Anywhere
    // else it is an ordinary press. Answers whether the player took it. A film of unknown length, as a live one, has no
    // place to move to.
    fun direction(key: Key, repeats: Int, atMs: Long): Boolean {
        val onTimeline = shown == Shown.Band && spot == BandControl.Timeline
        if (!onTimeline && shown != Shown.Nothing && shown != Shown.Timeline) return press(key)
        presses++
        if ((state.durationMs ?: 0L) <= 0L) return true
        if (repeats > 0) {
            hold.repeated(key)
            return true
        }
        hold.begin(key, atMs)
        if (shown == Shown.Nothing) shown = Shown.Timeline
        moveSeek(if (hold.forward) skipMs() else -skipMs())
        skippedTo = seekingTo
        return true
    }

    // A frame drawn while Left or Right is down. Held, the band shows on the timeline, a playing film holds its frame
    // and the marker moves on.
    fun seekFrame(atMs: Long) {
        val by = hold.moved(atMs, state.durationMs ?: 0L)
        if (!hold.held) return
        holdOnTimeline()
        moveSeek(by)
    }

    // Left or Right let go: the film seeks once, to the marker, or by the skip step alone after a short press, and
    // carries on playing or paused as it was. A release the system cancelled, as when another window takes the keys,
    // cancels the seek as Back does.
    fun released(key: Key, cancelled: Boolean, atMs: Long) {
        if (!hold.released(key, atMs)) return
        if (cancelled) return dropSeek()
        val place = (if (hold.shortAt(atMs)) skippedTo else seekingTo) ?: return letFrameGo()
        seekingTo = null
        seekTo(place)
        positionMs = place
        letFrameGo()
    }

    // Five seconds without a press: the band hides, never while paused or while a panel is open.
    fun quiet() {
        if (waitsOnViewer || shown == Shown.Tracks || shown == Shown.Info || shown == Shown.Nothing) return
        hide()
    }

    // A new player has opened. Back from being put away, it waits paused on the band;
    // otherwise focus goes where what shows says, as the message it replaces held it.
    // `holds`: whether the film waits on its first frame until `filmOpened`. `putAway`: it comes back from Octave being
    // put away, rather than in a new playback that starts paused.
    fun opened(opened: VideoPlayer, link: String, returning: Boolean, holds: Holds = Holds.Never, putAway: Boolean = returning) {
        player = opened
        playerLink = link
        positionMs = opened.positionMs()
        asked = null
        // A new player holds no frame for a seek, and the marker of the last one means nothing to it.
        frameHeld = false
        hold.end()
        seekingTo = null
        // A track picked from the player's own list, before the title's say which it is, outranks the one asked for.
        wantedAudio = pickedAudio.takeIf { playersAudio == null }
        wantedSubtitles = pickedSubtitles
        state = opened.state
        startsAgainPaused = null
        pausedStart = returning
        switchesTv = null
        playsUnlessTvSwitches = !returning && holds == Holds.WhenTheTvSwitches && state.screenShowsHdr
        covered = playsUnlessTvSwitches || (!returning && holds == Holds.Always)
        holding = covered
        if (covered) ask(play = false)
        // A pick that plays in a new playback keeps the panel open on its row, whose track stays listed.
        val serverColumn = if (column == TrackColumn.Audio) serverAudio else serverSubtitles
        val keepsTracks = !putAway && shown == Shown.Tracks && (serverColumn != null || unloaded(column))
        // A paused film started again under another picture limit keeps How it plays open.
        val keepsInfo = !putAway && shown == Shown.Info
        if (returning) {
            ask(play = false)
            when {
                keepsTracks -> focusRow(column, row)
                keepsInfo -> focusInfo()
                else -> showBand(BandControl.PlayPause)
            }
            return
        }
        when (shown) {
            Shown.Band -> focus(spot)
            Shown.Tracks -> if (keepsTracks) focusRow(column, row) else showBand(BandControl.Tracks)
            Shown.Info -> focusInfo()
            Shown.Nothing, Shown.Timeline -> picture.requestFocus()
        }
    }

    // The film starts at this place: in its first second it reads as 0:00, which is no place to have resumed at.
    fun startsAt(placeMs: Long) {
        resumedAt = placeMs.takeIf { it >= 1_000 }
        starting = true
    }

    // The film has opened: held, it plays from its first frame, or once a key held on the timeline is let go. The next
    // report says so, at the usual cadence. Resumed at a place, the bar shows where, as after a skip, and hides by itself.
    fun filmOpened() {
        starting = false
        if (resumedAt != null && shown == Shown.Nothing) shown = Shown.Timeline
        letFilmGo()
    }

    // The first frame turns the TV to HDR, so the film is held until it has opened, whatever its motion.
    private fun waitForTheTv() {
        switchesTv = player
        playsUnlessTvSwitches = false
    }

    // Held for its opening no longer.
    private fun letFilmGo() {
        covered = false
        playsUnlessTvSwitches = false
        if (!holding) return
        holding = false
        if (hold.held) {
            frameHeld = true
            return
        }
        ask(play = true)
    }

    // Plays at once, or, with the O still over the film, once it has opened.
    private fun askToPlay() {
        if (covered) {
            holding = true
            return
        }
        ask(play = true)
    }

    // Asked first, so that a player that says so at once is heard as agreeing.
    private fun ask(play: Boolean) {
        val open = player ?: return
        asked = play
        // Played, a start brought back paused no longer waits on the viewer.
        if (play) pausedStart = false
        if (play) open.play() else open.pause()
    }

    // Try again is a start: nothing shows over the O.
    fun tryAgain() {
        unplayable = null
        shown = Shown.Nothing
        dropSeek()
        // Until its player opens, nothing waits paused.
        asked = null
        startsAgainPaused = null
        lengthMs = null
        pausedStart = false
    }

    private fun pressMedia(key: Key): Boolean {
        when (key) {
            Key.MediaPlayPause -> togglePlay()
            Key.MediaPlay -> play()
            Key.MediaPause -> pause()
            Key.MediaRewind -> skip(-skipMs())
            Key.MediaFastForward -> skip(skipMs())
            Key.MediaPrevious -> seekTo(0)
            else -> return false
        }
        return true
    }

    private fun play() {
        if (player == null) return
        askToPlay()
        onMoved(paused)
    }

    // Playing or paused, the state is kept.
    fun seekTo(place: Long) {
        val open = player ?: return
        jump(open, place)
        onMoved(paused)
    }

    // Taken back to its start before it has opened, the film resumes nowhere.
    private fun jump(open: VideoPlayer, place: Long) {
        open.seekTo(place)
        jumps++
        if (starting && place < 1_000) resumedAt = null
    }

    // Select pauses and shows the band on the timeline, or plays where Back hid the paused band; Down shows the band on
    // Subtitles and audio, and Up on the timeline. Left and Right go to `direction`.
    private fun pressOnPicture(key: Key): Boolean {
        when (key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> togglePlay()
            Key.DirectionDown -> showBand(BandControl.Tracks)
            Key.DirectionUp -> showBand(BandControl.Timeline)
            else -> return false
        }
        return true
    }

    private fun pressInBand(key: Key): Boolean {
        if (spot == BandControl.Timeline) return pressOnTimeline(key)
        val index = BUTTONS.indexOf(spot)
        when (key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> activate(spot)
            Key.DirectionLeft -> BUTTONS.getOrNull(index - 1)?.let(::focus)
            Key.DirectionRight -> BUTTONS.getOrNull(index + 1)?.let(::focus)
            Key.DirectionUp -> focus(BandControl.Timeline)
            Key.DirectionDown -> Unit
            else -> return false
        }
        return true
    }

    // Select plays from where the paused film is, or from the marker while a key holds it, and pauses a playing film.
    // Left and Right go to `direction`.
    private fun pressOnTimeline(key: Key): Boolean {
        when (key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> selectOnTimeline()
            Key.DirectionDown -> focus(BandControl.PlayPause)
            Key.DirectionUp -> Unit
            else -> return false
        }
        return true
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

    // Inside How it plays: Select opens what the focused row holds; directions keep focus inside the panel.
    private fun pressInInfo(key: Key): Boolean {
        if (infoLevel == InfoLevel.Limit) return pressInLimitMenu(key)
        when (key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> selectInInfo()
            Key.DirectionUp -> stepInfo(-1)
            Key.DirectionDown -> stepInfo(1)
            Key.DirectionLeft -> stepAcrossInfo(toLimit = true)
            Key.DirectionRight -> stepAcrossInfo(toLimit = false)
            else -> return false
        }
        return true
    }

    private fun selectInInfo() {
        if (infoLevel != InfoLevel.Summary) return
        if (limitRow.onRow) openLimitMenu() else openTechnicalDetails()
    }

    // Where the foot's two rows share a line, Up and Down only scroll the words above. Stacked, they move between the
    // rows first, and scroll past either end.
    private fun stepInfo(direction: Int) {
        val toLimit = direction < 0
        if (infoLevel != InfoLevel.Summary || !limitRow.stacked || toLimit == limitRow.onRow) return scrollInfo(direction)
        focusFootRow(toLimit)
    }

    private fun stepAcrossInfo(toLimit: Boolean) {
        if (infoLevel != InfoLevel.Summary || limitRow.stacked) return
        focusFootRow(toLimit)
    }

    private fun focusFootRow(onLimit: Boolean) {
        limitRow.onRow = onLimit
        focusInfo()
    }

    private fun pressInLimitMenu(key: Key): Boolean {
        when (key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> chooseLimit(LIMIT_CHOICES[limitRow.focused])
            Key.DirectionUp -> limitRow.focus(limitRow.focused - 1)
            Key.DirectionDown -> limitRow.focus(limitRow.focused + 1)
            Key.DirectionLeft, Key.DirectionRight -> Unit
            else -> return false
        }
        return true
    }

    // The menu takes focus itself once drawn, on the limit in use.
    fun openLimitMenu() {
        limitRow.onRow = true
        limitRow.focus(LIMIT_CHOICES.indexOf(limitInUse()))
        infoLevel = InfoLevel.Limit
    }

    fun limitInUse(): PictureLimit? {
        val picked = limitRow.picked ?: return pictureLimit()
        return picked.limit
    }

    fun chooseLimit(limit: PictureLimit?) {
        infoLevel = InfoLevel.Summary
        val choice = limitRow.pick(limit, startsAgain = limit != serverPlayback?.playback?.limit)
        // Taken while the menu is still drawn, so no frame is drawn without a ring.
        focusInfo()
        limitRow.save(choice)
    }

    private fun scrollInfo(direction: Int) {
        val scroll = if (infoLevel == InfoLevel.Technical) infoTechnicalScroll else infoScroll
        scroll.by((direction * infoScrollStep).toInt())
    }

    // The remote's own Info key: How it plays in one press, unless the film can't play. Pressed again it stays.
    private fun pressInfoKey(): Boolean {
        if (failed) return false
        if (shown != Shown.Info) openInfo()
        return true
    }

    fun openInfo() {
        dropSeek()
        infoLevel = InfoLevel.Summary
        limitRow.onRow = true
        infoScroll.toTop()
        shown = Shown.Info
        focusInfo()
    }

    fun openTechnicalDetails() {
        limitRow.onRow = false
        infoLevel = InfoLevel.Technical
        infoTechnicalScroll.toTop()
        focusInfo()
    }

    private fun backInInfo() {
        if (infoLevel != InfoLevel.Summary) {
            infoLevel = InfoLevel.Summary
            focusInfo()
            return
        }
        closeInfo()
    }

    private fun closeInfo() {
        infoLevel = InfoLevel.Summary
        showBand(BandControl.Info)
    }

    fun focusInfo() {
        when (infoLevel) {
            InfoLevel.Technical -> infoTechnicalRequester.requestFocus()
            InfoLevel.Limit -> limitRow.focus(limitRow.focused)
            InfoLevel.Summary -> if (limitRow.onRow) limitRow.row.requestFocus() else infoDetailsRequester.requestFocus()
        }
    }

    // Up and Down stay in the column; Right reaches Audio and Left returns, each on its track in use; Select applies
    // the row at once, and the panel stays open.
    // One message across both columns has one Try again, so Left and Right have nowhere to go.
    private fun pressInTracks(key: Key): Boolean {
        val rows = rows(column)
        val oneColumn = tracksUnloaded == UnloadedTracks.Both
        when (key) {
            Key.DirectionUp -> focusRow(column, (row - 1).coerceAtLeast(0))
            Key.DirectionDown -> focusRow(column, (row + 1).coerceAtMost(rows.lastIndex))
            Key.DirectionRight -> if (column == TrackColumn.Subtitles && !oneColumn) openColumn(TrackColumn.Audio)
            Key.DirectionLeft -> if (column == TrackColumn.Audio && !oneColumn) openColumn(TrackColumn.Subtitles)
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> rows.getOrNull(row)?.let(::choose)
            else -> return false
        }
        return true
    }

    // Applies at once; the panel stays open.
    fun choose(choice: TrackRow) {
        if (choice == TrackRow.TryAgain) {
            tracksTries++
            return
        }
        val open = player ?: return
        when (choice) {
            is TrackRow.SubtitlesOff -> subtitlesOff(open)
            is TrackRow.Subtitles -> pickPlayersSubtitles(open, choice.track.id)
            is TrackRow.Audio -> pickPlayersAudio(open, choice.track.id)
            is TrackRow.ServerAudio -> pickAudio(open, choice)
            is TrackRow.ServerSubtitles -> pickSubtitles(open, choice)
            TrackRow.TryAgain -> Unit
        }
    }

    // One of the player's own rows, before the title's tracks come: they no longer switch it when they do.
    private fun pickPlayersSubtitles(open: VideoPlayer, id: String) {
        wantedSubtitles = null
        open.selectSubtitles(SubtitleChoice.Track(id))
    }

    // The same for sound, which the viewing keeps once the title's tracks say which one was picked.
    private fun pickPlayersAudio(open: VideoPlayer, id: String) {
        wantedAudio = null
        playersAudio = id
        open.selectAudio(id)
    }

    // The one picked couldn't play, and the player went back: the one that plays now stands in its place, for whatever
    // player is open when the title's tracks come.
    private fun leavePlayersAudio(heard: PlayerState) {
        if (playersAudio == null || !heard.trackSwitchFailed || heard.switchingTrack) return
        val playing = heard.audioTracks.firstOrNull { it.selected }?.id ?: return
        // The player says it went back before its tracks say which plays.
        if (playing != heard.failedAudioId) playersAudio = playing
    }

    // The title's tracks have come: the player's track picked before them is the server's from now on, so that a new
    // player switches to it and a later Play asks for it. One they can't be matched to plays on, and isn't kept. Where
    // the one picked couldn't play, it is left as one picked after they came is, and nothing asks for it again.
    private fun keepPlayersAudio(heard: PlayerState) {
        val id = playersAudio ?: return
        val audio = serverAudio ?: return
        val tracks = playerTracks(audio)
        if (tracks.isEmpty()) return
        playersAudio = null
        val picked = audio.trackOf(id, tracks)?.id ?: return
        val failed = heard.failedAudioId?.let { audio.trackOf(it, tracks) }
        if (failed != null && failed.id != picked) return wentBack(audio, failed, picked)
        if (failed == null && audio.selectedInFile(tracks) != picked) wantedAudio = picked
        pickedAudio = picked
        onKeepAudio(picked)
    }

    // Off at once, with no new Play.
    private fun subtitlesOff(open: VideoPlayer) {
        open.selectSubtitles(SubtitleChoice.Off)
        pickedSubtitles = null
        wantedSubtitles = null
        onSubtitlesOff()
    }

    // A track in the file playing, the player switches to itself; any other plays in a new playback. A track that can't
    // be chosen, the one showing and one already on its way ask for nothing.
    private fun pickSubtitles(open: VideoPlayer, choice: TrackRow.ServerSubtitles) {
        val subtitles = serverSubtitles ?: return
        val trackId = choice.track.id
        if (!choice.choosable || choice.inUse || subtitles.pendingId == trackId) return
        val inFile = subtitles.playerTrack(trackId, state.subtitleTracks) ?: return onPickSubtitles(trackId)
        open.selectSubtitles(SubtitleChoice.Track(inFile.id))
        pickedSubtitles = trackId
        onKeepSubtitles(trackId)
    }

    private fun selectWantedSubtitles(heard: PlayerState) {
        val wanted = wantedSubtitles?.let { serverSubtitles?.playerTrack(it, heard.subtitleTracks) } ?: return
        wantedSubtitles = null
        player?.selectSubtitles(SubtitleChoice.Track(wanted.id))
    }

    // A track in the file playing, the player switches to itself; any other plays in a new playback. A track that can't
    // be chosen says so under its row.
    private fun pickAudio(open: VideoPlayer, choice: TrackRow.ServerAudio) {
        if (choice.inUse || !choice.choosable) return
        val trackId = choice.track.id
        val audio = serverAudio ?: return
        if (!audio.inFile(trackId)) return onPickAudio(trackId)
        // A new Play would send the same file: where the player's own track isn't known for sure, nothing switches.
        val inFile = audio.playerTrack(trackId, state.audioTracks) ?: return
        open.selectAudio(inFile.id)
        pickedAudio = trackId
        onKeepAudio(trackId)
    }

    // The player went back from a track switched to in the file, so the pick goes to the track that plays now: Try
    // again, or any later Play, never asks for the one it left. The player says it went back before its tracks say
    // which plays, so the pick waits for them.
    private fun pickLeft(heard: PlayerState) {
        if (!heard.trackSwitchFailed || heard.switchingTrack) return
        val left = pickedAudio ?: return
        val audio = serverAudio ?: return
        val tracks = playerTracks(audio)
        if (!audio.inFile(left) || tracks.none { it.selected }) return
        val playing = audio.selectedInFile(tracks)
        if (playing == left) return
        val failed = heard.failedAudioId?.let { audio.trackOf(it, tracks) }
        // A pick made over another can leave the failed track still showing as playing until the tracks say it went back.
        if (failed?.id == playing) return
        wentBack(audio, failed, playing)
    }

    private fun wentBack(audio: ServerAudio, failed: Track?, playing: String?) {
        pickedAudio = playing
        fellBack = audioFallback(audio, failed, playing)
        onAudioLeft(failed?.id, playing)
    }

    private fun selectWantedAudio(heard: PlayerState) {
        val wanted = wantedAudio?.let { serverAudio?.playerTrack(it, heard.audioTracks) } ?: return
        wantedAudio = null
        player?.selectAudio(wanted.id)
    }

    // The time of a notice that has been replaced since does not take the one that replaced it away.
    fun endFellBack(ended: FellBack) {
        if (fellBack === ended) fellBack = null
    }

    fun focusedRow(of: TrackColumn, index: Int) {
        column = of
        row = index
    }

    private fun openTracks() {
        shown = Shown.Tracks
        openColumn(TrackColumn.Subtitles)
    }

    private fun openColumn(of: TrackColumn) {
        val rows = rows(of)
        if (rows.isEmpty()) return
        focusRow(of, rows.indexOfFirst { it.inUse }.coerceAtLeast(0))
    }

    private fun focusRow(of: TrackColumn, index: Int) {
        val target = rows(of).getOrNull(index) ?: return
        column = of
        row = index
        rowRequester(target).requestFocus()
    }

    private fun closeTracks() {
        showBand(BandControl.Tracks)
    }

    // A film still opening is meant to play: Select pauses it.
    private fun togglePlay() {
        if (waitsOnViewer) {
            play()
            return
        }
        pause()
    }

    // Pausing shows the band on the timeline, wherever it was asked for.
    private fun pause() {
        holding = false
        frameHeld = false
        if (player != null) {
            ask(play = false)
            onMoved(true)
        }
        showPaused()
    }

    // The player paused itself, as when a sound system is switched off: the viewer sees it as after their own pause.
    // Its pause outranks a play just asked for.
    private fun pausedForSound() {
        asked = null
        frameHeld = false
        onMoved(true)
        showPaused()
    }

    private fun showPaused() {
        if (shown == Shown.Nothing || shown == Shown.Timeline) showBand(BandControl.Timeline)
    }

    // Playing or paused, the state is kept. With nothing on screen the band shows only the timeline.
    private fun skip(by: Long) {
        val open = player ?: return
        val end = state.durationMs ?: return
        jump(open, (open.positionMs() + by).coerceIn(0, end))
        positionMs = open.positionMs()
        onMoved(paused)
        if (shown == Shown.Nothing) shown = Shown.Timeline
    }

    private fun moveSeek(by: Long) {
        val end = state.durationMs ?: return
        val from = seekingTo ?: player?.positionMs() ?: positionMs
        seekingTo = (from + by).coerceIn(0, end)
    }

    // Held, the band shows on the timeline, and a playing film holds its frame until the release.
    private fun holdOnTimeline() {
        if (shown != Shown.Band || spot != BandControl.Timeline) showBand(BandControl.Timeline)
        if (frameHeld || paused) return
        val open = player ?: return
        frameHeld = true
        open.pause()
    }

    // Before the release, as by Back or Octave leaving the front: the marker returns to the playing place, nothing
    // seeks, and a frame held for it plays on. The key's repeats and release then move nothing.
    fun dropSeek() {
        seekingTo = null
        hold.end()
        letFrameGo()
    }

    private fun letFrameGo() {
        if (!frameHeld) return
        frameHeld = false
        ask(play = true)
    }

    private fun selectOnTimeline() {
        if (seekingTo == null && !waitsOnViewer) return pause()
        playFromTimeline()
    }

    private fun playFromTimeline() {
        val open = player ?: return
        seekingTo?.let { place ->
            jump(open, place)
            positionMs = place
        }
        seekingTo = null
        hold.end()
        frameHeld = false
        askToPlay()
        onMoved(paused)
    }

    fun showBand(control: BandControl) {
        shown = Shown.Band
        focus(control)
    }

    private fun focus(control: BandControl) {
        if (control != BandControl.Timeline) dropSeek()
        spot = control
        requesters.getValue(control).requestFocus()
    }

    fun hide() {
        shown = Shown.Nothing
        dropSeek()
        picture.requestFocus()
    }
}

// The TV shows the picture sent in HDR, of any format: by the player's word, never the film's listing.
private val PlayerState.showsHdr: Boolean get() = picture?.range.let { it != null && it != DynamicRange.SDR }

// The TV is known to need no switch: the picture is in SDR, or the film is ready with none shown in HDR.
private val PlayerState.leavesTvAsItIs: Boolean
    get() = picture?.range == DynamicRange.SDR || (phase == PlayerPhase.READY && !showsHdr)
