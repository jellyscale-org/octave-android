package dev.octave.playback

import dev.octave.contract.Action
import dev.octave.contract.Playback
import dev.octave.contract.PlaybackReport
import dev.octave.contract.decodeIdentity
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.Json
import java.util.concurrent.atomic.AtomicReference

// The binding gate: report as often as the Play answer asks, playing and paused alike, hidden included. A 40 s
// ceiling leaves room under the 45 s gate. The one-second floor is a deliberate engineering minimum against bad
// values: no report can be faster than the caller's tick.
private const val shortestEveryMs = 1_000L
private const val longestEveryMs = 40_000L

// How often the caller ticks: a report is given up this long before the next one is due, so the next tick sends it on
// time however slowly the server answers. Reports never overlap, so the server hears them in the order they were sent.
private const val tickMs = 1_000L

private const val invalidRequest = "invalid-request"
private const val separateStream = "separate-stream"
private const val reportPlaybackOp = "reportPlayback"
private const val hlsRenditionIdField = "hlsRenditionId"

// Tracks playback position, reporting cadence, delivery revisions, and samples taken while another call waits.
internal class ReportClock(
    private val clock: Clock,
    private val server: ServerAddress,
    initialStartMs: Long?,
) {
    private val sampled = AtomicReference<PlayerPoint?>()
    private var viewerPaused = false
    private var hlsRenditionId: String? = null
    private var renditionIdAllowed: Boolean? = null

    // On the version's own clock.
    var positionMs: Long? = initialStartMs
    var lastReportAtMs = 0L
    var startedAtMs = 0L

    // When the last post's answer arrived, written on the call worker thread and read on the session thread.
    @Volatile
    var answeredPostAtMs = 0L
    val revisions = DeliveryRevisions()

    fun nowMs(): Long = clock.nowMs()

    fun markPostAnswered() {
        answeredPostAtMs = clock.nowMs()
    }

    fun sample(point: PlayerPoint) {
        sampled.set(point)
    }

    fun clearSample() {
        sampled.set(null)
    }

    fun onStarted(fromMs: Long, answeredAtMs: Long) {
        positionMs = fromMs
        startedAtMs = answeredAtMs
        lastReportAtMs = answeredAtMs
        hlsRenditionId = null
    }

    fun isReportDue(playback: Playback): Boolean = clock.nowMs() - lastReportAtMs >= reportEvery(playback)

    fun note(playback: Playback, point: PlayerPoint) {
        viewerPaused = point.paused
        point.hlsRenditionId?.let { hlsRenditionId = it }
        val playerMs = point.positionMs ?: return
        // The version's clock is the player's zero plus the player's position.
        positionMs = playerZeroMs(playback) + playerMs
    }

    // Whether the viewer last paused, hearing a sample that came after the last report a wait made, or when it made none.
    fun heardPause(playback: Playback): Boolean {
        sampled.getAndSet(null)?.let { hearSample(playback, it) }
        return viewerPaused
    }

    private fun hearSample(playback: Playback, point: PlayerPoint) {
        viewerPaused = point.paused
        if (point.link != null && !fromElsewhere(playback, point.link)) note(playback, point)
    }

    // Whether a sample was taken from a player another playback replaced.
    fun fromElsewhere(playback: Playback, link: String?): Boolean {
        if (link == null) return false
        return link != mediaLinkOf(playback.link, server)?.url
    }

    fun send(calls: PlaybackCalls, playback: Playback, paused: Boolean): ReportAnswer {
        lastReportAtMs = clock.nowMs()
        val activeRendition = if (playback.isSeparateStream() && hlsRenditionId != null && allowsRenditionId(calls)) {
            hlsRenditionId
        } else {
            null
        }
        val report = PlaybackReport(
            hlsRenditionId = activeRendition,
            paused = paused,
            positionMs = contractMs(positionMs ?: 0L),
        )
        val body = Json.encodeToString(PlaybackReport.serializer(), report)
        val answer = reportAnswerOf(calls.report(reportPath(playback.id), body, reportLimit(playback)))
        if (answer is ReportAnswer.Live) answer.deliveryRevision?.let { revisions.told(playback.id, it) }
        return answer
    }

    // Honors optionalFields when GET /api provides it; when absent (older Identity shape), sends on separate-stream.
    private fun allowsRenditionId(calls: PlaybackCalls): Boolean {
        renditionIdAllowed?.let { return it }
        val answer = calls.get(identityPath)
        if (answer !is ServerAnswer.Answer || answer.status != 200) return false
        val optionalFields = runCatching { decodeIdentity(answer.body) }.getOrNull()
            ?.versions?.firstOrNull { it.version == "v1" }?.optionalFields
        val allowed = optionalFields == null || hlsRenditionIdField in optionalFields[reportPlaybackOp].orEmpty()
        renditionIdAllowed = allowed
        return allowed
    }
}

private fun Playback.isSeparateStream(): Boolean = audio.any { it.delivery == separateStream }

// The refusal that stops the film, if the answer is one. A report the server couldn't read changes nothing the viewer
// sees, and one it may take later is sent again when due.
internal fun interrupting(answer: ReportAnswer): ReportAnswer.Refused? {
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
internal fun contractMs(value: Long): Int = value.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
