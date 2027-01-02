package dev.octave.playback

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File

/** The pinned contract's example answers. */
object Published {
    private val paths = Json.parseToJsonElement(File("../spec/contract/contract.json").readText())
        .jsonObject.getValue("paths").jsonObject

    private fun content(path: String, method: String, status: String): JsonObject {
        val operation = paths.getValue(path).jsonObject.getValue(method).jsonObject
        val response = operation.getValue("responses").jsonObject.getValue(status).jsonObject
        return response.getValue("content").jsonObject.getValue("application/json").jsonObject
    }

    /** Every example answer for one status, by name; a lone example is named by its status. */
    fun examples(path: String, method: String, status: String): Map<String, JsonElement> {
        val answers = content(path, method, status)
        val single = answers["example"]
        if (single != null) return mapOf(status to single)
        return answers.getValue("examples").jsonObject.mapValues { it.value.jsonObject.getValue("value") }
    }

    fun example(path: String, method: String, status: String, name: String = status): String =
        examples(path, method, status).getValue(name).toString()

    fun statuses(path: String, method: String): List<String> =
        paths.getValue(path).jsonObject.getValue(method).jsonObject.getValue("responses").jsonObject.keys.toList()

    /** Every playback the contract publishes, by name. */
    fun playbacks(): Map<String, JsonObject> =
        examples("/api/{version}/playbacks", "post", "201").mapValues { it.value.jsonObject }

    // shortcut: an older contract published one playback, named here by its status; drop "201" once the pinned
    // contract names its playbacks.
    val playback: JsonObject = playbacks().let { it["file"] ?: it.getValue("201") }
}

const val playbacksContract = "/api/{version}/playbacks"
const val reportsContract = "/api/{version}/playbacks/{playbackId}/reports"

class FakeClock : Clock {
    var now = 0L
    override fun nowMs(): Long = now
}

/** A server answering as the contract's examples do, and recording every call. */
class FakeServer(private val clock: FakeClock) : PlaybackCalls {
    data class Call(val method: String, val path: String, val body: String?, val atMs: Long)

    val calls = mutableListOf<Call>()
    var startAnswer: (count: Int, request: JsonObject) -> ServerAnswer = { count, request -> started(count, request) }
    var reportAnswer: (count: Int) -> ServerAnswer = { ServerAnswer.Answer(204, "") }
    var duringStart: () -> Unit = {}
    var playabilityAnswer: () -> ServerAnswer = { ServerAnswer.Answer(200, """{"versions":[]}""") }
    var keptAnswer: () -> ServerAnswer = { ServerAnswer.NoAnswer }
    var identityAnswer: () -> ServerAnswer = { ServerAnswer.NoAnswer }
    var deliveryAnswer: () -> ServerAnswer = { ServerAnswer.NoAnswer }
    var deleteAnswer: () -> ServerAnswer = { ServerAnswer.Answer(204, "") }
    private var starts = 0
    private var reports = 0

    val startRequests get() = calls.filter { it.path == startPath }.map { Json.parseToJsonElement(it.body.orEmpty()).jsonObject }
    val reportCalls get() = calls.filter { it.path.endsWith("/reports") }
    val reportBodies get() = reportCalls.map { Json.parseToJsonElement(it.body.orEmpty()).jsonObject }
    val ended get() = calls.filter { it.method == "DELETE" }.map { it.path.removePrefix("$startPath/") }

    override fun post(path: String, body: String): ServerAnswer {
        calls.add(Call("POST", path, body, clock.now))
        if (path.endsWith("/playability")) return playabilityAnswer()
        if (path != startPath) return reportAnswer(reports++)
        duringStart()
        return startAnswer(starts++, Json.parseToJsonElement(body).jsonObject)
    }

    override fun get(path: String): ServerAnswer {
        calls.add(Call("GET", path, null, clock.now))
        if (path.endsWith("/delivery")) return deliveryAnswer()
        if (path.endsWith("/track-picks")) return keptAnswer()
        return identityAnswer()
    }

    // The limit each bounded GET was given, in order.
    val getLimits = mutableListOf<Long>()

    override fun get(path: String, limitMs: Long): ServerAnswer {
        getLimits.add(limitMs)
        return get(path)
    }

    // The limit each report was given, in order.
    val reportLimits = mutableListOf<Long>()

    override fun report(path: String, body: String, limitMs: Long): ServerAnswer {
        reportLimits.add(limitMs)
        return post(path, body)
    }

    var putAnswer: (body: String) -> ServerAnswer = { ServerAnswer.NoAnswer }

    override fun put(path: String, body: String): ServerAnswer {
        calls.add(Call("PUT", path, body, clock.now))
        return putAnswer(body)
    }

    override fun delete(path: String): ServerAnswer {
        calls.add(Call("DELETE", path, null, clock.now))
        return deleteAnswer()
    }

    companion object {
        /** The contract's playback, numbered, starting where it was asked to. */
        fun started(count: Int, request: JsonObject, link: String? = null, delivery: String = "file"): ServerAnswer {
            val changes = buildMap {
                put("id", JsonPrimitive("p${count + 1}"))
                put("delivery", JsonPrimitive(delivery))
                put("startMs", request["startMs"] ?: JsonPrimitive(0))
                if (link != null) put("link", JsonPrimitive(link))
            }
            return ServerAnswer.Answer(201, JsonObject(Published.playback + changes).toString())
        }

        fun refusal(path: String, method: String, status: String, name: String = status): ServerAnswer =
            ServerAnswer.Answer(status.toInt(), Published.example(path, method, status, name))
    }
}
