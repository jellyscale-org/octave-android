package dev.octave.playback

import dev.octave.contract.DeviceStatement
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** As the server's do, each playback has its own link and plays the sound and subtitles that were asked for. */
internal fun ownLink(count: Int, request: JsonObject): ServerAnswer {
    val link = "/api/stream/v1/playbacks/${"q".repeat(42)}$count/film.mkv"
    val answer = FakeServer.started(count, request, link = link)
    val asked = buildMap {
        request["audioTrackId"]?.let { put("selectedAudioTrackId", it) }
        request["subtitleTrackId"]?.let { put("selectedSubtitleTrackId", it) }
    }
    return answer.with(asked)
}

/** The answer's playback with [changes] made to it. */
internal fun ServerAnswer.with(changes: Map<String, JsonElement>): ServerAnswer {
    val answer = this as ServerAnswer.Answer
    val playback = Json.parseToJsonElement(answer.body).jsonObject
    return ServerAnswer.Answer(answer.status, JsonObject(playback + changes).toString())
}

internal fun refusedPlay(status: Int, reason: String, action: String = "choose-another"): ServerAnswer =
    ServerAnswer.Answer(status, """{"action":"$action","reason":"$reason","service":"jellyscale"}""")

/**
 * A viewing against a server slow to answer. While a call is out, [wait] runs the session's wait a second of the fake
 * clock at a time: no tick reaches the session then, as none reaches it on the app's one reporting thread, and the
 * player is sampled beside it.
 */
internal class SlowViewing(
    target: PlaybackTarget = PlaybackTarget("film"),
    languages: ViewerLanguages? = null,
) {
    val clock = FakeClock()
    val server = FakeServer(clock).apply { startAnswer = ::ownLink }
    val states = mutableListOf<PlaybackState>()
    var limit: PictureLimit? = null
    var paused = false
    private var meanwhile: (() -> Unit)? = null

    /** Runs once, after a call has answered and before the session learns it, with the session's wait still going. */
    var afterAnswer: ((meanwhile: () -> Unit) -> Unit)? = null
    val session = PlaybackSession(
        calls = server,
        server = (ServerAddress.parse("https://films.example") as ParsedAddress.Ready).address,
        clock = clock,
        target = target,
        device = { DeviceStatement(delivery = listOf("file", "hls")) },
        onState = { states.add(it) },
        languages = languages,
        limit = { limit },
        callWait = CallWait { call, whileOut ->
            val outer = meanwhile
            meanwhile = whileOut
            try {
                call().also {
                    val still = afterAnswer
                    afterAnswer = null
                    still?.invoke(whileOut)
                }
            } finally {
                meanwhile = outer
            }
        },
    )

    /** The playback the player was last given. */
    val playing get() = states.filterIsInstance<PlaybackState.Playing>().last().playback

    /** The link of the playback the player was last given. */
    val link get() = playing.link.url

    /** The link of the playback whose subtitle the app was last asked to load. */
    val heldLink get() = states.filterIsInstance<PlaybackState.SubtitlesReady>().last().playback.link.url

    /** Whether the playback the player was last given starts paused. */
    val startsPaused get() = states.filterIsInstance<PlaybackState.Playing>().last().startPaused

    // The player's position is the time the clock has run.
    fun point(from: String? = link) = PlayerPoint(clock.now, paused, from)

    fun tick(seconds: Int) = repeat(seconds) {
        clock.now += 1_000
        session.tick(point())
    }

    /** Time passes while a call is out. */
    fun wait(seconds: Int, sample: () -> PlayerPoint = { point() }) = repeat(seconds) {
        clock.now += 1_000
        session.sample(sample())
        meanwhile?.invoke()
    }

    /** Every Play from now takes [seconds] to answer. */
    fun slowPlays(seconds: Int) {
        val answer = server.startAnswer
        server.startAnswer = { count, request ->
            wait(seconds)
            answer(count, request)
        }
    }

    /** The reports of the playback [id] made after [fromMs]. */
    fun reportsOf(id: String, fromMs: Long = 0) =
        server.reportCalls.filter { it.path.contains("/$id/") && it.atMs > fromMs }

    // The longest the server went without a report, from the film's start to the last report.
    fun longestGapMs() = (listOf(0L) + server.reportCalls.map { it.atMs }).zipWithNext { from, to -> to - from }.max()

    /** The server answers this to every report of the first playback, and takes those of any other. */
    fun firstPlaybackAnswers(answer: ServerAnswer) {
        server.reportAnswer = {
            if (server.calls.last().path.contains("/p1/")) answer else ServerAnswer.Answer(204, "")
        }
    }

    fun asked(name: String) = server.startRequests.last()[name]?.jsonPrimitive?.content

    fun askedStartMs() = server.startRequests.last().getValue("startMs").jsonPrimitive.int
}

internal fun FakeServer.Call.positionMs() = bodyJson().getValue("positionMs").jsonPrimitive.int.toLong()

internal fun FakeServer.Call.paused() = bodyJson().getValue("paused").jsonPrimitive.content.toBoolean()

private fun FakeServer.Call.bodyJson() = Json.parseToJsonElement(body.orEmpty()).jsonObject
