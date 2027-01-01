package dev.octave.player

import android.net.Uri
import android.view.Display
import android.view.Display.HdrCapabilities
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Authenticator
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDisplay
import org.robolectric.shadows.ShadowLog

private const val SECRET = "canary-5f3a9c"

// Sound only: Robolectric has no video decoder, and raw PCM needs none.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlaybackTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val server = MockWebServer()
    private val elsewhere = MockWebServer()
    private val seen = mutableListOf<PlayerState>()
    private lateinit var player: VideoPlayer

    // Each request the player makes, counted before it goes out.
    private val requests = AtomicInteger()

    // A careless app client: it follows redirects, answers challenges and holds a cookie.
    private val client = OkHttpClient.Builder()
        .addInterceptor { chain ->
            requests.incrementAndGet()
            chain.proceed(chain.request())
        }
        .followRedirects(true)
        .authenticator(Authenticator { _, response -> response.request.newBuilder().header("Authorization", "Bearer x").build() })
        .cookieJar(object : CookieJar {
            override fun loadForRequest(url: HttpUrl) = listOf(Cookie.Builder().name("session").value("x").domain(url.host).build())

            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
        })
        .build()

    @Before
    fun start() {
        server.start()
        elsewhere.start()
        player = VideoPlayer(RuntimeEnvironment.getApplication(), client)
        player.setListener { seen += it }
    }

    @After
    fun stop() {
        player.release()
        server.close()
        elsewhere.close()
    }

    @Test
    fun playsAnOriginalFileFromTheStartPositionToItsEnd() {
        // Twice: the file is read again to start part way in.
        repeat(2) { server.enqueue(file(wav(seconds = 3))) }

        player.load(Media(link("/film.wav"), startPositionMs = 2_000))
        waitUntil { player.state.phase == PlayerPhase.ENDED }

        val ready = seen.first { it.phase == PlayerPhase.READY }
        assertEquals(3_000L, ready.durationMs)
        assertTrue(ready.playWhenReady)
        assertNull(ready.pictureAspectRatio)
        assertTrue(player.positionMs() >= 2_000)
        assertNull(server.takeRequest().headers["Cookie"])
    }

    // A converted stream as the server sends it: a multivariant playlist, with EXT-X-START where the server
    // writes it, naming one stream's playlist in its own folder, with an init segment and fragmented-MP4
    // segments (raw sound, which this test's device can decode). Every request goes to the link's folder on
    // the one origin, with no credential.
    @Test
    fun startsSeeksAndEndsAnHlsPlaylist() {
        val answers = HlsAnswers()
        serveHls(answers)

        // Media3 reads no EXT-X-START from a multivariant playlist, so the place the app asks for is where
        // playback stands at its first ready, before it advances.
        assertEquals(2_000L, positionAtFirstReady(Media(hlsLink(), startPositionMs = 2_000)))
        assertTrue(player.state.durationMs in 2_900L..3_100L)

        player.seekTo(500)
        waitUntil { player.positionMs() == 500L }

        player.play()
        waitUntil { player.state.phase == PlayerPhase.ENDED }
        assertTrue(player.positionMs() >= 2_900)

        // The app asks for the same place the server's EXT-X-START names.
        assertEquals(1_000L, positionAtFirstReady(Media(hlsLink(), startPositionMs = 1_000)))

        val folder = "/media/api/stream/v1/playbacks/$SECRET/"
        val paths = answers.asked.map { it.url.encodedPath }
        assertTrue(paths.any { it.endsWith("/main.m3u8") })
        assertTrue(paths.any { it.endsWith("/stream/index.m3u8") })
        assertTrue(paths.any { it.endsWith("/stream/init.mp4") })
        assertTrue(paths.any { it.contains("/stream/seg") })
        assertTrue(paths.all { it.startsWith(folder) })
        assertTrue(answers.asked.all { it.headers["Cookie"] == null && it.headers["Authorization"] == null })
    }

    // A playlist naming a segment outside its folder: the segment is never requested and playback fails.
    @Test
    fun aSegmentOutsideThePlaylistsFolderIsNeverRequested() {
        val answers = HlsAnswers().apply { segOutside = true }
        serveHls(answers)

        player.load(Media(hlsLink()))
        waitUntil { player.state.phase == PlayerPhase.FAILED }

        val paths = answers.asked.map { it.url.encodedPath }
        assertTrue(paths.any { it.endsWith("/main.m3u8") })
        assertTrue(paths.any { it.endsWith("/stream/index.m3u8") })
        assertTrue(paths.none { it.contains("outside") })
    }

    // A segment still being made is answered with Retry-After: the player waits for it, then asks again.
    @Test
    fun aSegmentNotReadyYetIsRetriedAfterTheServersRetryAfter() {
        val answers = HlsAnswers().apply { seg000BusyTimes = 1 }
        serveHls(answers)

        player.load(Media(hlsLink()))
        waitUntil { player.state.phase == PlayerPhase.ENDED }

        assertTrue(answers.seg000AskedAt.size >= 2)
    }

    // While a segment is still being made, the player says so and that it is still fetching, through each wait to ask
    // again; once the segment comes, nothing is wrong any more.
    @Test
    fun aSegmentStillBeingMadeSaysTheServerIsNotReadyWhileThePlayerKeepsFetching() {
        // More than Media3's own count of tries: the player waits on, and the watchdog alone says when to stop.
        val answers = HlsAnswers().apply { seg000BusyTimes = 6 }
        serveHls(answers)

        player.load(Media(hlsLink()))
        waitUntil { player.state.phase == PlayerPhase.ENDED }

        val notReady = seen.filter { it.loadTrouble == LoadTrouble.NOT_READY }
        assertTrue(answers.seg000AskedAt.size >= 7)
        assertTrue(seen.none { it.phase == PlayerPhase.FAILED })
        assertTrue(notReady.isNotEmpty())
        assertTrue(notReady.all { it.loading })
        assertNull(player.state.loadTrouble)
    }

    // The delay itself: the policy answers the server's Retry-After, 1 s here. (This test device's clock is
    // virtual, so the wait above is measured in frames of it, not in real time.)
    @Test
    fun theRetryDelayHonorsTheServersRetryAfter() {
        assertEquals(1_000L, FinalRefusals.getRetryDelayMsFor(busyAnswer("1")))
    }

    // A Retry-After that is neither a count of seconds nor a date falls back to Media3's own delay.
    @Test
    fun aRetryAfterThatIsNoDateFallsBackToMedia3sDelay() {
        for (value in listOf("Tue, 99 Foo 2026 25:00:00 GMT", "soon")) {
            assertEquals(value, media3Delay(), FinalRefusals.getRetryDelayMsFor(busyAnswer(value)))
        }
    }

    // A count of seconds that is negative, longer than a minute, or too long to count falls back to Media3's
    // own delay.
    @Test
    fun aRetryAfterOutOfRangeFallsBackToMedia3sDelay() {
        for (value in listOf("-5", "61", "9223372036854775", "99999999999999999", "99999999999999999999")) {
            assertEquals(value, media3Delay(), FinalRefusals.getRetryDelayMsFor(busyAnswer(value)))
        }
        assertEquals(60_000L, FinalRefusals.getRetryDelayMsFor(busyAnswer("60")))
    }

    // A redirect, or a refusal that asking again won't change, is final; a request that timed out or came too often is
    // asked again; and no count of tries ends the asking.
    @Test
    fun onlyAnAnswerThatCanChangeIsAskedAgain() {
        for (code in listOf(302, 401, 403, 404, 410)) {
            assertEquals(code.toString(), C.TIME_UNSET, FinalRefusals.getRetryDelayMsFor(refusal(code)))
        }
        for (code in listOf(408, 429, 500)) {
            assertTrue(code.toString(), FinalRefusals.getRetryDelayMsFor(refusal(code)) > 0)
        }
        assertEquals(Int.MAX_VALUE, FinalRefusals.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA))
    }

    private fun refusal(code: Int): LoadErrorHandlingPolicy.LoadErrorInfo {
        val spec = DataSpec(Uri.parse("http://127.0.0.1/film/seg000.m4s"))
        val refused = HttpDataSource.InvalidResponseCodeException(code, "refused", IOException(), emptyMap(), spec, ByteArray(0))
        return LoadErrorHandlingPolicy.LoadErrorInfo(LoadEventInfo(1, spec, 0), MediaLoadData(C.DATA_TYPE_MEDIA), refused, 3)
    }

    // Media3's own delay for the busy answer below: more than nothing, so a delay cut to nothing is told apart.
    private fun media3Delay(): Long {
        val delay = DefaultLoadErrorHandlingPolicy().getRetryDelayMsFor(busyAnswer("1"))
        assertTrue(delay > 0)
        return delay
    }

    // A segment answered as busy, on its third try, so Media3's own delay is more than nothing.
    private fun busyAnswer(retryAfter: String): LoadErrorHandlingPolicy.LoadErrorInfo {
        val spec = DataSpec(Uri.parse("http://127.0.0.1/film/seg000.m4s"))
        val busy = HttpDataSource.InvalidResponseCodeException(
            503, "busy", IOException(), mapOf("retry-after" to listOf(retryAfter)), spec, ByteArray(0),
        )
        return LoadErrorHandlingPolicy.LoadErrorInfo(LoadEventInfo(1, spec, 0), MediaLoadData(C.DATA_TYPE_MEDIA), busy, 3)
    }

    @Test
    fun aMissingSegmentFailsThePlayback() {
        val answers = HlsAnswers().apply { missingSegment = "seg001.m4s" }
        serveHls(answers)

        player.load(Media(hlsLink()))
        waitUntil { player.state.phase == PlayerPhase.FAILED }

        assertEquals(PlayerFailure.SOURCE, player.state.failure)
    }

    // Loads paused and answers where the player stands the first time it is ready.
    // Known from the load on, before anything of the picture is.
    @Test
    @Config(sdk = [24, 36])
    fun saysFromTheLoadWhetherTheScreenShowsHdr() {
        val film = Media(link("/film.wav"))
        player.load(film)
        assertFalse(player.state.screenShowsHdr)

        shadowOf(ShadowDisplay.getDefaultDisplay())
            .setDisplayHdrCapabilities(Display.DEFAULT_DISPLAY, 1000f, 500f, 0.1f, HdrCapabilities.HDR_TYPE_HLG)
        player.load(film)
        assertTrue(player.state.screenShowsHdr)
    }

    private fun positionAtFirstReady(media: Media): Long {
        var firstReadyAt: Long? = null
        player.setListener { state ->
            seen += state
            if (firstReadyAt == null && state.phase == PlayerPhase.READY) firstReadyAt = player.positionMs()
        }
        player.load(media)
        player.pause()
        waitUntil { firstReadyAt != null }
        player.setListener { seen += it }
        return checkNotNull(firstReadyAt)
    }

    private fun hlsLink() = link("/api/stream/v1/playbacks/$SECRET/main.m3u8")

    // The fixture's server: playlists and segments from the test resources, as each test shapes them.
    private fun serveHls(answers: HlsAnswers) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                answers.asked += request
                val path = request.url.encodedPath
                val name = path.substringAfterLast('/')
                if (name == answers.missingSegment) return MockResponse.Builder().code(404).build()
                if (name == "seg000.m4s") {
                    answers.seg000AskedAt += System.nanoTime()
                    if (answers.seg000AskedAt.size <= answers.seg000BusyTimes) {
                        return MockResponse.Builder().code(503).addHeader("Retry-After", "1").build()
                    }
                }
                val resource = when {
                    path.endsWith("/main.m3u8") -> "/hls/main.m3u8"
                    path.endsWith("/stream/index.m3u8") -> "/hls/stream/index.m3u8"
                    path.endsWith("/stream/init.mp4") -> "/hls/stream/init.mp4"
                    path.contains("/stream/seg") -> "/hls/stream/$name"
                    else -> return MockResponse.Builder().code(404).build()
                }
                var bytes = javaClass.getResourceAsStream(resource)?.readBytes()
                    ?: return MockResponse.Builder().code(404).build()
                if (answers.segOutside && resource.endsWith("index.m3u8")) {
                    bytes = String(bytes).replace("seg000.m4s", "/outside/seg000.m4s").toByteArray()
                }
                return MockResponse.Builder().body(Buffer().write(bytes)).build()
            }
        }
    }

    @Test
    fun pausesSeeksAndResumesALocalFile() {
        val local = folder.newFile("film.wav")
        local.writeBytes(wav(seconds = 10))

        player.load(Media(Uri.fromFile(local).toString()))
        player.pause()
        waitUntil { player.state.phase == PlayerPhase.READY }
        player.seekTo(4_000)
        waitUntil { player.state.phase == PlayerPhase.READY }
        assertFalse(player.state.playWhenReady)
        assertEquals(4_000L, player.positionMs())

        player.play()
        waitUntil { player.positionMs() > 4_000 }
    }

    // How far the film is loaded is read as it plays; once released the player is not asked, and says 0.
    @Test
    fun readsHowFarALocalFileIsLoadedUntilReleased() {
        val local = folder.newFile("film.wav")
        local.writeBytes(wav(seconds = 3))

        player.load(Media(Uri.fromFile(local).toString()))
        player.pause()
        waitUntil { player.state.phase == PlayerPhase.READY }
        waitUntil { player.bufferedMs() > 0 }

        player.release()
        assertEquals(0L, player.bufferedMs())
    }

    @Test
    fun followsNoRedirectAndDoesNotAskAgain() {
        elsewhere.enqueue(file(wav(seconds = 1)))
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", elsewhere.url("/film.wav").toString()).build())

        player.load(Media(link("/film.wav")))
        waitUntil { player.state.phase == PlayerPhase.FAILED }

        assertEquals(PlayerFailure.SOURCE, player.state.failure)
        assertEquals(1, server.requestCount)
        assertEquals(0, elsewhere.requestCount)
    }

    @Test
    fun answersNoAuthenticationChallenge() {
        server.enqueue(MockResponse.Builder().code(401).addHeader("WWW-Authenticate", "Bearer").build())

        player.load(Media(link("/film.wav")))
        waitUntil { player.state.phase == PlayerPhase.FAILED }

        assertEquals(PlayerFailure.SOURCE, player.state.failure)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aNewLoadDropsTheLastEndOrFailureAtOnce() {
        server.enqueue(file(wav(seconds = 1)))
        server.enqueue(file(wav(seconds = 1)))
        player.load(Media(link("/film.wav")))
        waitUntil { player.state.phase == PlayerPhase.ENDED }

        player.load(Media("rtmp://example.invalid/film"))
        assertEquals(PlayerPhase.FAILED, player.state.phase)
        assertFalse(player.state.soundFailed)

        player.load(Media(link("/film.wav")))
        assertEquals(PlayerPhase.BUFFERING, player.state.phase)
        assertNull(player.state.failure)
        assertEquals(player.state, seen.last())

        waitUntil { player.state.phase == PlayerPhase.ENDED }
        player.load(Media(link("/film.wav")))
        assertEquals(PlayerPhase.BUFFERING, player.state.phase)
    }

    @Test
    fun reportsSoundTheDeviceCannotDecode() {
        server.enqueue(file(wav(seconds = 1, format = WAV_A_LAW)))

        player.load(Media(link("/film.wav")))
        waitUntil { player.state.phase == PlayerPhase.FAILED }

        assertEquals(PlayerFailure.DECODER_UNAVAILABLE, player.state.failure)
        assertTrue(player.state.soundFailed)
        assertFalse(player.state.playWhenReady)
    }

    @Test
    fun aFailureKeepsTheLinkOutOfTheLogAndTheNextLoadPlays() {
        server.enqueue(file(ByteArray(4_096) { 7 }))
        server.enqueue(file(wav(seconds = 1)))

        player.load(Media(link("/broken.wav")))
        waitUntil { player.state.phase == PlayerPhase.FAILED }
        assertEquals(PlayerFailure.MALFORMED_MEDIA, player.state.failure)

        player.load(Media(link("/film.wav")))
        waitUntil { player.state.phase == PlayerPhase.ENDED }
        assertNull(player.state.failure)

        val logged = ShadowLog.getLogs().joinToString("\n") { "${it.tag} ${it.msg} ${it.throwable?.stackTraceToString()}" }
        assertFalse(logged.contains(SECRET))
        assertFalse(Media(link("/film.wav")).toString().contains(SECRET))
    }

    // A server that never answers is asked again and again, each try saying so, past Media3's own count of tries:
    // the player never gives up by itself, and the watchdog says when the film has waited too long.
    @Test
    fun anUnreachableServerIsAskedAgainSayingItNeverAnswered() {
        val unreachable = link("/film.wav")
        server.close()

        player.load(Media(unreachable))
        waitUntil { requests.get() >= 6 }

        assertTrue(seen.none { it.phase == PlayerPhase.FAILED })
        assertEquals(LoadTrouble.NO_ANSWER, player.state.loadTrouble)
        assertTrue(player.state.loading)
    }

    // A server that answers something other than not ready says nothing of why.
    @Test
    fun anAnswerOtherThanNotReadyShowsNoTrouble() {
        val spec = DataSpec(Uri.parse("http://127.0.0.1/film/seg000.m4s"))
        val busyWithoutWait = HttpDataSource.InvalidResponseCodeException(503, "busy", IOException(), emptyMap(), spec, ByteArray(0))
        val gone = HttpDataSource.InvalidResponseCodeException(410, "gone", IOException(), emptyMap(), spec, ByteArray(0))

        assertNull(troubleOf(busyWithoutWait))
        assertNull(troubleOf(gone))
        assertNull(troubleOf(IOException("malformed")))
        val refusedCertificate = HttpDataSource.HttpDataSourceException.createForIOException(
            SSLHandshakeException("certificate refused"), spec, HttpDataSource.HttpDataSourceException.TYPE_OPEN,
        )
        assertNull(troubleOf(refusedCertificate))
    }

    // The film waits on its picture and sound: a subtitle's answer, or a playlist coming in, keeps what they showed.
    @Test
    fun onlyTheFilmsOwnLoadsSayWhyItWaits() {
        val spec = DataSpec(Uri.parse("http://127.0.0.1/film/seg000.m4s"))
        val busy = HttpDataSource.InvalidResponseCodeException(
            503, "busy", IOException(), mapOf("Retry-After" to listOf("1")), spec, ByteArray(0),
        )
        val picture = MediaLoadData(C.DATA_TYPE_MEDIA, C.TRACK_TYPE_VIDEO, null, C.SELECTION_REASON_UNKNOWN, null, 0, 1_000)
        val subtitle = MediaLoadData(C.DATA_TYPE_MEDIA, C.TRACK_TYPE_TEXT, null, C.SELECTION_REASON_UNKNOWN, null, 0, 1_000)
        val playlist = MediaLoadData(C.DATA_TYPE_MANIFEST)

        assertEquals(LoadTrouble.NOT_READY, troubleAfterFailed(null, picture, busy))
        assertEquals(LoadTrouble.NOT_READY, troubleAfterFailed(LoadTrouble.NOT_READY, subtitle, IOException("gone")))
        assertEquals(LoadTrouble.NOT_READY, troubleAfterLoaded(LoadTrouble.NOT_READY, subtitle))
        assertEquals(LoadTrouble.NOT_READY, troubleAfterLoaded(LoadTrouble.NOT_READY, playlist))
        assertNull(troubleAfterLoaded(LoadTrouble.NOT_READY, picture))
    }

    // A playlist that fails says nothing of why the film waits: it neither replaces what the film's own loads showed
    // nor clears it.
    @Test
    fun aFailedPlaylistKeepsWhatTheFilmsOwnLoadsShowed() {
        val spec = DataSpec(Uri.parse("http://127.0.0.1/film/main.m3u8"))
        val noAnswer = HttpDataSource.HttpDataSourceException(
            spec,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            HttpDataSource.HttpDataSourceException.TYPE_OPEN,
        )
        val playlist = MediaLoadData(C.DATA_TYPE_MANIFEST)

        assertEquals(LoadTrouble.NOT_READY, troubleAfterFailed(LoadTrouble.NOT_READY, playlist, noAnswer))
        assertEquals(LoadTrouble.NO_ANSWER, troubleAfterFailed(LoadTrouble.NO_ANSWER, playlist, IOException("malformed")))
        assertNull(troubleAfterFailed(null, playlist, noAnswer))
    }

    @Test
    fun refusesAnyOtherKindOfLink() {
        player.load(Media("rtmp://example.invalid/$SECRET"))

        assertEquals(PlayerFailure.UNSUPPORTED, player.state.failure)
        assertEquals(PlayerPhase.FAILED, seen.last().phase)
    }

    // Inside a folder, as a media link must be for the player to guard what it reads.
    private fun link(path: String) = server.url("/media$path?key=$SECRET").toString()

    private fun file(bytes: ByteArray) = MockResponse.Builder().body(Buffer().write(bytes)).build()

    private fun waitUntil(condition: () -> Boolean) = waitUntil(player, condition = condition)
}

// What the HLS fixture's server was asked, and how it answers, as each test sets it. The server's thread adds to the
// lists while a test reads them.
private class HlsAnswers {
    val asked: MutableList<RecordedRequest> = CopyOnWriteArrayList()
    val seg000AskedAt: MutableList<Long> = CopyOnWriteArrayList()
    var seg000BusyTimes = 0
    var segOutside = false
    var missingSegment: String? = null
}
