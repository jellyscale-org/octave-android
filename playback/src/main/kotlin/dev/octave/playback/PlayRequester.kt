package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.contract.How
import dev.octave.contract.PlayRequest
import dev.octave.contract.PlayableVersion
import dev.octave.contract.PlayabilityRequest
import dev.octave.contract.Playback
import dev.octave.contract.encodePlayabilityRequest
import kotlinx.serialization.json.Json

private const val trackUnavailable = "track-unavailable"
private const val trackNotFound = "track-not-found"
private const val accountStreamLimit = "account-stream-limit"

// Builds and sends Play requests, handling language hints, signs negotiation, and picture-limit playability checks.
internal class PlayRequester(
    private val calls: PlaybackCalls,
    private val target: PlaybackTarget,
    private val device: () -> DeviceStatement,
    private val lifecycle: SessionLifecycle,
    private val tracks: TrackSelectionState,
    private val limits: LimitAndVersionState,
    private val onAnswered: (How) -> Unit,
) {
    // Which audio plays is known only once Play answers, and may call for other subtitles than were asked for, or for
    // signs that only a Play naming them brings: that playback ends, before anyone hears of it, and Play is asked once
    // more.
    fun ask(fromMs: Long?, audioTrackId: String?, subtitleTrackId: String?): StartAnswer {
        tracks.signsNotShown = null
        val hinted = tracks.hints.tracksFor(audioTrackId, subtitleTrackId, tracks.subtitlesOff)
        // The viewer's pick, and Off, leave no room for signs.
        if (subtitleTrackId != null || tracks.subtitlesOff) return askFor(hinted, fromMs)
        val answer = askNaming(hinted, tracks.signsToCarry(hinted, limits), fromMs)
        val playback = (answer as? StartAnswer.Started)?.playback ?: return answer
        if (lifecycle.isStopping) return answer
        tracks.hints.hear(playback, tracks.signs.hear(playback))
        val needed = tracks.hints.tracksFor(audioTrackId, null, subtitlesOff = false)
        if (needed == hinted) return withSigns(answer, hinted, fromMs)
        if (lifecycle.isStopping) return answer
        // A playback that won't end may hold the account's one stream, so it is the one that plays.
        if (!ended(playback)) return answer
        val again = askNaming(needed, tracks.signs.toName(playback, needed), fromMs)
        if (lifecycle.isStopping) return again
        (again as? StartAnswer.Started)?.let { tracks.signs.hear(it.playback) }
        return withSigns(again, needed, fromMs)
    }

    // The answer's playback, ended and asked again naming its signs, where only that brings them.
    private fun withSigns(answer: StartAnswer, askedTracks: AskedTracks, fromMs: Long?): StartAnswer {
        val playback = (answer as? StartAnswer.Started)?.playback ?: return answer
        // Subtitles the profile's languages asked for come first, and signs named already are here.
        if (lifecycle.isStopping || playback.selectedSubtitleTrackId != null) return answer
        // One start tries signs once.
        if (tracks.signsNotShown != null) return answer
        val track = tracks.signs.over(playback, playback.selectedAudioTrackId) ?: return answer
        if (tracks.signs.delivered(playback, track.id) != null) return answer
        if (!ended(playback)) return answer.also { tracks.goWithoutSigns(track.id, unavailable = false) }
        return askNaming(askedTracks, track.id, fromMs)
    }

    // Where the server doesn't play the signs, the film is asked again without them: they are never why it doesn't
    // play. The account's limit is the same with or without them, and is the caller's to answer.
    private fun askNaming(askedTracks: AskedTracks, signsId: String?, fromMs: Long?): StartAnswer {
        if (signsId == null) return askFor(askedTracks, fromMs)
        val named = askedTracks.copy(subtitleTrackId = signsId)
        val answer = askFor(named, fromMs, signsVersion = tracks.signs.lastHeard?.versionId)
        if (lifecycle.isStopping || atAccountLimit(answer)) return answer
        val playback = (answer as? StartAnswer.Started)?.playback
        if (playback != null && tracks.signs.delivered(playback, signsId) != null) return answer
        val plain = if (playback == null || ended(playback)) askFor(askedTracks, fromMs) else answer
        if (plain !is StartAnswer.Started) return plain
        tracks.goWithoutSigns(signsId, unavailable(answer))
        return plain
    }

    // `signsVersion`: the version whose signs `askedTracks` names, which the viewer didn't pick.
    private fun askFor(askedTracks: AskedTracks, fromMs: Long?, signsVersion: String? = null): StartAnswer {
        tracks.asked = askedTracks
        limits.limited = null
        // A picked track belongs to the version playing, which holds the film to it.
        val picked = askedTracks.audioTrackId != null || (askedTracks.subtitleTrackId != null && signsVersion == null)
        val ownVersion = limits.versionFor(picked, signsVersion)
        val request = PlayRequest(
            audioTrackId = askedTracks.audioTrackId,
            device = if (tracks.streamOnly) device().copy(delivery = listOf("hls")) else device(),
            preferredAudioLanguage = askedTracks.audioLanguage,
            preferredSubtitleLanguage = askedTracks.subtitleLanguage,
            startMs = fromMs?.let(::contractMs),
            subtitleTrackId = askedTracks.subtitleTrackId,
            titleId = target.titleId,
            versionId = ownVersion,
        )
        tracks.drawsPictures = drawsPictures(request.device)
        val within = limits.activeLimit() ?: return post(request)
        return askWithin(within, request, limits.heldVersion(ownVersion, picked, target.versionPicked), signsVersion)
    }

    // Under a limit the Play names a version or a rendition, and a picture larger than the limit is never opened.
    // When a candidate is refused with a limit or conversion-capacity refusal, the next picture within the limit is
    // asked for silently, each at most once, before refusing.
    private fun askWithin(
        within: PictureLimit,
        request: PlayRequest,
        held: String?,
        signsVersion: String?,
    ): StartAnswer {
        val body = encodePlayabilityRequest(PlayabilityRequest(request.device))
        val answer = calls.post(playabilityPath(target.titleId), body)
        // The viewer left, or the film stopped, while that was asked: nothing more is.
        if (lifecycle.isStopping) return StartAnswer.Failed
        val versions = playableVersions(answer) ?: return startAnswerOf(answer)
        val under = Limited(within, versions, held)
        limits.limited = under
        val cannot = StartAnswer.Refused(dataCapNotMet, Action.CHOOSE_ANOTHER)
        // Named signs are one version's own. The limit may have chosen it, so it isn't held as the viewer's.
        val pool = under.pool(signsVersion)
        val candidates = under.candidates(signsVersion)
        if (candidates.isEmpty()) return cannot
        val capped = request.copy(maxBitrate = maxOf(within.maxBitrate, limits.smallestCap(calls)))
        return tryCandidates(candidates, capped, under, pool, versions, mutableSetOf(), anyBusy = false, allowFallback = true)
    }

    private fun tryCandidates(
        candidates: List<Named>,
        capped: PlayRequest,
        under: Limited,
        pool: List<PlayableVersion>,
        versions: List<PlayableVersion>,
        tried: MutableSet<Named>,
        anyBusy: Boolean,
        allowFallback: Boolean,
    ): StartAnswer {
        var sawBusy = anyBusy
        for (candidate in candidates) {
            if (!tried.add(candidate)) continue
            if (lifecycle.isStopping) return StartAnswer.Failed
            val response = post(capped.copy(versionId = candidate.versionId, renditionId = candidate.renditionId))
            if (lifecycle.isStopping) return response
            if (response is StartAnswer.Started) {
                val picture = response.playback.how.picture
                if (under.limit.holds(picture.width, picture.height)) return response
                // The version asked for couldn't start and a larger one plays: ask it at the limit's size.
                calls.delete(endPath(response.playback.id))
                under.fellBackTo = response.playback.versionId
                if (!allowFallback) return StartAnswer.Refused(dataCapNotMet, Action.CHOOSE_ANOTHER)
                val fellPool = versions.filter { it.id == response.playback.versionId }
                val fallback = under.limit.renditionsIn(fellPool).map { Named(response.playback.versionId, it) }
                if (fallback.isEmpty()) return StartAnswer.Refused(dataCapNotMet, Action.CHOOSE_ANOTHER)
                return tryCandidates(fallback, capped, under, fellPool, versions, tried, sawBusy, allowFallback = false)
            }
            if (!triesNextUnderLimit(response)) return response
            if ((response as StartAnswer.Refused).reason == machinesBusy) sawBusy = true
        }
        return under.finalRefusal(pool, sawBusy)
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
