package dev.octave.tv

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import dev.octave.session.ApprovalSignIn
import dev.octave.session.ParsedAddress
import dev.octave.session.ServerAddress
import dev.octave.session.SignIns
import dev.octave.session.SignInState
import dev.octave.session.SignedInServer
import dev.octave.tv.library.KeptPictures
import dev.octave.tv.library.ServerPictures
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.FETCH_AT_ONCE
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.pictures.Pictures
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val POSTER = "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/q8bVb0d2mJx4Lk1nT7pZcA3sR9yE6uWf0hG2jK5oN1M"
private const val WIDE = "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/wide/M1No5Kj2Gh0fWu6Ey9Rs3AcZp7Tn1kL4xJm2d0bVb8q"
private const val STILL = "/api/stream/v1/pictures/9a1c2e4f-6b7d-4c88-9d3e-2f4a6b8c0d12/still/AtVrTl4sY_NAkBYy3mjM9dP9bzbVPE5mKYoKaSVyOro"
private const val POSTER_IN_ITS_FOLDER = "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/poster/q8bVb0d2mJx4Lk1nT7pZcA3sR9yE6uWf0hG2jK5oN1M"
private const val FIFTH_POSTER = "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/k9M1No5Kj2Gh0fWu6Ey9Rs3AcZp7Tn1kL4xJm2d0bVb"
private const val OTHER_POSTER = "/api/stream/v1/pictures/0d8c3a52-7b1e-4a4c-9c2f-6f1b2a9d4e11/Vn3Kp8sQ1xD7cF0bH4mJ2wL9tR6yA5eG1uZ3iO8kN0E"
private const val WAIT_SECONDS = 10L
private const val BLUE = 0xff2f6fd0.toInt()
private const val STALL_SECONDS = 60L
private const val WANTED_FOR_MS = 300L
private const val STOPS_WITHIN_MS = 5_000L

// The largest picture the TV keeps, and how much of one the server sends at a time.
private const val LARGEST_PICTURE_BYTES = 4 * 1024 * 1024
private const val CHUNK_BYTES = 64 * 1024

// OkHttp sends at most five requests to one server at once.
private const val MORE_THAN_ONE_SERVER_TAKES = 6

// Posters from the server the TV is signed in to: the TV signs in by approval to a server on this computer, which
// then answers its posters as each test needs.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ServerPicturesTest {
    private val server = MockWebServer()
    private val jellyscale = PosterServer()
    private val signIns = SignIns()
    private val kept = KeptPictures(signIns, RuntimeEnvironment.getApplication().cacheDir.resolve("pictures"))
    private val pictures = ServerPictures(signIns, kept)

    @Before
    fun start() {
        server.dispatcher = jellyscale
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    @After
    fun stop() {
        jellyscale.release.countDown()
        server.close()
    }

    @Test
    fun aPosterLoadsFromTheSignedInServerWithoutTheCredential() {
        signIn()

        val fetched = fetch(POSTER)

        assertTrue((fetched as Fetched.Bytes).bytes.isNotEmpty())
        val asked = jellyscale.posters.single()
        assertEquals(POSTER, asked.path)
        assertNull(asked.authorization)
    }

    // Too busy, unavailable and failed all say to try again; any other refusal, or an answer that isn't one, is no
    // picture.
    @Test
    fun whatTheServerSaysToTryAgainIsToldApartFromNoPicture() {
        signIn()
        val later = listOf(429 to "too-busy", 503 to "unavailable", 500 to "failed")
        later.forEach { (status, reason) ->
            jellyscale.answer = { _ -> json(status, """{"action":"retry","reason":"$reason","service":"jellyscale"}""") }
            assertEquals(reason, Fetched.Later, fetch(POSTER))
        }

        jellyscale.answer = { _ -> json(404, """{"action":"reload","reason":"picture-not-found","service":"jellyscale"}""") }
        assertEquals(Fetched.Missing, fetch(POSTER))
        jellyscale.answer = { _ -> json(503, "Service Unavailable") }
        assertEquals(Fetched.Missing, fetch(POSTER))
    }

    // The server takes the request and sends nothing: a poster no longer wanted stops at once, its request with it,
    // not when the answer's wait runs out. More stalled than one server is sent at once, and the next still loads.
    @Test
    fun aStalledPosterStopsAtOnceWhenNoLongerWanted() {
        signIn()
        val stall = stalled()
        jellyscale.answer = { if (it == OTHER_POSTER) picture() else stall(it) }

        repeat(MORE_THAN_ONE_SERVER_TAKES) {
            val started = System.nanoTime()
            val fetched = runBlocking { withTimeoutOrNull(WANTED_FOR_MS) { pictures.fetch(POSTER) } }

            assertNull(fetched)
            val tookMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
            assertTrue("took $tookMs ms", tookMs < STOPS_WITHIN_MS)
        }
        val next = runBlocking { withTimeoutOrNull(STOPS_WITHIN_MS) { pictures.fetch(OTHER_POSTER) } }
        assertTrue("$next", next is Fetched.Bytes)
    }

    // Five distinct stalled posters hold every place; once their cards are gone, the next poster loads.
    @Test
    fun postersNoLongerWantedGiveUpTheirPlaces() {
        signIn()
        val allStalled = CountDownLatch(FETCH_AT_ONCE)
        val stall = stalled()
        jellyscale.answer = {
            if (it == OTHER_POSTER) picture()
            else {
                allStalled.countDown()
                stall(it)
            }
        }
        val stalledNames = listOf(POSTER, POSTER_IN_ITS_FOLDER, WIDE, STILL, FIFTH_POSTER)

        runBlocking {
            val gone = stalledNames.map { name ->
                launch(Dispatchers.IO) { Pictures.load(pictures, DrawnPicture(name, 200, 300)) }
            }
            assertTrue(allStalled.await(WAIT_SECONDS, TimeUnit.SECONDS))
            gone.forEach { it.cancelAndJoin() }

            val loaded = withTimeoutOrNull(STOPS_WITHIN_MS) { Pictures.load(pictures, DrawnPicture(OTHER_POSTER, 200, 300)) }
            assertEquals(200, loaded?.width)
        }
    }

    private fun stalled(): (String) -> MockResponse = {
        jellyscale.stalledAsked.countDown()
        jellyscale.release.await(STALL_SECONDS, TimeUnit.SECONDS)
        picture()
    }

    @Test
    fun aRedirectIsNeverFollowed() {
        signIn()
        jellyscale.answer = { _ -> MockResponse.Builder().code(302).addHeader("Location", OTHER_POSTER).build() }

        assertEquals(Fetched.Missing, fetch(POSTER))
        assertEquals(listOf(POSTER), jellyscale.posters.map { it.path })
    }

    // A wide picture's path loads as a poster's does.
    @Test
    fun aWidePicturesPathLoadsFromTheSignedInServer() {
        signIn()

        val fetched = fetch(WIDE)

        assertTrue((fetched as Fetched.Bytes).bytes.isNotEmpty())
        val asked = jellyscale.posters.single()
        assertEquals(WIDE, asked.path)
        assertNull(asked.authorization)
    }

    // An episode still's path loads as a wide picture's does, without the credential.
    @Test
    fun aStillsPathLoadsFromTheSignedInServer() {
        signIn()

        val fetched = fetch(STILL)

        assertTrue((fetched as Fetched.Bytes).bytes.isNotEmpty())
        val asked = jellyscale.posters.single()
        assertEquals(STILL, asked.path)
        assertNull(asked.authorization)
    }

    @Test
    fun aPosterUnderItsOwnFolderLoadsFromTheSignedInServer() {
        signIn()

        val fetched = fetch(POSTER_IN_ITS_FOLDER)

        assertTrue((fetched as Fetched.Bytes).bytes.isNotEmpty())
        val asked = jellyscale.posters.single()
        assertEquals(POSTER_IN_ITS_FOLDER, asked.path)
        assertNull(asked.authorization)
    }

    // A still is drawn at the size its tile gives it, never larger: the contract publishes no still dimensions.
    @Test
    fun aStillDrawsNoLargerThanTheEpisodeTile() {
        signIn()

        val drawn = checkNotNull(runBlocking { Pictures.load(pictures, DrawnPicture(STILL, 400, 152)) })

        assertTrue("drew ${drawn.width} by ${drawn.height}", drawn.width <= 400 && drawn.height <= 152)
    }

    // A still past the largest picture is not kept, as any picture.
    @Test
    fun aStillTooLargeToHoldIsNotKept() {
        signIn()
        jellyscale.answer = { _ ->
            MockResponse.Builder().code(200).addHeader("Content-Type", "image/jpeg")
                .chunkedBody(Buffer().write(ByteArray(LARGEST_PICTURE_BYTES + 1)), CHUNK_BYTES).build()
        }

        assertEquals(Fetched.Missing, fetch(STILL))
    }

    // Only a picture's path is ever asked for, and only on the signed-in server.
    @Test
    fun anythingButAPicturesPathIsNeverAsked() {
        signIn()
        val notPictures = listOf(
            "/api/v1/films",
            "https://elsewhere.example/api/stream/v1/pictures/5eb97db7/q8bVb0d2mJx4Lk1nT7pZcA3sR9yE6uWf0hG2jK5oN1M",
            "//elsewhere.example$POSTER",
            "/api/stream/v1/pictures/../../v1/films/q8bVb0d2mJx4Lk1nT7pZcA3sR9yE6uWf0hG2jK5oN1M",
            "/api/stream/v1/pictures/5eb97db7/thumbnail/q8bVb0d2mJx4Lk1nT7pZcA3sR9yE6uWf0hG2jK5oN1M",
            "$POSTER?download=1",
        )

        notPictures.forEach { assertEquals(it, Fetched.Missing, fetch(it)) }
        assertTrue(jellyscale.posters.isEmpty())
    }

    @Test
    fun withNoSignInHeldNothingIsSent() {
        assertEquals(Fetched.Missing, fetch(POSTER))
        assertTrue(jellyscale.posters.isEmpty())
    }

    // Sent without its length, a picture past the largest is dropped once that much has arrived.
    @Test
    fun aPictureTooLargeToHoldIsNotKept() {
        signIn()
        jellyscale.answer = { _ ->
            MockResponse.Builder().code(200).addHeader("Content-Type", "image/jpeg")
                .chunkedBody(Buffer().write(ByteArray(LARGEST_PICTURE_BYTES + 1)), CHUNK_BYTES).build()
        }

        assertEquals(Fetched.Missing, fetch(POSTER))
    }

    @Test
    fun aPictureJustSmallEnoughIsKept() {
        signIn()
        val largest = Buffer().write(ByteArray(LARGEST_PICTURE_BYTES))
        jellyscale.answer = { _ -> MockResponse.Builder().code(200).addHeader("Content-Type", "image/jpeg").body(largest).build() }

        assertEquals(LARGEST_PICTURE_BYTES, (fetch(POSTER) as Fetched.Bytes).bytes.size)
    }

    // A picture whose length says it is too large is dropped before its bytes arrive: sent slowly, they would take
    // far longer than the TV waits.
    @Test
    fun aPictureSaidTooLargeIsDroppedAtOnce() {
        signIn()
        jellyscale.answer = { _ ->
            MockResponse.Builder().code(200).addHeader("Content-Type", "image/jpeg")
                .body(Buffer().write(ByteArray(LARGEST_PICTURE_BYTES * 2)))
                .throttleBody(CHUNK_BYTES.toLong(), 1, TimeUnit.SECONDS)
                .build()
        }

        val fetched = runBlocking { withTimeoutOrNull(STOPS_WITHIN_MS) { pictures.fetch(POSTER) } }

        assertEquals(Fetched.Missing, fetched)
    }

    // A picture too large is cut off, its call cancelled and its connection closed, rather than read to its end so
    // the connection can be kept: the next poster comes over a new connection. A poster that fits keeps its connection.
    @Test
    fun aPictureTooLargeIsCutOffNotReadToItsEnd() {
        signIn()
        val tooLarge = listOf<() -> MockResponse>(
            { MockResponse.Builder().code(200).body(Buffer().write(ByteArray(LARGEST_PICTURE_BYTES * 2))).build() },
            {
                MockResponse.Builder().code(200)
                    .chunkedBody(Buffer().write(ByteArray(LARGEST_PICTURE_BYTES * 2)), CHUNK_BYTES).build()
            },
        )

        tooLarge.forEach { answer ->
            jellyscale.posters.clear()
            jellyscale.answer = { _ -> answer() }
            assertEquals(Fetched.Missing, fetch(POSTER))
            jellyscale.answer = { picture() }
            assertTrue(fetch(OTHER_POSTER) is Fetched.Bytes)
            assertTrue(fetch(OTHER_POSTER) is Fetched.Bytes)

            val (cut, next, again) = jellyscale.posters.map { it.connection }
            assertTrue("cut on $cut, next on $next", cut != next)
            assertEquals(next, again)
        }
    }

    // Once the TV signs in to another server, posters still coming from the former one stop, pictures drawn from
    // it and their colours are forgotten, and posters come from the new one, still without the credential.
    @Test
    fun signingInElsewhereLeavesTheFormerServersPosters() {
        signIn()
        val drawn = DrawnPicture(OTHER_POSTER, 200, 300)
        val formerServer = server.url("/").toString()
        runBlocking {
            Pictures.load(pictures, drawn)
            KeptColours.load(formerServer, OTHER_POSTER, pictures)
        }
        assertNotNull(KeptColours.kept(formerServer, OTHER_POSTER))
        val stall = stalled()
        jellyscale.answer = { stall(it) }
        val elsewhere = MockWebServer().apply {
            dispatcher = PosterServer()
            start(InetAddress.getByName("127.0.0.1"), 0)
        }
        try {
            runBlocking {
                val former = List(3) { async(Dispatchers.IO) { pictures.fetch(POSTER) } }
                assertTrue(jellyscale.stalledAsked.await(WAIT_SECONDS, TimeUnit.SECONDS))

                signIn(elsewhere)
                val fetched = pictures.fetch(POSTER)

                assertEquals(List(3) { Fetched.Missing }, withTimeout(STOPS_WITHIN_MS) { former.awaitAll() })
                assertTrue(fetched is Fetched.Bytes)
            }
            assertNull(Pictures.cached(pictures.server, drawn))
            assertNull(KeptColours.kept(formerServer, OTHER_POSTER))
            val asked = (elsewhere.dispatcher as PosterServer).posters.single()
            assertEquals(POSTER, asked.path)
            assertNull(asked.authorization)
        } finally {
            elsewhere.close()
        }
    }

    // A picture and color kept from the former server are neither drawn nor given under the new one, even before the
    // new server is first asked for a picture: a title whose poster has the same name keeps its own.
    @Test
    fun aFormerServersPictureAndColorAreNotUsedUnderTheNewOne() {
        jellyscale.answer = { picture(BLUE) }
        signIn()
        val drawn = DrawnPicture(POSTER, 200, 300)
        val formerServer = pictures.server
        val former = runBlocking {
            val loaded = checkNotNull(Pictures.load(pictures, drawn))
            KeptColours.keepFrom(formerServer, POSTER, loaded.asAndroidBitmap())
            loaded
        }
        val formerPixel = former.asAndroidBitmap().getPixel(0, 0)
        val elsewhere = MockWebServer().apply {
            dispatcher = PosterServer()
            start(InetAddress.getByName("127.0.0.1"), 0)
        }
        try {
            signIn(elsewhere)
            val newServer = pictures.server
            assertTrue((elsewhere.dispatcher as PosterServer).posters.isEmpty())
            assertNull(KeptColours.kept(newServer, POSTER))

            val shown = checkNotNull(runBlocking { Pictures.load(pictures, drawn) })

            assertNotEquals(formerPixel, shown.asAndroidBitmap().getPixel(0, 0))
            assertEquals(listOf(POSTER), (elsewhere.dispatcher as PosterServer).posters.map { it.path })
        } finally {
            elsewhere.close()
        }
    }

    // Two servers can give their posters the same name: each poster keeps its own server's color.
    @Test
    fun twoServersPostersOfOneNameKeepTheirOwnColors() {
        KeptColours.forgetAll()
        jellyscale.answer = { picture(BLUE) }
        signIn()
        val first = pictures.server
        val blue = runBlocking { KeptColours.load(first, POSTER, pictures) }
        val elsewhere = MockWebServer().apply {
            dispatcher = PosterServer()
            start(InetAddress.getByName("127.0.0.1"), 0)
        }
        try {
            signIn(elsewhere)
            val second = pictures.server
            val grey = runBlocking { KeptColours.load(second, POSTER, pictures) }

            assertNotEquals(first, second)
            assertNotEquals(TitleColour.Neutral, blue)
            assertEquals(TitleColour.Neutral, grey)
        } finally {
            elsewhere.close()
        }
    }

    private fun fetch(name: String): Fetched = runBlocking { pictures.fetch(name) }

    private fun signIn(to: MockWebServer = server) {
        signInTo(signIns, to)
    }
}

// Signs the TV in by approval; the server approves the first time it is asked.
internal fun signInTo(signIns: SignIns, to: MockWebServer): SignedInServer {
    // The address the server listens on: its URL names "localhost", which may reach another program here first.
    val address = (ServerAddress.parse("http://127.0.0.1:${to.port}/") as ParsedAddress.NeedsWarning).address
    val before = signIns.signedIn.value.size
    runBlocking {
        withTimeout(TimeUnit.SECONDS.toMillis(WAIT_SECONDS)) {
            ApprovalSignIn("Test TV", signIns).signIn(address).first { it == SignInState.SignedIn }
        }
    }
    assertEquals(before + 1, signIns.signedIn.value.size)
    return signIns.signedIn.value.last()
}

// `connection` tells the server's connections apart: two posters asked on the same one share it.
internal class PosterAsked(val path: String, val authorization: String?, val connection: Int)

// Starts a code, approves it at once, and answers every poster as the test says.
internal class PosterServer : Dispatcher() {
    val posters = CopyOnWriteArrayList<PosterAsked>()

    @Volatile var answer: (String) -> MockResponse = { picture() }

    // Counted down as the server takes each of three stalled requests, and released as the test ends.
    val stalledAsked = CountDownLatch(3)
    val release = CountDownLatch(1)

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        if (path == "/api/v1/tv-sign-ins") return json(201, started())
        if (path == "/api/v1/tv-sign-ins/finish") return json(201, APPROVED)
        if (path == "/api/v1/sign-out") return MockResponse.Builder().code(204).build()
        posters.add(PosterAsked(path, request.headers["Authorization"], request.connectionIndex))
        return answer(path)
    }

    private fun started(): String {
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val expires = format.format(Date(System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(10)))
        return """{"approveAt":"http://127.0.0.1/tv","code":"BDFG-HJKL","expiresAt":"$expires","pollAfter":1}"""
    }
}

private const val APPROVED = """{"credential":"credential-1","device":{"app":"android-tv","current":true,""" +
    """"id":"5eb97db7-0e14-4f7e-a883-38f7173f875f","lastUsedAt":"2026-12-04T18:04:11Z","name":"Test TV",""" +
    """"signedInAt":"2026-12-04T18:04:11Z"}}"""

// A real picture, which decodes, all of one color: by default clear, which gives no title color.
internal fun picture(color: Int = 0): MockResponse {
    val bitmap = Bitmap.createBitmap(400, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
    val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    return MockResponse.Builder().code(200).addHeader("Content-Type", "image/png").body(Buffer().write(png)).build()
}

private fun json(status: Int, body: String): MockResponse =
    MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build()
