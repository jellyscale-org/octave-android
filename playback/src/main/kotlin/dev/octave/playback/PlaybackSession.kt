package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.contract.How
import dev.octave.contract.Playback
import dev.octave.session.ServerAddress

/** How long a stall check waits for the server to answer before treating the connection as lost. */
const val DELIVERY_CHECK_LIMIT_MS = 2_000L

/**
 * One viewing from Play to stop: Play, reports while it plays and while paused, Play again from the viewer's place
 * after the server ends it, and its end when the viewer leaves. The media link reaches only [onState]'s
 * [PlaybackState.Playing], for the player.
 *
 * Every call blocks on the server, so call each from a background thread; they run one at a time. [onState] runs on
 * the calling thread. Call [tick] about once a second while the app is in front, with where the player is. A call that
 * waits on the server while a film plays keeps that playback reported, as [callWait] lets it, from where [sample]
 * says the player is.
 *
 * [device] states what this device plays; it is asked afresh for each Play. [languages] go with every Play as hints,
 * for the tracks the viewer hasn't picked. [limit] is the viewer's picture limit, asked afresh for each Play.
 *
 * [onAnswered] hears how each Play's answer sends the film, on the calling thread and at once: [PlaybackState.Playing]
 * may wait for the title's tracks, or for another Play.
 */
class PlaybackSession(
    calls: PlaybackCalls,
    server: ServerAddress,
    clock: Clock,
    private val target: PlaybackTarget,
    device: () -> DeviceStatement,
    private val onState: (PlaybackState) -> Unit,
    languages: ViewerLanguages? = null,
    limit: () -> PictureLimit? = { null },
    callWait: CallWait = CallBeside(),
    onAnswered: (How) -> Unit = {},
) {
    private val directCalls = calls
    private val lock = Any()
    private val lifecycle = SessionLifecycle()
    private val tracks = TrackSelectionState(languages, server, target.subtitleTrackId, target.subtitlesOff)
    private val limits = LimitAndVersionState(target.versionId, target.limitOff, limit)
    private val reportClock = ReportClock(clock, server, target.startMs)
    private val reporter: PlaybackReporter = PlaybackReporter(
        directCalls = calls,
        callWait = callWait,
        lifecycle = lifecycle,
        tracks = tracks,
        limits = limits,
        reportClock = reportClock,
        onDropWaiting = { starter.dropWaiting() },
        onRestart = { paused -> starter.restart(paused) },
        tell = ::tell,
        show = ::show,
    )
    private val requester = PlayRequester(reporter.calls, target, device, lifecycle, tracks, limits, onAnswered)
    private val starter: PlaybackStarter = PlaybackStarter(
        calls = reporter.calls,
        server = server,
        lifecycle = lifecycle,
        tracks = tracks,
        limits = limits,
        reportClock = reportClock,
        requester = requester,
        onHearEndsSoon = reporter::hearEndsSoon,
        onHoldsForText = { answer, shown, onlySubtitles -> switcher.holdsForText(answer, shown, onlySubtitles) },
        tell = ::tell,
        show = ::show,
    )
    private val switcher: PlaybackSwitcher = PlaybackSwitcher(
        calls = reporter.calls,
        server = server,
        lifecycle = lifecycle,
        tracks = tracks,
        limits = limits,
        reportClock = reportClock,
        requester = requester,
        onDropWaiting = starter::dropWaiting,
        onBegin = starter::begin,
        onPlay = starter::play,
        onAnswered = starter::answered,
        onRestart = starter::restart,
        onRefused = reporter::refused,
        tell = ::tell,
    )

    /** Asks Play once. */
    fun start() {
        synchronized(lock) {
            if (lifecycle.stopped || lifecycle.begun) return
            lifecycle.begun = true
            tracks.hints.load()
            starter.begin(target.startMs, paused = false)
        }
    }

    /** Reports when one is due. A sample from a replaced playback is dropped: it is on that playback's clock. */
    fun tick(point: PlayerPoint) {
        synchronized(lock) {
            val playback = lifecycle.current ?: return
            if (reportClock.fromElsewhere(playback, point.link)) return
            reportClock.note(playback, point)
            if (lifecycle.endedMeanwhile == null && !reportClock.isReportDue(playback)) return
            reporter.report(playback, point.paused)
        }
    }

    /**
     * Where the player is, for reports made while another call waits on the server. It takes no lock, so it is heard at
     * once from any thread. Only a sample that names its link moves the place.
     */
    fun sample(point: PlayerPoint) {
        reportClock.sample(point)
    }

    /** Reports now: the viewer paused, played or moved. A sample from a replaced playback is dropped. */
    fun changed(point: PlayerPoint) {
        synchronized(lock) {
            val playback = lifecycle.current ?: return
            if (reportClock.fromElsewhere(playback, point.link)) return
            reportClock.note(playback, point)
            reporter.report(playback, point.paused)
        }
    }

    /**
     * The app is put away, or the TV is off: until [comeBack], a playback the server ends is not played again. Reports
     * go on until one hears of the end. It takes no lock that blocks on server calls, so it is heard at once from any
     * thread.
     */
    fun putAway() {
        lifecycle.putAway()
    }

    /**
     * The viewer is back: the next report hears of an end again, and Play is asked once. It takes no lock that blocks
     * on server calls, so it is heard ahead of a report still on the wire.
     */
    fun comeBack() {
        lifecycle.comeBack()
    }

    /** The viewer's Try again: it starts afresh. */
    fun retry(paused: Boolean) {
        synchronized(lock) {
            // Before Play is asked there is nothing to try again, and start would ask it a second time.
            if (lifecycle.stopped || !lifecycle.begun) return
            lifecycle.halted = false
            lifecycle.quickRestarts = 0
            // Tracks belong to a version, so the pick goes with it.
            if (lifecycle.outOfDate) {
                limits.resetForOutOfDate()
                tracks.resetForOutOfDate()
            }
            tracks.hints.load()
            starter.restart(paused)
        }
    }

    /** The viewer asked to play what the limit can't: the next Play, asked by [retry], and those after it send none. */
    fun playWithoutLimit() {
        synchronized(lock) { limits.limitOff = true }
    }

    /**
     * The viewer chose another picture limit: the film plays again under it from where they are, with the picks kept.
     * A [halt] before it ends whatever a Play still being asked brings, so the last choice is the one that plays.
     */
    fun relimit(point: PlayerPoint) {
        synchronized(lock) {
            if (lifecycle.stopped || !lifecycle.begun) return
            val playback = lifecycle.current
            if (playback != null && !reportClock.fromElsewhere(playback, point.link)) {
                reportClock.note(playback, point)
            }
            limits.limitOff = false
            lifecycle.halted = false
            starter.restart(point.paused)
        }
    }

    /**
     * The viewer picked the audio track [trackId]: it plays from where the viewer is, in a playback of its own. The
     * one playing goes on until the server answers, and plays on if the server can't send the track now, which
     * [PlaybackState.AudioRefused] says. A sound the file playing already holds is asked for as a stream, and the file
     * also plays on where that stream is refused, other than to sign in, or gets no answer the app can use. Where the
     * account is at its limit of live playbacks, the one playing ends first and the pick is asked again, as
     * [PlaybackState.Restarting] says; if that is refused too, the film has ended and [PlaybackState.Refused] says why,
     * with the pick kept for [retry].
     */
    fun chooseAudio(trackId: String, point: PlayerPoint) {
        synchronized(lock) { switcher.chooseAudio(trackId, point) }
    }

    /**
     * The audio track [trackId] plays inside the file playing, as the viewer switched to it, or went back to when the
     * one switched to couldn't play: later Plays of this viewing ask for it. None leaves the choice to the server.
     */
    fun keepAudio(trackId: String?) {
        synchronized(lock) {
            tracks.pick = trackId
            tracks.soundUnknownIn = lifecycle.current?.id.takeIf { trackId == null }
            tracks.hints.leaveAudio()
            lifecycle.current?.let { tracks.tellSigns(it, lifecycle.waiting, ::tell) }
        }
    }

    /** The title's tracks have come, perhaps after the film began: signs that need no new Play show now. */
    fun tracksCame() {
        synchronized(lock) {
            val playback = lifecycle.current ?: return
            tracks.signs.hear(playback)
            tracks.tellSigns(playback, lifecycle.waiting, ::tell)
        }
    }

    /** The signs [trackId] didn't load: the film goes on without them, which is not the viewer's Off. */
    fun leaveOutSigns(trackId: String) {
        synchronized(lock) {
            tracks.signs.leaveOut(trackId)
            if (tracks.signsShown == trackId) tracks.signsShown = null
        }
    }

    /**
     * The viewer picked the subtitle track [trackId]: a new Play asks for it, with the audio pick in force, from where
     * the viewer is. The one playing goes on, and reports, until the app takes the new playback with [takeOver], as
     * [PlaybackState.SubtitlesReady] asks. Any answer that doesn't play the pick, a refusal for any reason included, leaves the one playing as it is and drops the pick, as
     * [PlaybackState.SubtitlesRefused] says. The exception is an account at its limit of live playbacks: the one
     * playing ends first and the pick is asked again, as [PlaybackState.Restarting] says, and a second refusal ends
     * the film, as [PlaybackState.Refused] says.
     */
    fun chooseSubtitles(trackId: String, point: PlayerPoint) {
        synchronized(lock) { switcher.chooseSubtitles(trackId, point) }
    }

    /**
     * The app takes the playback whose media link is [link]: it replaces the one playing, which
     * ends, and starts where [point] says the viewer is now. One that another choice, a restart or leaving has
     * overtaken is not taken; it has been ended already.
     */
    fun takeOver(link: String, point: PlayerPoint) {
        synchronized(lock) { switcher.takeOver(link, point) }
    }

    /**
     * The viewer turned subtitles off: no later Play of this viewing asks for any, and a subtitle pick on its way is
     * dropped. Any other playback on its way still takes over, with no subtitle.
     */
    fun clearSubtitles() {
        synchronized(lock) {
            if (lifecycle.waiting?.onlySubtitles == true) starter.dropWaiting()
            tracks.dropSubtitles()
        }
    }

    /**
     * The viewer switched to the subtitle track [trackId] the playback playing already has, in its file or as timed
     * pictures: later Plays of this viewing ask for it.
     */
    fun keepSubtitles(trackId: String) {
        synchronized(lock) {
            if (lifecycle.waiting?.onlySubtitles == true) starter.dropWaiting()
            tracks.pickSubtitles(trackId)
        }
    }

    /**
     * The player stopped with an error: the server says whether the playback lives, and it plays again if it ended.
     * [onPicture] says the player's decoder failed on the picture; the server's word that the playback lives makes it
     * [PlaybackState.PictureFailed], which names what to hold against this device, and any other answer leaves it
     * [PlaybackState.Failed].
     */
    fun playerFailed(point: PlayerPoint, onPicture: Boolean = false) {
        synchronized(lock) {
            val playback = lifecycle.current ?: return
            if (reportClock.fromElsewhere(playback, point.link)) return
            reportClock.note(playback, point)
            starter.dropWaiting()
            val answer = reportClock.send(reporter.calls, playback, paused = true)
            interrupting(answer)?.let { return reporter.refused(it, point.paused) }
            lifecycle.current = null
            lifecycle.clearEndedAway()
            reporter.calls.delete(endPath(playback.id))
            show(failedAs(playback, live = answer is ReportAnswer.Live, onPicture))
        }
    }

    /**
     * Checks whether the server still answers for the current playback by reading its delivery, given up after
     * [limitMs] at most. Takes no lock that blocks on server calls, so an in-flight report never delays the answer.
     * Call before [stopHere] ends the playback.
     */
    fun checkDelivery(limitMs: Long = DELIVERY_CHECK_LIMIT_MS): Boolean {
        val playback = lifecycle.current ?: return false
        return deliveryOf(directCalls.get(deliveryPath(playback.id), limitMs)) != null
    }

    /**
     * The player gave up waiting for the film: from now on nothing plays again until [retry], so a Play still being
     * asked ends whatever its answer brings. It takes no lock, so it is heard at once from any thread; [stopHere] then
     * says where the viewer was and ends the playback.
     */
    fun halt() {
        lifecycle.halted = true
    }

    /**
     * The film stopped where the viewer was, waiting past its bound: the last report says where, paused, and the
     * playback ends. [retry] plays again from there. A sample from a replaced playback is dropped.
     */
    fun stopHere(point: PlayerPoint) {
        synchronized(lock) {
            lifecycle.playing = false
            starter.dropWaiting()
            val playback = lifecycle.current ?: return
            lifecycle.current = null
            lifecycle.clearEndedAway()
            if (!reportClock.fromElsewhere(playback, point.link)) reportClock.note(playback, point)
            reportClock.send(reporter.calls, playback, paused = true)
            reporter.calls.delete(endPath(playback.id))
        }
    }

    /**
     * The viewer is leaving: from now on nothing plays again, so an answer to a report already on its way can't start
     * a playback no one will watch, and the server keeps the last place it took. It takes no lock, so it is heard at
     * once from any thread; [stop] then says where the viewer was and ends the playback.
     */
    fun leave() {
        lifecycle.stopped = true
    }

    /**
     * The viewer left: the last report says where they were, then the playback ends. Nothing is said after.
     * [fromLink] binds the sample to its playback: a sample from a replaced playback is not used, and the
     * last report says where this session knows the viewer is.
     */
    fun stop(playerPositionMs: Long?, fromLink: String? = null) {
        lifecycle.stopped = true
        synchronized(lock) {
            starter.dropWaiting()
            val playback = lifecycle.current ?: return
            lifecycle.current = null
            lifecycle.clearEndedAway()
            if (!reportClock.fromElsewhere(playback, fromLink)) {
                reportClock.note(playback, PlayerPoint(playerPositionMs, paused = true))
            }
            reportClock.send(reporter.calls, playback, paused = true)
            reporter.calls.delete(endPath(playback.id))
        }
    }

    private fun tell(state: PlaybackState) {
        if (!lifecycle.isStopping) onState(state)
    }

    private fun show(state: PlaybackState) {
        if (lifecycle.isStopping) return
        lifecycle.playing = state is PlaybackState.Playing
        lifecycle.outOfDate = state is PlaybackState.Refused && state.action == Action.RELOAD
        onState(state)
    }
}

private fun failedAs(playback: Playback, live: Boolean, onPicture: Boolean): PlaybackState {
    if (!live || !onPicture) return PlaybackState.Failed
    return PlaybackState.PictureFailed(
        playback.versionId,
        playback.how.picture.sent,
        playback.how.picture.transform,
    )
}
