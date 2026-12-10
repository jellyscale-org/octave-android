package dev.octave.session

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList

/** The pinned contract's example answers, so the fake says what the contract says. */
internal object ContractExamples {
    private val contract = JSONObject(File("../spec/contract/contract.json").readText())

    /** The credential in finishTvSignIn's example. */
    val credential: String = JSONObject(answer("finishTvSignIn", 201)).getString("credential")

    fun answer(operationId: String, status: Int): String {
        val operation = operations().first { it.getString("operationId") == operationId }
        return operation.getJSONObject("responses").getJSONObject(status.toString())
            .getJSONObject("content").getJSONObject("application/json").get("example").toString()
    }

    fun operationIds(): List<String> = operations().map { it.getString("operationId") }

    fun refusal(reason: String): MockResponse {
        val described = contract.getJSONObject("x-reasons").getJSONObject(reason)
        return json(described.getInt("status"), described.getJSONObject("example").toString())
    }

    private fun operations(): List<JSONObject> {
        val paths = contract.getJSONObject("paths")
        return paths.keys().asSequence().flatMap { path ->
            val methods = paths.getJSONObject(path)
            methods.keys().asSequence().mapNotNull { methods.optJSONObject(it) }
        }.filter { it.has("operationId") }.toList()
    }
}

internal fun json(status: Int, body: String): MockResponse =
    MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build()

/**
 * A jellyscale that signs TVs in as the contract describes, from its example answers. Tests may queue other answers,
 * which come first. [serverNow] is the server's own clock.
 */
internal class FakeJellyscale(private val serverNow: () -> Long) : Dispatcher() {
    var identity: MockResponse = json(200, identityServing(ContractExamples.operationIds()))
    val startAnswers = ConcurrentLinkedQueue<MockResponse>()
    val finishAnswers = ConcurrentLinkedQueue<MockResponse>()

    /** The finishTvSignIn calls answered 202 before one is approved; -1 never approves. */
    @Volatile
    var pollsBeforeApproval = 0

    val starts = CopyOnWriteArrayList<JSONObject>()
    val finishes = CopyOnWriteArrayList<JSONObject>()

    /** The server's clock at each finishTvSignIn call. */
    val finishedAt = CopyOnWriteArrayList<Long>()
    val signedOut = CopyOnWriteArrayList<String>()

    private val challenges = mutableMapOf<String, String>()
    private var polls = 0

    override fun dispatch(request: RecordedRequest): MockResponse = synchronized(this) {
        // A server may sit under a base path; the tests use this one.
        when (request.url.encodedPath.removePrefix(BASE_PATH)) {
            "/api" -> identity
            "/api/v1/tv-sign-ins" -> start(request)
            "/api/v1/tv-sign-ins/finish" -> finish(request)
            "/api/v1/me" -> signedIn(request) { json(200, ContractExamples.answer("me", 200)) }
            "/api/v1/sign-out" -> signedIn(request) { signOut(request) }
            else -> MockResponse.Builder().code(404).body("<html>Not found</html>").build()
        }
    }

    private fun start(request: RecordedRequest): MockResponse {
        val asked = JSONObject(request.body?.utf8() ?: "{}")
        starts.add(asked)
        startAnswers.poll()?.let { return it }
        if (asked.optString("app") != "android-tv") return ContractExamples.refusal("invalid-request")
        val code = CODES[starts.size % CODES.size]
        challenges[code] = asked.getString("challenge")
        val started = JSONObject(ContractExamples.answer("startTvSignIn", 201))
            .put("code", code)
            .put("expiresAt", rfc3339(serverNow() + CODE_LIFETIME_MILLIS))
        return dated(json(201, started.toString()))
    }

    private fun finish(request: RecordedRequest): MockResponse {
        val asked = JSONObject(request.body?.utf8() ?: "{}")
        finishes.add(asked)
        finishedAt.add(serverNow())
        finishAnswers.poll()?.let { return it }
        // Only the verifier behind the code's challenge collects it, as on the real server.
        val challenge = challenges[asked.optString("code")]
        if (challenge == null || challenge != sha256(asked.optString("verifier"))) return ContractExamples.refusal("sign-in-ended")
        if (pollsBeforeApproval < 0 || polls++ < pollsBeforeApproval) return dated(json(202, ContractExamples.answer("finishTvSignIn", 202)))
        challenges.remove(asked.getString("code"))
        return json(201, ContractExamples.answer("finishTvSignIn", 201))
    }

    private fun signedIn(request: RecordedRequest, answer: () -> MockResponse): MockResponse {
        val bearer = "Bearer ${ContractExamples.credential}"
        if (request.headers["Authorization"] != bearer || ContractExamples.credential in signedOut) {
            return ContractExamples.refusal("not-signed-in")
        }
        return answer()
    }

    private fun signOut(request: RecordedRequest): MockResponse {
        signedOut.add(request.headers["Authorization"]?.removePrefix("Bearer ") ?: "")
        return MockResponse.Builder().code(204).build()
    }

    private fun dated(response: MockResponse): MockResponse =
        response.newBuilder().setHeader("Date", httpDate(serverNow())).build()

    companion object {
        const val BASE_PATH = "/films"
        const val CODE_LIFETIME_MILLIS = 600_000L
        val CODES = listOf("BDFG-HJKL", "MPRT-VWXZ", "CDGH-KLNP")

        fun identityServing(operations: List<String>, version: String = "v1"): String = JSONObject()
            .put("service", "jellyscale")
            .put("release", "1.0.0")
            .put("versions", JSONArray().put(JSONObject().put("version", version).put("operations", JSONArray(operations))))
            .toString()

        fun sha256(verifier: String): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))

        fun rfc3339(millis: Long): String = format("yyyy-MM-dd'T'HH:mm:ss'Z'").format(Date(millis))

        private fun httpDate(millis: Long): String = format("EEE, dd MMM yyyy HH:mm:ss 'GMT'").format(Date(millis))

        private fun format(pattern: String) = SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    }
}
