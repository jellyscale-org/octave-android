package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.DeviceStatement
import dev.octave.contract.PlayRequest
import dev.octave.contract.Playback
import dev.octave.contract.PlaybackReport
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.Json

// The binding gate: report as often as the Play answer asks, playing and paused alike, hidden included. A 40 s
// ceiling leaves room under the 45 s gate. The one-second floor is a deliberate engineering minimum against bad
// values: no report can be faster than the caller's tick.
private const val shortestEveryMs = 1_000L
private const val longestEveryMs = 40_000L

// How often the caller ticks: a report is given up this long before the next one is due, so the next tick sends it on
// time however slowly the server answers. Reports never overlap, so the server hears them in the order they were sent.
private const val tickMs = 1_000L

// Play again silently at most this many times before a playback is steady, then say why it ended.
private const val quickRestartLimit = 2

// A playback is steady once the server takes a report this long after it started.
private const val steadyMs = 30_000L

private const val invalidRequest = "invalid-request"
private const val trackUnavailable = "track-unavailable"

/**
 * One viewing from Play to stop: Play, reports while it plays and while paused, Play again from the viewer's place
 * after the server ends it, and its end when the viewer leaves. The media link reaches only [onState]'s
 * [PlaybackState.Playing], for the player.
 *
 * Every call blocks on the server, so call each from a background thread; they run one at a time. [onState] runs on
 * the calling thread. Call [tick] about once a second while the app is in front, with where the player is.
 *
 * [device] states what this device plays; it is asked afresh for each Play.
 */
class PlaybackSession(
    private val calls: PlaybackCalls,
    private val server: ServerAddress,
    private val clock: Clock,
    private val target: PlaybackTarget,
    private val device: () -> DeviceStatement,
    private val onState: (PlaybackState) -> Unit,
) {
    private val lock = Any()

    // Set before the lock is taken, so leaving while Play is asked ends whatever its answer brings.
    @Volatile
    private var stopped = false

    // Set as the player gives up on a wait, before the lock is taken: nothing plays again until Try again.
    @Volatile
    private var halted = false
    private var begun = false
    private var current: Playback? = null
    private var versionId = target.versionId

    // On the version's own clock.
    private var positionMs: Long? = target.startMs
    private var lastReportAtMs = 0L
    private var startedAtMs = 0L
    private var quickRestarts = 0
    private var playing = false

    // After a refusal saying what the app holds is out of date, Try again lets the server choose the version.
    private var outOfDate = false

    // The viewer's audio track, for this viewing only: every Play from it asks for it, restarts included. The first
    // Play asks for none, so the server chooses.
    private var pick: String? = null

    /** Asks Play once. */
    fun start() {
        synchronized(lock) {
            if (stopped || begun) return
            begun = true
            begin(target.startMs, paused = false)
        }
    }

    /** Reports when one is due. A sample from a replaced playback is dropped: it is on that playback's clock. */
    fun tick(point: PlayerPoint) {
        synchronized(lock) {
            val playback = current ?: return
            if (fromElsewhere(playback, point.link)) return
            note(playback, point)
            if (clock.nowMs() - lastReportAtMs < reportEvery(playback)) return
            report(playback, point.paused)
        }
    }

    /** Reports now: the viewer paused, played or moved. A sample from a replaced playback is dropped. */
    fun changed(point: PlayerPoint) {
        synchronized(lock) {
            val playback = current ?: return
            if (fromElsewhere(playback, point.link)) return
            note(playback, point)
            report(playback, point.paused)
        }
    }

    /** The viewer's Try again: it starts afresh. */
    fun retry(paused: Boolean) {
        synchronized(lock) {
            // Before Play is asked there is nothing to try again, and start would ask it a second time.
            if (stopped || !begun) return
            halted = false
            quickRestarts = 0
            // Tracks belong to a version, so the pick goes with it.
            if (outOfDate) {
                versionId = null
                pick = null
            }
            restart(paused)
        }
    }

    /**
     * The viewer picked the audio track [trackId]: it plays from where the viewer is, in a playback of its own. The
     * one playing goes on until the server answers, and plays on if the server can't send the track now, which
     * [PlaybackState.AudioRefused] says.
     */
    fun chooseAudio(trackId: String, point: PlayerPoint) {
        synchronized(lock) {
            val playback = current ?: return
            if (stopped || fromElsewhere(playback, point.link)) return
            note(playback, point)
            val answer = ask(positionMs, trackId)
            if (stopped) return endOrphan(answer)
            if (unavailable(answer)) return refusePick(trackId)
            // Any other answer replaces the playback; a refusal keeps the pick for Try again.
            pick = trackId
            current = null
            calls.delete(endPath(playback.id))
            answered(answer, point.paused)
        }
    }

    /** The viewer switched to the audio track [trackId] inside the file playing: later Plays of this viewing ask for it. */
    fun keepAudio(trackId: String) {
        synchronized(lock) { pick = trackId }
    }

    /** The player stopped with an error: the server says whether the playback lives, and it plays again if it ended. */
    fun playerFailed(point: PlayerPoint) {
        synchronized(lock) {
            val playback = current ?: return
            if (fromElsewhere(playback, point.link)) return
            note(playback, point)
            val answer = send(playback, paused = true)
            interrupting(answer)?.let { return refused(it, point.paused) }
            current = null
            calls.delete(endPath(playback.id))
            show(PlaybackState.Failed)
        }
    }

    /**
     * The player gave up waiting for the film: from now on nothing plays again until [retry], so a Play still being
     * asked ends whatever its answer brings. It takes no lock, so it is heard at once from any thread; [stopHere] then
     * says where the viewer was and ends the playback.
     */
    fun halt() {
        halted = true
    }

    /**
     * The film stopped where the viewer was, waiting past its bound: the last report says where, paused, and the
     * playback ends. [retry] plays again from there. A sample from a replaced playback is dropped.
     */
    fun stopHere(point: PlayerPoint) {
        synchronized(lock) {
            playing = false
            val playback = current ?: return
            current = null
            if (!fromElsewhere(playback, point.link)) note(playback, point)
            send(playback, paused = true)
            calls.delete(endPath(playback.id))
        }
    }

    /**
     * The viewer is leaving: from now on nothing plays again, so an answer to a report already on its way can't start
     * a playback no one will watch, and the server keeps the last place it took. It takes no lock, so it is heard at
     * once from any thread; [stop] then says where the viewer was and ends the playback.
     */
    fun leave() {
        stopped = true
    }

    /**
     * The viewer left: the last report says where they were, then the playback ends. Nothing is said after.
     * [fromLink] binds the sample to its playback: a sample from a replaced playback is not used, and the
     * last report says where this session knows the viewer is.
     */
    fun stop(playerPositionMs: Long?, fromLink: String? = null) {
        stopped = true
        synchronized(lock) {
            val playback = current ?: return
            current = null
            if (!fromElsewhere(playback, fromLink)) {
                note(playback, PlayerPoint(playerPositionMs, paused = true))
            }
            send(playback, paused = true)
            calls.delete(endPath(playback.id))
        }
    }

    private fun begin(fromMs: Long?, paused: Boolean) {
        if (stopped || halted) return
        val asked = pick
        val answer = ask(fromMs, asked)
        if (stopped || halted) return endOrphan(answer)
        // The pick can't be sent now: the film plays again with the server's own choice, and the picked track says so.
        if (asked != null && unavailable(answer)) {
            pick = null
            refusePick(asked)
            return begin(fromMs, paused)
        }
        answered(answer, paused)
    }

    private fun ask(fromMs: Long?, audioTrackId: String?): StartAnswer {
        val request = PlayRequest(
            audioTrackId = audioTrackId,
            device = device(),
            startMs = fromMs?.let(::contractMs),
            titleId = target.titleId,
            versionId = versionId,
        )
        return startAnswerOf(calls.post(startPath, Json.encodeToString(PlayRequest.serializer(), request)))
    }

    private fun answered(answer: StartAnswer, paused: Boolean) {
        when (answer) {
            is StartAnswer.Started -> play(answer.playback, paused)
            is StartAnswer.Refused -> show(PlaybackState.Refused(answer.reason, answer.action))
            StartAnswer.Failed -> show(PlaybackState.Failed)
        }
    }

    private fun play(playback: Playback, paused: Boolean) {
        // A delivery this release does not know is the server's to answer for, not this device's: end the
        // playback and say so, rather than failing as a player that could not go on would.
        if (playback.delivery != "file" && playback.delivery != "hls") {
            calls.delete(endPath(playback.id))
            return show(PlaybackState.UnknownDelivery)
        }
        val link = mediaLinkOf(playback.link, server)
        // A file delivery's link names the film file; an hls delivery's names the playlist. A link of the
        // wrong kind for its delivery is one this library can't take.
        val fileName = link?.url?.substringAfterLast('/')
        val kindMatches = when (playback.delivery) {
            "file" -> fileName != null && fileName.startsWith("film.")
            "hls" -> fileName == "main.m3u8"
            else -> false
        }
        if (link == null || !kindMatches) {
            calls.delete(endPath(playback.id))
            return show(PlaybackState.Failed)
        }
        current = playback
        versionId = playback.versionId
        positionMs = playback.startMs.toLong()
        startedAtMs = clock.nowMs()
        lastReportAtMs = startedAtMs
        show(PlaybackState.Playing(startedPlayback(playback, link), paused))
    }

    private fun endOrphan(answer: StartAnswer) {
        if (answer is StartAnswer.Started) calls.delete(endPath(answer.playback.id))
    }

    private fun report(playback: Playback, paused: Boolean) {
        val answer = send(playback, paused)
        interrupting(answer)?.let { return refused(it, paused) }
        if (answer == ReportAnswer.Live && clock.nowMs() - startedAtMs >= steadyMs) quickRestarts = 0
    }

    private fun send(playback: Playback, paused: Boolean): ReportAnswer {
        lastReportAtMs = clock.nowMs()
        val report = PlaybackReport(paused = paused, positionMs = contractMs(positionMs ?: 0L))
        val body = Json.encodeToString(PlaybackReport.serializer(), report)
        return reportAnswerOf(calls.report(reportPath(playback.id), body, reportLimit(playback)))
    }

    private fun refused(refusal: ReportAnswer.Refused, paused: Boolean) {
        if (refusal.action == Action.PLAY_AGAIN && quickRestarts < quickRestartLimit) {
            quickRestarts += 1
            return restart(paused)
        }
        current = null
        show(PlaybackState.Refused(refusal.reason, refusal.action))
    }

    // After any end, Play again from where the viewer was, saying nothing unless Play is refused.
    private fun restart(paused: Boolean) {
        val old = current
        current = null
        if (old != null) calls.delete(endPath(old.id))
        if (!playing) show(PlaybackState.Starting) else tell(PlaybackState.Restarting)
        begin(positionMs, paused)
    }

    private fun note(playback: Playback, point: PlayerPoint) {
        val playerMs = point.positionMs ?: return
        // The version's clock is the player's zero plus the player's position.
        positionMs = playerZeroMs(playback) + playerMs
    }

    // Whether a sample was taken from a player another playback replaced.
    private fun fromElsewhere(playback: Playback, link: String?): Boolean {
        if (link == null) return false
        return link != mediaLinkOf(playback.link, server)?.url
    }

    // What plays is left as it is.
    private fun refusePick(trackId: String) = tell(PlaybackState.AudioRefused(trackId))

    // Says what happens without changing what plays.
    private fun tell(state: PlaybackState) {
        if (!stopped && !halted) onState(state)
    }

    private fun show(state: PlaybackState) {
        // A report already on its way when the viewer left, or the film stopped, may still answer.
        if (stopped || halted) return
        playing = state is PlaybackState.Playing
        outOfDate = state is PlaybackState.Refused && state.action == Action.RELOAD
        onState(state)
    }
}

private fun unavailable(answer: StartAnswer): Boolean =
    answer is StartAnswer.Refused && answer.reason == trackUnavailable

// The refusal that stops the film, if the answer is one. A report the server couldn't read changes nothing the viewer
// sees, and one it may take later is sent again when due.
private fun interrupting(answer: ReportAnswer): ReportAnswer.Refused? {
    if (answer !is ReportAnswer.Refused) return null
    if (answer.action == Action.RETRY || answer.reason == invalidRequest) return null
    return answer
}

private fun reportEvery(playback: Playback): Long = maxOf(
    shortestEveryMs,
    minOf(playback.reportEveryMs.toLong(), longestEveryMs, playback.endsAfterSilenceMs / 3L),
)

// A tick before the next report is due, and never under half the cadence.
private fun reportLimit(playback: Playback): Long {
    val every = reportEvery(playback)
    return maxOf(every - tickMs, every / 2)
}

// The contract counts milliseconds from 0 in a 32-bit number.
private fun contractMs(value: Long): Int = value.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
