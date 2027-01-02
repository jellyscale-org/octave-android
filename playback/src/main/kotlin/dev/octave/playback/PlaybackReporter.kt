package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.Playback
import dev.octave.session.ServerAddress

// Manages reporting while playing or waiting on server calls, following delivery revisions, and handling refusals.
internal class PlaybackReporter(
    private val directCalls: PlaybackCalls,
    private val server: ServerAddress,
    private val callWait: CallWait,
    private val lifecycle: SessionLifecycle,
    private val tracks: TrackSelectionState,
    private val limits: LimitAndVersionState,
    private val reportClock: ReportClock,
    private val onDropWaiting: () -> Unit,
    private val onRestart: (paused: Boolean) -> Unit,
    private val tell: (PlaybackState) -> Unit,
    private val show: (PlaybackState) -> Unit,
) {
    // Every call but a report itself: while one is out and a film plays, that playback is reported beside it.
    val calls: PlaybackCalls = object : PlaybackCalls by directCalls {
        override fun post(path: String, body: String) =
            reporting { directCalls.post(path, body).also { reportClock.markPostAnswered() } }

        override fun get(path: String) = reporting { directCalls.get(path) }

        override fun delete(path: String) = reporting { directCalls.delete(path) }
    }

    private fun reporting(call: () -> ServerAnswer): ServerAnswer {
        if (lifecycle.current == null) return call()
        return callWait.await(call, ::reportWhileWaiting)
    }

    // An end the server says here starts no Play: one may already be out.
    private fun reportWhileWaiting() {
        val playback = lifecycle.current ?: return
        val paused = reportClock.heardPause(playback)
        if (lifecycle.stopped || lifecycle.endedMeanwhile != null) return
        if (!reportClock.isReportDue(playback)) return
        lifecycle.endedMeanwhile = heardFrom(reportClock.send(directCalls, playback, paused || lifecycle.halted))
    }

    fun report(playback: Playback, paused: Boolean) {
        if (lifecycle.isEndedAway(playback)) return
        // Nothing more is said of a playback that ended while the one replacing it waits to be taken.
        if (lifecycle.endedMeanwhile != null && lifecycle.waiting != null) return
        val refusal = lifecycle.endedMeanwhile ?: heardFrom(reportClock.send(directCalls, playback, paused))
            ?: return followDelivery(playback)
        lifecycle.endedMeanwhile = null
        refused(refusal, paused)
    }

    // What a report's answer changes, and the refusal in it that stops the film, if it holds one.
    private fun heardFrom(answer: ReportAnswer): ReportAnswer.Refused? {
        if (answer !is ReportAnswer.Live) return interrupting(answer)
        lifecycle.noteSteady(reportClock.nowMs(), reportClock.startedAtMs)
        hearEndsSoon(answer.endsSoon, alreadySaid = answer.endsSoon && lifecycle.reportWarned)
        lifecycle.reportWarned = answer.endsSoon
        return null
    }

    // A report told of a change to what the server delivers, as after it moved the film: that is read and held as the
    // playback's own, so later Plays name the version and the sound now playing. A failed read is made again after the
    // next report.
    private fun followDelivery(playback: Playback) {
        if (lifecycle.stopped || !reportClock.revisions.unread(playback.id)) return
        val delivery = deliveryOf(calls.get(deliveryPath(playback.id))) ?: return
        // Reports go on while it is read, and one of them may have heard that this playback ended.
        if (lifecycle.isStopping || lifecycle.endedMeanwhile != null) return
        reportClock.revisions.read(delivery.revision)
        val sameVersion = delivery.versionId == playback.versionId
        val viewerHolds = tracks.subtitlesOff || (tracks.subtitlePick != null && sameVersion)
        val next = playback.delivering(delivery, viewerHolds)
        val shownSubtitleId = when {
            tracks.subtitlesOff -> null
            tracks.subtitlePick != null && sameVersion -> playback.selectedSubtitleTrackId
            else -> delivery.selectedSubtitleTrackId?.takeUnless(tracks::isLeftOut)
        }
        val shownSubtitle = if (viewerHolds) {
            null
        } else {
            linkOf(playback, server)?.let { link ->
                deliverySubtitleOf(next, sameVersion, server, link, shownSubtitleId)
            }
        }
        lifecycle.current = next
        limits.onDeliveryChanged(playback.versionId, delivery.versionId)
        tracks.onDeliveryChanged(
            playback.versionId,
            delivery.versionId,
            playback.selectedAudioTrackId,
            delivery.selectedAudioTrackId,
            shownSubtitleId,
        )
        tell(
            PlaybackState.DeliveryChanged(
                delivery.versionId,
                delivery.how,
                delivery.selectedAudioTrackId,
                shownSubtitleId,
                if (viewerHolds) playback.subtitleWishes else delivery.subtitleWishes,
                shownSubtitle,
            ),
        )
    }

    // The warning is told when it begins or ends, not with every report.
    fun hearEndsSoon(coming: Boolean, alreadySaid: Boolean = false) {
        if (coming == lifecycle.endsSoon) return
        lifecycle.endsSoon = coming
        tell(PlaybackState.EndsSoon(coming, alreadySaid))
    }

    // A conversion that stopped or a file that changed mid-film is told to the viewer, who plays again from where it
    // did; any other end that asks to play again is tried silently first.
    fun refused(refusal: ReportAnswer.Refused, paused: Boolean) {
        val stopped = refusal.reason == conversionStopped
        val changed = refusal.reason == filmChanged
        if (refusal.action == Action.PLAY_AGAIN && !stopped && !changed && lifecycle.canRestartAfterRefusal()) {
            // Away, nothing plays again: the report made on the viewer's return hears of the end, and plays again then.
            if (lifecycle.markEndedIfAway(lifecycle.current)) return
            lifecycle.quickRestarts += 1
            return onRestart(paused)
        }
        onDropWaiting()
        lifecycle.current = null
        lifecycle.clearEndedAway()
        lifecycle.endsSoon = false
        if (stopped) return show(PlaybackState.ConversionStopped(reportClock.positionMs ?: 0L))
        if (changed) return show(PlaybackState.FilmChanged(reportClock.positionMs ?: 0L))
        show(PlaybackState.Refused(refusal.reason, refusal.action))
    }
}
