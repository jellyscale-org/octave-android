package dev.octave.tv

import android.app.Application
import dev.octave.catalog.Catalog
import dev.octave.catalog.ServerAnswer
import dev.octave.session.ApprovalSignIn
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import dev.octave.session.SignInState
import dev.octave.tv.accounts.ServedProfiles
import dev.octave.tv.library.CatalogLibrary
import dev.octave.tv.library.ContractExamples
import dev.octave.tv.library.Plays
import dev.octave.tv.library.SignedInCall
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import java.io.File
import java.net.InetAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.json.JSONObject

// A jellyscale on this computer for playback: it signs the TV in at once, answers the titles as the pinned contract's
// examples do, and starts, keeps and ends playbacks as each test says. Every request but sign-in's is kept.

internal const val PLAYBACKS = "/api/v1/playbacks"
internal const val CONTINUE_WATCHING = "/api/v1/continue-watching"
internal const val LANGUAGES = "/api/v1/preferences/languages"
internal const val NO_LANGUAGES_SET = """{"audioMode":"original","subtitleMode":"off"}"""
internal const val NOTHING_TO_CONTINUE = """{"entries":[],"next":null}"""

// The viewer's place on the server, 45:12 into the film, where Play without a start begins.
internal const val SERVER_PLACE_MS = 2_712_000L

internal const val NOT_SIGNED_IN_REFUSAL = """{"action":"sign-in","reason":"not-signed-in","service":"jellyscale"}"""
internal const val PLAYBACK_ENDED = """{"action":"play-again","reason":"playback-ended","service":"jellyscale"}"""

internal class Sent(val method: String, val path: String, val body: String, val authorization: String?) {
    val json: JSONObject get() = JSONObject(body)

    // The audio track a Play asked for, if any.
    val audioTrackId: String? get() = json.optString("audioTrackId").ifEmpty { null }

    // How the Play says this TV takes a film.
    val delivery: String get() = json.getJSONObject("device").getJSONArray("delivery").toString()

    // The subtitle track a Play asked for, if any.
    val subtitleTrackId: String? get() = json.optString("subtitleTrackId").ifEmpty { null }

    // The languages and subtitle wishes a Play asked for, if any.
    val audioLanguage: String? get() = json.optString("preferredAudioLanguage").ifEmpty { null }
    val subtitleLanguage: String? get() = json.optString("preferredSubtitleLanguage").ifEmpty { null }
    val subtitleMode: String? get() = json.optString("subtitleMode").ifEmpty { null }
    val showSigns: Boolean get() = json.optBoolean("showSigns", false)
}

// How a playback sends its sound: its delivery, the answer's audio list and its how.sound, each JSON as the contract
// has it.
internal class PlayedSound(val delivery: String, val audio: String, val sound: String = """{"sent":"as-it-is"}""")

internal class PlaybackJellyscale : Dispatcher() {
    val requests = CopyOnWriteArrayList<Sent>()
    val profiles = ServedProfiles()
    val bitmaps = ServedBitmaps()

    // Each answer as the test sets it; null answers as a working server does.
    // Play's answer as the test sets it; a null answer, as a working server does.
    @Volatile var play: ((Sent) -> MockResponse?)? = null
    @Volatile var report: ((Sent) -> MockResponse)? = null
    @Volatile var deliveryAnswer: ((Sent) -> MockResponse)? = null
    @Volatile var signOut: ((Sent) -> MockResponse)? = null
    @Volatile var deviceListAnswer: ((Sent) -> MockResponse)? = null
    @Volatile var deviceSignOutAnswer: ((Sent) -> MockResponse)? = null

    // The languages each profile keeps, by its id, as JSON; a profile that set none has the film's own audio and no
    // subtitles.
    val languages = ConcurrentHashMap<String, String>()

    // The sound and subtitles kept for each title, by its id, as JSON; a title with none has nothing kept.
    val trackPicks = ConcurrentHashMap<String, String>()

    // What saving them answers; null keeps them, as a working server does.
    @Volatile var keepTracksAnswer: ((Sent) -> MockResponse)? = null

    // What a Play says it did with them, as JSON; null says nothing, as where nothing is kept.
    @Volatile var keptChoice: ((Sent) -> String?)? = null

    // Whole answers in place of the kept languages'. A null answer leaves it to the rest.
    @Volatile var languagesAnswer: ((Sent) -> MockResponse?)? = null
    @Volatile var keepLanguagesAnswer: ((Sent) -> MockResponse?)? = null

    // What ending a playback answers; null ends it, as a working server does.
    @Volatile var endAnswer: ((Sent) -> MockResponse)? = null

    // While set, Play waits for it before answering.
    @Volatile var playWaitsFor: CountDownLatch? = null

    // The delivery each started playback names.
    @Volatile var delivery = "file"

    // What each started playback says its file is.
    @Volatile var mimeType = "video/x-matroska"

    // How each started playback sends its sound, from what its Play asked; null sends `delivery` with no audio list.
    @Volatile var sound: ((Sent) -> PlayedSound)? = null

    // The audio track an answer names where its Play asked for none, as a server that names its own choice does; null
    // names none, as the pinned contract allows.
    @Volatile var namesAudio: ((Sent) -> String?)? = null

    // The subtitle track an answer names where its Play asked for none by its id, as for a language; null names none.
    @Volatile var namesSubtitles: ((Sent) -> String?)? = null

    // What became of the subtitle wishes, as JSON, where the Play sent no subtitleTrackId; null omits it.
    @Volatile var subtitleWishes: ((Sent) -> String?)? = null

    // Whether an answer names no subtitle track though its Play asked for one, from that Play.
    @Volatile var leavesSubtitlesOut: ((Sent) -> Boolean)? = null

    // How each started playback sends its picture, from the nth Play's request; null sends it as it is.
    @Volatile var pictureSent: ((Sent) -> String)? = null

    // The range each started playback's picture is sent in, from what its Play asked.
    @Volatile var rangeSent: (Sent) -> String = { "sdr" }

    // Why each started playback was made as it was, as JSON.
    @Volatile var why = "[]"

    // The size of each started playback's picture, width by height.
    @Volatile var pictureSize = 1920 to 1080

    // Whether identity answers; otherwise it is left to the catalog, which has none.
    @Volatile var servesIdentity = false

    // What getTitlePlayability answers; a null answer names no version at all.
    @Volatile var playability: ((Sent) -> MockResponse)? = null

    // Identity's whole answer as the test sets it, before anything else answers it; null leaves it to the rest.
    @Volatile var identityAnswer: (() -> MockResponse)? = null

    // The release identity names.
    @Volatile var release = "1.0.0"

    // Each started playback's subtitles list, as JSON, from what its Play asked and the playback's own folder; null
    // sends the picked subtitle as WebVTT in that folder, and nothing else.
    @Volatile var subtitles: ((Sent, String) -> String)? = null

    // The picked subtitle's WebVTT as the test sets it, from its request; null answers with one cue.
    @Volatile var subtitleText: ((Sent) -> MockResponse)? = null

    // While set, the picked subtitle's WebVTT waits for it before answering.
    @Volatile var subtitleTextWaitsFor: CountDownLatch? = null

    // By the playback's number: where its stream starts on the version's clock, and which version it plays.
    @Volatile var streamStartMs: ((Int) -> Long)? = null
    @Volatile var versionOf: ((Int) -> String)? = null

    // Whether Play answers as the simpler contract does, saying nothing of how the container is sent.
    @Volatile var simpler = false

    // getTitle's answer for every title, in place of the contract's example.
    @Volatile var title: String? = null

    // Where in the film a Play without a start begins.
    @Volatile var placeMs = SERVER_PLACE_MS

    // The cadence each started playback asks for; the app caps a longer one at 40 s.
    @Volatile var reportEveryMs = 10_000

    // A title's answer as the test rewrites it; null answers as the contract's example does.
    @Volatile var titles: ((String) -> String)? = null

    // The films list's answer, in place of the contract's example.
    @Volatile var films: String? = null

    // The shows list's answer, in place of the contract's example.
    @Volatile var shows: String? = null

    // Continue watching's whole answer; null leaves it to the examples. Home without it, as most tests know it, unless
    // a test says otherwise.
    @Volatile var continueWatching: ((Sent) -> MockResponse)? = { answer(200, NOTHING_TO_CONTINUE) }

    // A title's whole answer by its path, before anything else answers it; null leaves it to the rest. It may wait.
    @Volatile var titleAnswer: ((String) -> MockResponse?)? = null

    private val examples by lazy { ContractExamples(File("../spec/contract/contract.json").readText()) }
    private val credentials = AtomicInteger()
    private val playbacks = AtomicInteger()

    val plays get() = requests.filter { it.method == "POST" && it.path == PLAYBACKS }
    val reports get() = requests.filter { it.path.endsWith("/reports") }
    val ends get() = requests.filter { it.method == "DELETE" }
    val playabilityAsks get() = requests.filter { it.method == "POST" && it.path.endsWith("/playability") }
    val signOuts get() = requests.filter { it.path == "/api/v1/sign-out" }
    val continueWatchingAsks get() = requests.filter { it.path == CONTINUE_WATCHING }
    val deviceLists get() = requests.filter { it.method == "GET" && it.path == "/api/v1/devices" }
    val deviceSignOuts get() = requests.filter { it.method == "DELETE" && it.path.startsWith("/api/v1/devices/") }
    val languageAsks get() = requests.filter { it.method == "GET" && it.path == LANGUAGES }
    val languagesSent get() = requests.filter { it.method == "PUT" && it.path == LANGUAGES }
    val subtitleTexts get() = requests.filter { it.path.endsWith("/subtitles/selected.vtt") }

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        when (path) {
            "/api/v1/tv-sign-ins" -> return answer(201, started())
            "/api/v1/tv-sign-ins/finish" -> return answer(201, approved("credential-${credentials.incrementAndGet()}"))
        }
        val asked = Sent(request.method.orEmpty(), path, request.body?.utf8().orEmpty(), request.headers["Authorization"])
        requests.add(asked)
        if (path.endsWith("/track-picks")) return keptTracks(asked)
        val isTitle = asked.method == "GET" && path.startsWith("/api/v1/titles/")
        titleAnswer?.takeIf { isTitle }?.invoke(path)?.let { return it }
        identityAnswer?.takeIf { asked.method == "GET" && path == "/api" }?.let { return it() }
        if (path == LANGUAGES) return keptLanguages(asked)
        if (bitmaps.serves(path)) return bitmaps.answerTo(asked)
        profiles.answerTo(asked)?.let { return it }
        if (path.endsWith("/reports")) profiles.reported(asked)
        return when {
            asked.method == "GET" && path == "/api" && servesIdentity -> answer(200, identity())
            asked.method == "GET" && path == "/api/v1/devices" -> deviceListAnswer?.invoke(asked) ?: answer(200, DEFAULT_DEVICES)
            asked.method == "DELETE" && path.startsWith("/api/v1/devices/") -> deviceSignOutAnswer?.invoke(asked) ?: empty(204)
            asked.method == "GET" && path.endsWith("/subtitles/selected.vtt") -> {
                subtitleTextWaitsFor?.await(10, TimeUnit.SECONDS)
                subtitleText?.invoke(asked) ?: MockResponse.Builder().code(200).body(ONE_CUE).build()
            }
            asked.method == "GET" && path.startsWith("/api/v1/titles/") && title != null -> answer(200, title!!)
            asked.method == "GET" && path == CONTINUE_WATCHING && continueWatching != null -> continueWatching!!(asked)
            asked.method == "GET" && path.endsWith("/delivery") && deliveryAnswer != null -> deliveryAnswer!!(asked)
            asked.method == "GET" -> catalog(path, queryOf(request))
            asked.path.endsWith("/playability") -> playability?.invoke(asked) ?: playabilityOf()
            asked.path == PLAYBACKS -> {
                playWaitsFor?.await(10, TimeUnit.SECONDS)
                play?.invoke(asked) ?: answer(201, playback(asked))
            }
            asked.path.endsWith("/reports") -> report?.invoke(asked) ?: empty(204)
            asked.method == "DELETE" -> endAnswer?.invoke(asked) ?: empty(204)
            asked.path == "/api/v1/sign-out" -> signOut?.invoke(asked) ?: answer(401, NOT_SIGNED_IN_REFUSAL)
            else -> answer(404, """{"action":"check-address","reason":"unknown-address","service":"jellyscale"}""")
        }
    }

    private fun keptLanguages(asked: Sent): MockResponse {
        val profile = profiles.actingAs(asked)
        if (asked.method == "GET") {
            return languagesAnswer?.invoke(asked) ?: answer(200, languages[profile] ?: NO_LANGUAGES_SET)
        }
        keepLanguagesAnswer?.invoke(asked)?.let { return it }
        languages[profile] = asked.body
        return answer(200, asked.body)
    }

    private fun keptTracks(asked: Sent): MockResponse {
        val titleId = asked.path.removeSuffix("/track-picks").substringAfterLast('/')
        if (asked.method == "GET") return answer(200, trackPicks[titleId] ?: trackPicksOf())
        keepTracksAnswer?.let { return it(asked) }
        val sent = asked.json
        val picks = trackPicksOf(
            sent.optString("audioTrackId").ifEmpty { null },
            sent.optString("subtitleTrackId").ifEmpty { null },
            sent.optBoolean("subtitlesOff"),
        )
        trackPicks[titleId] = picks
        return answer(200, picks)
    }

    // The playback's link for the nth Play: a path inside its own folder, 43 characters of secret.
    fun linkPath(number: Int, delivery: String = "file"): String {
        val name = if (delivery == "hls") "main.m3u8" else "film.mkv"
        return "${folderPath(number)}$name"
    }

    fun folderPath(number: Int) = "/api/stream/v1/playbacks/${"q".repeat(41)}${"%02d".format(number)}/"

    private fun identity(): String =
        """{"release":"$release","service":"jellyscale","versions":[{"operations":["identity","contract"],""" +
            """"version":"v1"}]}"""

    // The picked subtitle as WebVTT in the playback's own folder.
    private fun subtitlesOf(asked: Sent, folder: String): String {
        subtitles?.let { return it(asked, folder) }
        val picked = subtitlesNamed(asked) ?: return "[]"
        return """[{"delivery":"webvtt","fileOrder":null,"link":"${folder}subtitles/selected.vtt","reason":null,""" +
            """"trackId":"$picked"}]"""
    }

    private fun subtitlesNamed(asked: Sent): String? {
        if (leavesSubtitlesOut?.invoke(asked) == true) return null
        return asked.subtitleTrackId ?: namesSubtitles?.invoke(asked)
    }

    fun playbackId(number: Int) = "0b6f3c1e-2d4a-4e8b-9c7d-5a1f2e3d4c%02d".format(number)

    private fun playback(asked: Sent): String {
        val number = playbacks.incrementAndGet()
        profiles.started(playbackId(number), asked)
        val startMs = asked.json.optLong("startMs", placeMs)
        val titleId = asked.json.getString("titleId")
        val played = sound?.invoke(asked) ?: PlayedSound(delivery, "[]")
        val how = if (played.delivery == "hls") "converted" else "as-it-is"
        val pictureWay = pictureSent?.invoke(asked) ?: "as-it-is"
        val named = asked.audioTrackId ?: namesAudio?.invoke(asked)
        val wishes = subtitleWishes?.invoke(asked)?.takeIf { asked.subtitleTrackId == null }
            ?.let { ""","subtitleWishes":$it""" }.orEmpty()
        val picked = named?.let { ""","selectedAudioTrackId":"$it"""" }.orEmpty() +
            subtitlesNamed(asked)?.let { ""","selectedSubtitleTrackId":"$it"""" }.orEmpty() + wishes
        val kept = keptChoice?.invoke(asked)?.let { ""","keptChoice":$it""" }.orEmpty()
        val container = if (simpler) "" else """"container":{"sent":"$how"},"""
        val streamStart = streamStartMs?.let { ""","streamStartMs":${it(number)}""" }.orEmpty()
        val version = versionOf?.invoke(number) ?: "7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69"
        return """{"audio":${played.audio},"chosen":null,"delivery":"${played.delivery}","endsAfterSilenceMs":120000,""" +
            """"fileStartMs":0$streamStart,"how":{"as":"$how",$container"picture":{"codec":"h264","hdr":"sdr",""" +
            """"height":${pictureSize.second},"sent":"$pictureWay","shown":"${rangeSent(asked)}","width":${pictureSize.first}},"sound":${played.sound},"why":$why},""" +
            """"id":"${playbackId(number)}","lengthMs":5712000,"link":"${linkPath(number, played.delivery)}",""" +
            """"mimeType":"$mimeType","reportEveryMs":$reportEveryMs,"startMs":$startMs,""" +
            """"subtitles":${subtitlesOf(asked, folderPath(number))},""" +
            """"titleId":"$titleId","versionId":"$version"$picked$kept}"""
    }

    private fun catalog(path: String, query: Map<String, String>): MockResponse {
        films?.takeIf { path == "/api/v1/films" }?.let { return answer(200, it) }
        shows?.takeIf { path == "/api/v1/shows" }?.let { return answer(200, it) }
        return when (val example = examples.get(path, query)) {
            is ServerAnswer.Answer -> {
                val rewrite = titles?.takeIf { path.startsWith("/api/v1/titles/") }
                answer(example.status, rewrite?.invoke(example.body) ?: example.body)
            }
            ServerAnswer.NoAnswer -> answer(404, """{"action":"check-address","reason":"unknown-address","service":"jellyscale"}""")
        }
    }

    private fun started(): String {
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val expires = format.format(Date(System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(10)))
        return """{"approveAt":"http://127.0.0.1/tv","code":"BDFG-HJKL","expiresAt":"$expires","pollAfter":1}"""
    }

    private fun approved(credential: String) =
        """{"credential":"$credential","device":{"app":"android-tv","current":true,""" +
            """"id":"5eb97db7-0e14-4f7e-a883-38f7173f875f","lastUsedAt":"2026-12-04T18:04:11Z","name":"Test TV",""" +
            """"signedInAt":"2026-12-04T18:04:11Z"}}"""
}

// getTitlePlayability's answer: an entry for each version named, playable or refused as the server words it.
internal fun playabilityOf(vararg versions: Pair<String, Boolean>): MockResponse {
    val refusal = ",\"reason\":\"device-cannot-play\",\"action\":\"choose-another\""
    val entries = versions.map { (id, playable) ->
        """{"id":"$id","playableHere":{"playable":$playable${if (playable) "" else refusal}}}"""
    }
    return answer(200, """{"versions":$entries}""")
}

// What is kept for a title, as the server answers it.
internal fun trackPicksOf(audio: String? = null, subtitles: String? = null, off: Boolean = false): String {
    fun named(id: String?) = id?.let { "\"$it\"" }
    return """{"audioTrackId":${named(audio)},"subtitleTrackId":${named(subtitles)},"subtitlesOff":$off}"""
}

// The example film's first version, the 4K one.
internal const val FIRST_VERSION_ID = "7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69"

// The example film's second version, which the example has failed, ready as a 1080p one.
internal const val SECOND_VERSION_ID = "c4e6a8b0-2d4f-4a6c-8e0a-2c4e6a8b0d1f"

internal fun withASecondVersionReady(body: String): String {
    val title = JSONObject(body)
    if (title.getString("kind") != "film") return body
    val versions = title.getJSONArray("versions")
    val first = versions.getJSONObject(0)
    val second = versions.getJSONObject(1)
    second.put("state", "ready")
    second.remove("reason")
    second.put("lengthMs", first.get("lengthMs"))
    second.put("tracks", first.get("tracks"))
    second.put("chapters", first.get("chapters"))
    second.put("picture", JSONObject().put("codec", "h264").put("hdr", "sdr").put("height", 1080).put("width", 1920))
    return title.toString()
}

internal const val ONE_CUE = "WEBVTT\n\n00:01.000 --> 00:03.000\nThe mast is down.\n"

private fun queryOf(request: RecordedRequest): Map<String, String> =
    request.url.queryParameterNames.associateWith { request.url.queryParameter(it).orEmpty() }

private const val DEFAULT_DEVICES =
    """{"devices":[{"app":"android-tv","current":true,"id":"5eb97db7-0e14-4f7e-a883-38f7173f875f",""" +
    """"lastUsedAt":"2026-12-04T18:04:11Z","name":"Test TV","signedInAt":"2026-12-04T18:04:11Z"}]}"""

internal fun answer(status: Int, body: String): MockResponse =
    MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build()

internal fun empty(status: Int): MockResponse = MockResponse.Builder().code(status).build()

// An answer that comes only after `SLOW_ANSWER_MS`, far longer than a report's cadence.
internal const val SLOW_ANSWER_MS = 10_000L

internal fun slow(): MockResponse = MockResponse.Builder().code(204).headersDelay(SLOW_ANSWER_MS, TimeUnit.MILLISECONDS).build()

// An answer that begins and then trickles a byte at a time: no single read waits long enough to time out, so only the
// report's own call limit can end it.
internal fun trickling(): MockResponse =
    MockResponse.Builder().code(200).body("x".repeat(80)).throttleBody(1, 15, TimeUnit.SECONDS).build()

// Octave signed in to the jellyscale above through Session's real sign-in, showing its titles and playing their films.
internal class ServerPlaybackApp : Application(), SignInOwner, LibraryOwner {
    val jellyscale = PlaybackJellyscale()
    val server = MockWebServer().apply {
        dispatcher = jellyscale
        start(InetAddress.getByName("127.0.0.1"), 0)
    }
    override val signIns = SignIns()

    override val signIn = ScriptedSignIn()

    override val account = Account(signIns)

    // Every picture asked for, by its name; none comes.
    val picturesAsked = CopyOnWriteArrayList<String>()

    override val library = CatalogLibrary(
        Catalog(SignedInCall(signIns)),
        Plays.FromServer(signIns),
        posters = PictureSource { name ->
            picturesAsked += name
            Fetched.Missing
        },
    )

    override fun onCreate() {
        super.onCreate()
        disableTouchMode()
    }

    // The address the server listens on, as the player's links begin. Its URL names "localhost", which may reach
    // another program here first.
    val origin: String get() = "http://127.0.0.1:${server.port}"

    fun signInToServer() {
        val address = (ServerAddress.parse("$origin/") as ParsedAddress.NeedsWarning).address
        runBlocking {
            withTimeout(TimeUnit.SECONDS.toMillis(10)) {
                ApprovalSignIn("Test TV", signIns).signIn(address).first { it == SignInState.SignedIn }
            }
        }
    }
}
