package dev.octave.playback

import dev.octave.contract.Playback
import dev.octave.contract.WISH_SHOWN
import dev.octave.session.ServerAddress

// Starts, restarts, and activates playbacks, and cleans up pending replacements.
internal class PlaybackStarter(
    private val calls: PlaybackCalls,
    private val server: ServerAddress,
    private val lifecycle: SessionLifecycle,
    private val tracks: TrackSelectionState,
    private val limits: LimitAndVersionState,
    private val reportClock: ReportClock,
    private val requester: PlayRequester,
    private val onHearEndsSoon: (Boolean) -> Unit,
    private val onHoldsForText: (StartAnswer, Playback, Boolean) -> Boolean,
    private val tell: (PlaybackState) -> Unit,
    private val show: (PlaybackState) -> Unit,
) {
    // `shown`: the playback the server ended, whose player still shows the film while Play is asked again.
    fun begin(
        fromMs: Long?,
        paused: Boolean,
        shown: Playback? = null,
        retriedWithoutPicks: Boolean = false,
        retriedWithoutHints: Boolean = false,
    ) {
        if (lifecycle.isStopping) return
        val askedAudio = tracks.pick
        val askedSubtitle = tracks.subtitlePick
        val answer = requester.ask(fromMs, askedAudio, askedSubtitle)
        if (lifecycle.isStopping) {
            if (answer is StartAnswer.Started) calls.delete(endPath(answer.playback.id))
            return
        }
        val askedAudioLanguage = tracks.asked.audioLanguage
        val askedSubtitleLanguage = tracks.asked.subtitleLanguage
        val hasPick = askedAudio != null || askedSubtitle != null
        val hasHint = askedAudioLanguage != null || askedSubtitleLanguage != null
        if (hasPick && !retriedWithoutPicks && trackRefused(answer)) {
            // The picks can't be sent now: the film plays again without them, and each picked track says so.
            tracks.pick = null
            tracks.streamOnly = false
            if (askedSubtitle != null) tracks.dropSubtitles()
            askedAudio?.let { tell(PlaybackState.AudioRefused(it)) }
            askedSubtitle?.let { tell(PlaybackState.SubtitlesRefused(it, unavailable = askedAudio == null && unavailable(answer))) }
            return begin(fromMs, paused, shown, retriedWithoutPicks = true, retriedWithoutHints = retriedWithoutHints)
        }
        if (!hasPick && hasHint && !retriedWithoutHints && trackRefused(answer)) {
            // Kept language choices never keep a film from playing: ask once more without them, saying nothing.
            if (askedAudioLanguage != null) tracks.hints.leaveAudio()
            if (askedSubtitleLanguage != null) tracks.hints.leaveSubtitles()
            return begin(fromMs, paused, shown, retriedWithoutPicks = retriedWithoutPicks, retriedWithoutHints = true)
        }
        dropPickLeftOut(answer)
        if (shown == null) return answered(answer, paused)
        if (onHoldsForText(answer, shown, false)) return
        // The film plays on while Play is asked, so the viewer may have paused or played since.
        answeredWhileShowing(answer, shown, fromMs)
    }

    // Asked for and answered with no subtitle: the pick is dropped, as a refused one is.
    private fun dropPickLeftOut(answer: StartAnswer) {
        val wanted = tracks.subtitlePick ?: return
        if (answer !is StartAnswer.Started || answer.playback.selectedSubtitleTrackId != null) return
        tracks.dropSubtitles()
        tell(PlaybackState.SubtitlesRefused(wanted, unavailable = false))
    }

    // `shown` played on while Play, asked from `askedMs`, was answered: the new one starts where the film has got to.
    fun answeredWhileShowing(answer: StartAnswer, shown: Playback, askedMs: Long?) {
        val paused = reportClock.heardPause(shown)
        answered(answer, paused, movedToMs = reportClock.positionMs.takeIf { it != askedMs })
    }

    private fun answered(answer: StartAnswer, paused: Boolean, movedToMs: Long? = null) {
        when (answer) {
            is StartAnswer.Started -> play(answer.playback, paused, movedToMs ?: answer.playback.startMs.toLong())
            is StartAnswer.Refused -> show(limits.refusalState(answer))
            StartAnswer.Failed -> show(PlaybackState.Failed)
        }
    }

    // `fromMs`: where it starts on the version's clock, its own start unless the film has moved on since it was asked.
    // `answeredAtMs`: when Play answered, from which its reports are due. `subtitleTrackId`: the subtitle it shows.
    fun play(
        playback: Playback,
        paused: Boolean,
        fromMs: Long = playback.startMs.toLong(),
        answeredAtMs: Long = reportClock.answeredPostAtMs,
        subtitleTrackId: String? = playback.selectedSubtitleTrackId,
    ) {
        // A delivery this release does not know is the server's to answer for, not this device's.
        if (playback.delivery != "file" && playback.delivery != "hls") {
            calls.delete(endPath(playback.id))
            return show(PlaybackState.UnknownDelivery)
        }
        val link = linkOf(playback, server)
        if (link == null) {
            calls.delete(endPath(playback.id))
            return show(PlaybackState.Failed)
        }
        lifecycle.current = playback
        lifecycle.clearEndedAway()
        reportClock.clearSample()
        lifecycle.endedMeanwhile = null
        onHearEndsSoon(false)
        val limitChose = limits.noteStarted(playback)
        reportClock.onStarted(fromMs, answeredAtMs)
        val picked = subtitleTrackId != null && subtitleTrackId == tracks.subtitlePick
        val suppressed = !picked && subtitleTrackId != null &&
            playback.subtitleWishes?.signs == WISH_SHOWN &&
            tracks.isLeftOut(subtitleTrackId)
        val shownSubtitleId = subtitleTrackId.takeUnless { suppressed }
        tracks.automaticSubtitleShown = shownSubtitleId.takeUnless { picked }
        val chosen = playback.chosen.takeUnless { limitChose }
        val started = startedPlayback(
            playback,
            link,
            server,
            tracks.asked,
            picked,
            tracks.drawsPictures,
            fromMs,
            shownSubtitleId,
            limits.lastLimit,
            chosen,
        )
        show(PlaybackState.Playing(started, paused))
        tracks.signsNotShown?.let(tell)
        tracks.signsNotShown = null
    }

    // A playback waiting to take over is no longer wanted: the server hears so at once.
    fun dropWaiting() {
        val dropped = lifecycle.waiting ?: return
        lifecycle.waiting = null
        // A subtitle pick not yet taken is not given up unless the server moved the film to another version.
        if (dropped.onlySubtitles && dropped.playback.versionId == limits.playedVersionId) {
            tracks.pickSubtitles(dropped.trackId)
        }
        calls.delete(endPath(dropped.playback.id))
    }

    // After any end, Play again from where the viewer was, saying nothing unless Play is refused.
    fun restart(paused: Boolean, showing: Playback? = lifecycle.current) {
        dropWaiting()
        val old = lifecycle.current
        lifecycle.current = null
        lifecycle.clearEndedAway()
        if (old != null) calls.delete(endPath(old.id))
        if (!lifecycle.playing) show(PlaybackState.Starting) else tell(PlaybackState.Restarting)
        begin(reportClock.positionMs, paused, shown = showing.takeIf { lifecycle.playing })
    }
}
