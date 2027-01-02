package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.KEPT_USED
import dev.octave.contract.Playback
import dev.octave.session.ServerAddress

// Handles audio/subtitle track switches, pending text-subtitle takeovers, and account-limit replacements.
internal class PlaybackSwitcher(
    private val calls: PlaybackCalls,
    private val server: ServerAddress,
    private val lifecycle: SessionLifecycle,
    private val tracks: TrackSelectionState,
    private val limits: LimitAndVersionState,
    private val reportClock: ReportClock,
    private val requester: PlayRequester,
    private val onDropWaiting: () -> Unit,
    private val onBegin: (fromMs: Long?, paused: Boolean, shown: Playback?) -> Unit,
    private val onPlay: (Playback, Boolean, Long, Long, String?) -> Unit,
    private val onAnswered: (answer: StartAnswer, shown: Playback, askedMs: Long?) -> Unit,
    private val onRestart: (paused: Boolean, showing: Playback?) -> Unit,
    private val onRefused: (ReportAnswer.Refused, Boolean) -> Unit,
    private val tell: (PlaybackState) -> Unit,
) {
    fun chooseAudio(trackId: String, point: PlayerPoint) {
        if (lifecycle.stopped) return
        val held = lifecycle.waiting
        if (lifecycle.current == null && held != null) {
            tracks.pick = trackId
            return restartHeld(held, point)
        }
        val playback = lifecycle.current ?: return
        // Picked before an earlier pick was answered, so sampled from the player that one's playback replaced.
        val replaced = reportClock.fromElsewhere(playback, point.link)
        if (replaced && playback.audio.none { it.trackId == trackId }) return refuseAudioPick(trackId)
        // The same pick again, already playing: asking it once more would only restart the picture.
        if (replaced && playback.selectedAudioTrackId == trackId) return
        if (!replaced) reportClock.note(playback, point)
        val loading = lifecycle.waiting?.takeIf { it.onlySubtitles }?.trackId
        onDropWaiting()
        val streamedBefore = tracks.streamOnly
        // The app asks for a sound the file playing already holds only where its player couldn't switch to it.
        val needsStream = playback.holdsInFile(trackId)
        tracks.streamOnly = streamedBefore || needsStream
        val askedMs = reportClock.positionMs
        val answer = requester.ask(askedMs, trackId, tracks.subtitlePick)
        if (lifecycle.isStopping) {
            // The next Play asks for the pick.
            tracks.pick = trackId
            return endOrphan(answer)
        }
        if (unavailable(answer) || (needsStream && againstTheStream(answer))) {
            tracks.streamOnly = streamedBefore
            refuseAudioPick(trackId)
            // Explicit non-recursive fallback: resume the subtitle pick that was waiting before audio failed.
            if (loading == null) return
            return chooseSubtitles(loading, PlayerPoint(null, reportClock.heardPause(playback), point.link))
        }
        if (atAccountLimit(answer)) {
            return replaceAtLimit(playback, point.paused, trackId, tracks.subtitlePick) {
                tracks.streamOnly = streamedBefore
                refuseAudioPick(trackId)
            }
        }
        // Any other answer replaces the playback; a refusal keeps the pick for Try again.
        tracks.pick = trackId
        if (holdsForText(answer, shown = playback, onlySubtitles = false)) return
        lifecycle.current = null
        lifecycle.clearEndedAway()
        onAnswered(answer, playback, askedMs)
        calls.delete(endPath(playback.id))
    }

    fun keepAudio(trackId: String?, point: PlayerPoint?) {
        if (lifecycle.stopped) return
        tracks.pick = trackId
        tracks.hints.leaveAudio()
        val playback = lifecycle.current ?: return
        if (lifecycle.waiting != null || tracks.subtitlePick != null || tracks.subtitlesOff) return
        // Kept subtitles, or a kept Off, stay as they are whatever the sound.
        if (playback.keptChoice?.subtitles == KEPT_USED) return
        if (trackId == null) return changeAutomaticSubtitle(null)
        val entry = tracks.audioDelivery(playback, trackId)
        val autoId = entry?.automaticSubtitleTrackId?.takeUnless(tracks::isLeftOut)
        if (autoId == null) return changeAutomaticSubtitle(null)
        if (entry.automaticSubtitleNeedsNewPlay == true && point != null) {
            if (autoId != tracks.automaticSubtitleShown) changeAutomaticSubtitle(null)
            return refreshForAutomaticSubtitle(playback, trackId, point)
        }
        changeAutomaticSubtitle(tracks.delivered(playback, autoId))
    }

    private fun changeAutomaticSubtitle(shows: PickedSubtitle?) {
        if (shows?.trackId == tracks.automaticSubtitleShown) return
        tracks.automaticSubtitleShown = shows?.trackId
        tell(PlaybackState.SignsChanged(shows))
    }

    private fun refreshForAutomaticSubtitle(playback: Playback, trackId: String, point: PlayerPoint) {
        if (!reportClock.fromElsewhere(playback, point.link)) reportClock.note(playback, point)
        onDropWaiting()
        val askedMs = reportClock.positionMs
        val answer = requester.ask(askedMs, trackId, subtitleTrackId = null)
        if (lifecycle.isStopping) return endOrphan(answer)
        if (againstTheStream(answer)) return
        if (atAccountLimit(answer)) {
            return replaceAtLimit(playback, point.paused, trackId, subtitleTrackId = null) {}
        }
        if (holdsForText(answer, shown = playback, onlySubtitles = false)) return
        lifecycle.current = null
        lifecycle.clearEndedAway()
        onAnswered(answer, playback, askedMs)
        calls.delete(endPath(playback.id))
    }

    fun chooseSubtitles(trackId: String, point: PlayerPoint) {
        if (lifecycle.stopped) return
        val held = lifecycle.waiting
        if (lifecycle.current == null && held != null) {
            tracks.pickSubtitles(trackId)
            return restartHeld(held, point)
        }
        val playback = lifecycle.current ?: return tracks.pickSubtitles(trackId)
        val replaced = reportClock.fromElsewhere(playback, point.link)
        if (replaced && playback.subtitles.none { it.trackId == trackId }) {
            tracks.dropSubtitles()
            return tell(PlaybackState.SubtitlesRefused(trackId, unavailable = true))
        }
        // Already playing: the pick is only kept.
        if (replaced && playback.selectedSubtitleTrackId == trackId) return tracks.pickSubtitles(trackId)
        if (!replaced) reportClock.note(playback, point)
        onDropWaiting()
        val answer = requester.ask(reportClock.positionMs, tracks.pick, trackId)
        if (lifecycle.isStopping) {
            tracks.pickSubtitles(trackId)
            return endOrphan(answer)
        }
        if (atAccountLimit(answer)) {
            return replaceAtLimit(playback, point.paused, tracks.pick, trackId) {
                tracks.dropSubtitles()
                tell(PlaybackState.SubtitlesRefused(trackId, unavailable = false))
            }
        }
        val started = (answer as? StartAnswer.Started)?.playback
        val link = started?.let { linkOf(it, server) }
        val picked = link?.let { pickedSubtitleOf(started, server, it) }
        if (picked?.trackId != trackId) {
            endOrphan(answer)
            tracks.dropSubtitles()
            return tell(PlaybackState.SubtitlesRefused(trackId, unavailable(answer)))
        }
        hold(started, link, trackId, shown = playback, onlySubtitles = true)
    }

    fun takeOver(link: String, point: PlayerPoint) {
        val next = lifecycle.waiting?.takeIf { it.link.url == link } ?: return
        val playback = lifecycle.current
        // A subtitle pick replaces the one playing, so it needs one; any other waits for no playback.
        if (lifecycle.isStopping || (next.onlySubtitles && playback == null)) return onDropWaiting()
        lifecycle.waiting = null
        if (!reportClock.fromElsewhere(next.shown, point.link)) reportClock.note(next.shown, point)
        lifecycle.current = null
        lifecycle.clearEndedAway()
        if (next.onlySubtitles) tracks.pickSubtitles(next.trackId)
        // Off since the Play was asked, or another track picked: it shows that where it can, not the track asked for.
        // A pick it can't show is left unnamed, for the app to ask for.
        val shows = (tracks.subtitlePick ?: next.trackId.takeUnless { tracks.subtitlesOff })
            ?.takeIf { pickedSubtitleOf(next.playback, server, next.link, it) != null }
        val fromMs = reportClock.positionMs ?: next.playback.startMs.toLong()
        onPlay(next.playback, point.paused, fromMs, next.answeredAtMs, shows)
        if (playback != null) calls.delete(endPath(playback.id))
    }

    // A playback whose subtitle is a text file answering while a player shows `shown` waits for takeOver.
    fun holdsForText(answer: StartAnswer, shown: Playback, onlySubtitles: Boolean): Boolean {
        val started = (answer as? StartAnswer.Started)?.playback ?: return false
        val link = linkOf(started, server) ?: return false
        val text = pickedSubtitleOf(started, server, link) as? PickedSubtitle.Text ?: return false
        if (tracks.asked.subtitleLanguage == null && text.trackId != tracks.asked.subtitleTrackId) return false
        hold(started, link, text.trackId, shown, onlySubtitles)
        return true
    }

    private fun hold(playback: Playback, link: MediaLink, trackId: String, shown: Playback, onlySubtitles: Boolean) {
        lifecycle.waiting = Waiting(playback, link, trackId, shown, onlySubtitles, reportClock.answeredPostAtMs)
        val picked = onlySubtitles || trackId == tracks.subtitlePick
        val ready = startedPlayback(
            playback,
            link,
            server,
            tracks.asked,
            picked,
            tracks.drawsPictures,
            limit = limits.lastLimit,
        )
        tell(PlaybackState.SubtitlesReady(ready))
    }

    // The account is at its limit of live playbacks: end the old one first, then ask once more for its replacement.
    private fun replaceAtLimit(
        old: Playback,
        paused: Boolean,
        audioTrackId: String?,
        subtitleTrackId: String?,
        refuse: () -> Unit,
    ) {
        if (lifecycle.isStopping) return
        val ended = reportAnswerOf(calls.delete(endPath(old.id)))
        if (ended is ReportAnswer.Refused && ended.action == Action.SIGN_IN) return onRefused(ended, paused)
        if (ended !is ReportAnswer.Live) return refuse()
        if (lifecycle.isStopping) return
        lifecycle.current = null
        lifecycle.clearEndedAway()
        tell(PlaybackState.Restarting)
        tracks.pick = audioTrackId
        subtitleTrackId?.let(tracks::pickSubtitles)
        onBegin(reportClock.positionMs, paused, old)
    }

    // A restart's replacement isn't taken yet, and the viewer picked again: it is asked with the pick.
    private fun restartHeld(held: Waiting, point: PlayerPoint) {
        if (!reportClock.fromElsewhere(held.shown, point.link)) reportClock.note(held.shown, point)
        onRestart(point.paused, held.shown)
    }

    private fun refuseAudioPick(trackId: String) = tell(PlaybackState.AudioRefused(trackId))

    private fun endOrphan(answer: StartAnswer) {
        if (answer is StartAnswer.Started) calls.delete(endPath(answer.playback.id))
    }
}
