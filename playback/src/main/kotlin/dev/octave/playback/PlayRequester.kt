package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.contract.How
import dev.octave.contract.KEPT_USED
import dev.octave.contract.KeptChoice
import dev.octave.contract.MaxPicture
import dev.octave.contract.PlayRequest
import dev.octave.contract.Playback
import dev.octave.contract.WISH_NOT_DELIVERED
import kotlinx.serialization.json.Json

private const val trackUnavailable = "track-unavailable"
private const val trackNotFound = "track-not-found"
private const val accountStreamLimit = "account-stream-limit"

// Builds and sends Play requests, handling language hints, signs negotiation, and the viewer's picture limit.
internal class PlayRequester(
    private val calls: PlaybackCalls,
    private val target: PlaybackTarget,
    private val device: () -> DeviceStatement,
    private val lifecycle: SessionLifecycle,
    private val tracks: TrackSelectionState,
    private val limits: LimitAndVersionState,
    private val onAnswered: (How) -> Unit,
) {
    // Sends the viewer's picks or saved wishes with Play so the server decides once. Only when the server answers
    // signs not-delivered for a track marked not-yet does Play ask once more naming that track.
    fun ask(fromMs: Long?, audioTrackId: String?, subtitleTrackId: String?): StartAnswer {
        tracks.signsNotShown = null
        val hinted = tracks.hints.tracksFor(audioTrackId, subtitleTrackId, tracks.subtitlesOff)
        val answer = askFor(hinted, fromMs)
        // The viewer's pick, and Off, leave no room for signs.
        if (subtitleTrackId != null || tracks.subtitlesOff) return answer
        val playback = (answer as? StartAnswer.Started)?.playback ?: return answer
        if (lifecycle.isStopping) return answer
        return withNotYetSigns(answer, playback, hinted, fromMs)
    }

    private fun withNotYetSigns(
        answer: StartAnswer.Started,
        playback: Playback,
        askedTracks: AskedTracks,
        fromMs: Long?,
    ): StartAnswer {
        // Subtitles already shown leave nothing more to ask for.
        if (playback.selectedSubtitleTrackId != null) return answer
        // A kept Off shows none, signs included.
        if (playback.keptChoice?.subtitles == KEPT_USED) return answer
        val wishes = playback.subtitleWishes ?: return answer
        if (wishes.signs != WISH_NOT_DELIVERED) return answer
        val signsId = wishes.signsTrackId ?: return answer
        if (tracks.isLeftOut(signsId)) return answer
        val entry = playback.subtitles.firstOrNull { it.trackId == signsId }
        val notYet = entry?.delivery == "unavailable" && entry.reason == "not-yet"
        if (!notYet) {
            tracks.goWithoutSigns(signsId, unavailable = entry?.delivery == "unavailable")
            return answer
        }
        // A playback that won't end may hold the account's one stream, so it is the one that plays.
        if (!ended(playback)) {
            tracks.goWithoutSigns(signsId, unavailable = false)
            return answer
        }
        return askNaming(askedTracks, signsId, fromMs, signsVersion = playback.versionId).withKeptSubtitlesOf(playback)
    }

    // A Play that names the signs says nothing of the kept subtitles, which the one before it answered for.
    private fun StartAnswer.withKeptSubtitlesOf(before: Playback): StartAnswer {
        val playback = (this as? StartAnswer.Started)?.playback ?: return this
        val kept = before.keptChoice ?: return this
        if (playback.keptChoice?.subtitles != null) return this
        val carried = (playback.keptChoice ?: KeptChoice())
            .copy(subtitles = kept.subtitles, subtitleTrackId = kept.subtitleTrackId)
        return StartAnswer.Started(playback.copy(keptChoice = carried))
    }

    // Where the server doesn't play the signs, the film is asked again without them: they are never why it doesn't
    // play. The account's limit is the same with or without them, and is the caller's to answer.
    private fun askNaming(
        askedTracks: AskedTracks,
        signsId: String,
        fromMs: Long?,
        signsVersion: String,
    ): StartAnswer {
        val named = AskedTracks(
            audioTrackId = askedTracks.audioTrackId,
            audioLanguage = askedTracks.audioLanguage,
            subtitleTrackId = signsId,
        )
        val answer = askFor(named, fromMs, signsVersion = signsVersion)
        if (lifecycle.isStopping || atAccountLimit(answer)) return answer
        val playback = (answer as? StartAnswer.Started)?.playback
        if (playback != null && tracks.delivered(playback, signsId) != null) return answer
        val plain = if (playback == null || ended(playback)) askFor(askedTracks, fromMs) else answer
        if (plain !is StartAnswer.Started) return plain
        tracks.goWithoutSigns(signsId, unavailable = unavailable(answer))
        return plain
    }

    // `signsVersion`: the version whose signs `askedTracks` names, which the viewer didn't pick.
    private fun askFor(askedTracks: AskedTracks, fromMs: Long?, signsVersion: String? = null): StartAnswer {
        tracks.asked = askedTracks
        val within = limits.activeLimit()
        // A picked track belongs to the version playing, which holds the film to it.
        val picked = askedTracks.audioTrackId != null || (askedTracks.subtitleTrackId != null && signsVersion == null)
        val ownVersion = limits.versionFor(picked, signsVersion, underLimit = within != null)
        limits.noteAsked(within, held = target.versionPicked || picked)
        val request = PlayRequest(
            audioTrackId = askedTracks.audioTrackId,
            device = if (tracks.streamOnly) device().copy(delivery = listOf("hls")) else device(),
            maxPicture = within?.let { MaxPicture(it.width, it.height) },
            preferredAudioLanguage = askedTracks.audioLanguage,
            preferredSubtitleLanguage = askedTracks.subtitleLanguage,
            showSigns = true.takeIf { askedTracks.showSigns },
            startMs = fromMs?.let(::contractMs),
            subtitleMode = askedTracks.subtitleMode,
            subtitleTrackId = askedTracks.subtitleTrackId,
            subtitlesOff = true.takeIf { askedTracks.subtitlesOff },
            titleId = target.titleId,
            versionId = ownVersion,
        )
        tracks.drawsPictures = drawsPictures(request.device)
        return post(request)
    }

    private fun post(request: PlayRequest): StartAnswer {
        val answer = startAnswerOf(calls.post(startPath, Json.encodeToString(PlayRequest.serializer(), request)))
        if (answer is StartAnswer.Started && !lifecycle.isStopping) onAnswered(answer.playback.how)
        return answer
    }

    // A playback that won't end may hold the account's one stream, so no other is asked for in its place.
    private fun ended(playback: Playback): Boolean =
        reportAnswerOf(calls.delete(endPath(playback.id))) is ReportAnswer.Live
}

internal fun unavailable(answer: StartAnswer): Boolean =
    answer is StartAnswer.Refused && answer.reason == trackUnavailable

internal fun trackRefused(answer: StartAnswer): Boolean =
    answer is StartAnswer.Refused && (answer.reason == trackUnavailable || answer.reason == trackNotFound)

internal fun atAccountLimit(answer: StartAnswer): Boolean =
    answer is StartAnswer.Refused && answer.reason == accountStreamLimit

// A stream asked for only to bring a sound the file playing holds: whatever the server says against it, and where no
// usable answer comes, the file plays on. Signing out and the account's limit are answered as for any Play.
internal fun againstTheStream(answer: StartAnswer): Boolean = when (answer) {
    StartAnswer.Failed -> true
    is StartAnswer.Refused -> answer.action != Action.SIGN_IN && answer.reason != accountStreamLimit
    is StartAnswer.Started -> false
}

internal fun Playback.holdsInFile(trackId: String): Boolean =
    delivery == "file" && audio.any { it.trackId == trackId && it.delivery == "in-file" }
