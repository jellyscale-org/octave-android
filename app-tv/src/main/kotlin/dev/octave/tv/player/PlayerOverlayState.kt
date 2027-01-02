package dev.octave.tv.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.octave.player.DynamicRange
import dev.octave.player.PlayerPhase
import dev.octave.player.PlayerState
import dev.octave.player.VideoPlayer

// Overlay visibility, band focus, play/pause request tracking, and the opening/HDR black-start gate.
internal class PlayerOverlayState {
    private var showing by mutableStateOf(Shown.Nothing)

    // A film opens with nothing over it: the O's opening is its start. Whatever puts the bar away, a panel included, ends
    // "Resumed at" with it.
    var shown: Shown
        get() = showing
        set(value) {
            if (value != showing && value != Shown.Timeline && value != Shown.Band) resumedAt = null
            showing = value
        }

    // The control focused in the band.
    var spot by mutableStateOf(BandControl.PlayPause)

    // "Resumed at" on the band after a start partway through, until the band hides.
    var resumedAt by mutableStateOf<Long?>(null)

    // The film hasn't opened yet, so where it is taken to is where it starts.
    var starting = false
        private set

    // Counts presses, so the band's five seconds start again at each.
    var presses by mutableIntStateOf(0)

    // Play (true) or pause (false), as this screen last asked the player, until its state says so: the player acts at
    // once, and says so a moment later.
    var asked by mutableStateOf<Boolean?>(null)

    // The player opened to wait paused, as one brought back after Octave was put away: it waits on the viewer until
    // they play it.
    var pausedStart = false
        private set

    // The film is still opening through the O, which covers it: it stays paused on its first frame until `filmOpened`,
    // whatever is pressed, and says so.
    private var covered = false

    // It plays once it has opened, unless the viewer has paused it meanwhile.
    var holding by mutableStateOf(false)

    // It is held only in case it turns the TV to HDR, and plays as soon as it is known not to.
    private var playsUnlessTvSwitches = false

    // The player whose first frame, held for the opening, turns the TV to HDR. Kept however the TV answers for its screen
    // while it switches.
    //
    // shortcut: Android does not report whether the TV is already in HDR, so a film that starts with it there waits
    // without need; open at once when something reliable does.
    var switchesTv by mutableStateOf<VideoPlayer?>(null)
        private set

    // Paused, as the player was last asked, or as it says: the one answer the bar and the reports both read. A frame
    // held for a seek is not a pause.
    fun isPaused(frameHeld: Boolean, playWhenReady: Boolean): Boolean = !frameHeld && !(asked ?: playWhenReady)

    // Paused until the viewer plays it, as a film that plays by itself once it has opened is not.
    fun waitsOnViewer(frameHeld: Boolean, playWhenReady: Boolean): Boolean =
        isPaused(frameHeld, playWhenReady) && !holding

    fun onPlayWhenReady(playWhenReady: Boolean) {
        if (asked == playWhenReady) asked = null
    }

    fun onHdrFirstFrame(player: VideoPlayer?) {
        if (!covered) return
        switchesTv = player
        playsUnlessTvSwitches = false
    }

    fun onLeavesTvAsItIs(holdHeld: Boolean, onHoldFrame: () -> Unit, player: VideoPlayer?) {
        if (playsUnlessTvSwitches) letFilmGo(holdHeld, onHoldFrame, player)
    }

    fun onOpened(opened: VideoPlayer, state: PlayerState, returning: Boolean, holds: Holds) {
        asked = null
        pausedStart = returning
        switchesTv = null
        playsUnlessTvSwitches = !returning && holds == Holds.WhenTheTvSwitches && state.screenShowsHdr
        covered = playsUnlessTvSwitches || (!returning && holds == Holds.Always)
        holding = covered
        if (covered) ask(opened, play = false)
    }

    fun startsAt(placeMs: Long) {
        resumedAt = placeMs.takeIf { it >= 1_000 }
        starting = true
    }

    fun filmOpened(holdHeld: Boolean, onHoldFrame: () -> Unit, player: VideoPlayer?) {
        starting = false
        if (resumedAt != null && shown == Shown.Nothing) shown = Shown.Timeline
        letFilmGo(holdHeld, onHoldFrame, player)
    }

    fun onJump(place: Long) {
        if (starting && place < 1_000) resumedAt = null
    }

    fun letFilmGo(holdHeld: Boolean, onHoldFrame: () -> Unit, player: VideoPlayer?) {
        covered = false
        playsUnlessTvSwitches = false
        if (!holding) return
        holding = false
        if (holdHeld) {
            onHoldFrame()
            return
        }
        ask(player, play = true)
    }

    // Plays at once, or, with the O still over the film, once it has opened.
    fun askToPlay(player: VideoPlayer?) {
        if (covered) {
            holding = true
            return
        }
        ask(player, play = true)
    }

    // Asked first, so that a player that says so at once is heard as agreeing.
    fun ask(player: VideoPlayer?, play: Boolean) {
        val open = player ?: return
        asked = play
        // Played, a start brought back paused no longer waits on the viewer.
        if (play) pausedStart = false
        if (play) open.play() else open.pause()
    }

    fun onTryAgain() {
        shown = Shown.Nothing
        asked = null
        pausedStart = false
    }
}

// The TV shows the picture sent in HDR, of any format: by the player's word, never the film's listing.
internal val PlayerState.showsHdr: Boolean get() = picture?.range.let { it != null && it != DynamicRange.SDR }

// The TV is known to need no switch: the picture is in SDR, or the film is ready with none shown in HDR.
internal val PlayerState.leavesTvAsItIs: Boolean
    get() = picture?.range == DynamicRange.SDR || (phase == PlayerPhase.READY && !showsHdr)
