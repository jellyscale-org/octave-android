package dev.octave.tv

import android.graphics.Bitmap
import dev.octave.session.SignIns
import dev.octave.tv.library.KeptPictures
import dev.octave.tv.library.ServerPictures
import dev.octave.tv.library.earlyHomePictureRequests
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.PICTURE_TIER_LARGE
import dev.octave.tv.pictures.PICTURE_TIER_MEDIUM
import dev.octave.tv.pictures.PICTURE_TIER_SMALL
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.pictures.pictureWidthTier
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

private const val V1_POSTER =
    "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/poster/q8bVb0d2mJx4Lk1nT7pZcA3sR9yE6uWf0hG2jK5oN1M"
private const val V1_WIDE =
    "/api/stream/v1/pictures/5eb97db7-0e14-4f7e-a883-38f7173f875f/wide/M1No5Kj2Gh0fWu6Ey9Rs3AcZp7Tn1kL4xJm2d0bVb8q"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class SizedPicturesTest {
    private val server = MockWebServer()
    private val signIns = SignIns()
    private val kept = KeptPictures(signIns, RuntimeEnvironment.getApplication().cacheDir.resolve("sized-pictures"))
    private val pictures = ServerPictures(signIns, kept)
    private val askedTargets = CopyOnWriteArrayList<String>()
    private var answer: (RecordedRequest) -> MockResponse = { MockResponse.Builder().code(404).build() }

    @Before
    fun start() {
        Pictures.forgetAll()
        KeptColours.forgetAll()
        askedTargets.clear()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                if (path == "/api/v1/tv-sign-ins") {
                    val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
                    val expires = format.format(Date(System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(10)))
                    val body = """{"approveAt":"http://127.0.0.1/tv","code":"BDFG-HJKL","expiresAt":"$expires","pollAfter":1}"""
                    return MockResponse.Builder().code(201).addHeader("Content-Type", "application/json").body(body).build()
                }
                if (path == "/api/v1/tv-sign-ins/finish") {
                    val body = """{"credential":"credential-1","device":{"app":"android-tv","current":true,"id":"5eb97db7-0e14-4f7e-a883-38f7173f875f","lastUsedAt":"2026-12-04T18:04:11Z","name":"Test TV","signedInAt":"2026-12-04T18:04:11Z"}}"""
                    return MockResponse.Builder().code(201).addHeader("Content-Type", "application/json").body(body).build()
                }
                val target = request.target
                if (target.startsWith("/api/stream/")) askedTargets.add(target)
                return answer(request)
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    @After
    fun stop() {
        Pictures.forgetAll()
        KeptColours.forgetAll()
        server.close()
    }

    @Test
    fun pictureWidthTierMapsDisplaysToDiscretePresetsAndKeepsOriginalPast1920() {
        assertNull(pictureWidthTier(0))
        assertEquals(300, pictureWidthTier(240))
        assertEquals(300, pictureWidthTier(300))
        assertEquals(600, pictureWidthTier(352))
        assertEquals(600, pictureWidthTier(569))
        assertEquals(600, pictureWidthTier(600))
        assertEquals(1920, pictureWidthTier(1920))
        assertNull(pictureWidthTier(3840))
    }

    @Test
    fun sizedRequestFailureFallsBackOnceToOriginalAndIsRemembered() = runBlocking {
        signIn()
        val png = smallPng(20, 30)
        answer = { req ->
            if (req.target.contains("w=300")) {
                MockResponse.Builder().code(400).body("""{"action":"update-app","reason":"invalid-request"}""").build()
            } else {
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "image/png")
                    .body(Buffer().write(png))
                    .build()
            }
        }

        val first = pictures.fetch(V1_POSTER, widthTier = 300)
        assertTrue(first is Fetched.Bytes)
        assertEquals(listOf("$V1_POSTER?w=300&format=webp", V1_POSTER), askedTargets)

        askedTargets.clear()
        val second = pictures.fetch(V1_POSTER, widthTier = 300)
        assertTrue(second is Fetched.Bytes)
        assertEquals(listOf(V1_POSTER), askedTargets)
    }

    @Test
    fun laterAnswerOnSizedRequestDoesNotBlacklistTheTier() = runBlocking {
        signIn()
        val png = smallPng(20, 30)
        var calls = 0
        answer = {
            if (calls++ == 0) {
                MockResponse.Builder().code(503).body("""{"action":"retry","reason":"unavailable","service":"jellyscale"}""").build()
            } else {
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "image/png")
                    .body(Buffer().write(png))
                    .build()
            }
        }

        assertEquals(Fetched.Later, pictures.fetch(V1_POSTER, widthTier = 300))
        assertTrue(pictures.fetch(V1_POSTER, widthTier = 300) is Fetched.Bytes)
        assertEquals(listOf("$V1_POSTER?w=300&format=webp", "$V1_POSTER?w=300&format=webp"), askedTargets)
    }

    @Test
    fun undecodableSizedBytesFallBackOnceToOriginalAndMarkTierFailed() = runBlocking {
        val png = smallPng(240, 360)
        val requested = mutableListOf<Int?>()
        val failed = mutableListOf<Pair<String, Int>>()
        val source = object : PictureSource {
            override val server = "https://sized.example.test/"
            override suspend fun fetch(name: String): Fetched = fetch(name, null)
            override suspend fun fetch(name: String, widthTier: Int?): Fetched {
                requested.add(widthTier)
                return if (widthTier == 300) Fetched.Bytes(byteArrayOf(1, 2, 3, 4)) else Fetched.Bytes(png)
            }
            override fun markSizedFailed(name: String, widthTier: Int) {
                failed.add(name to widthTier)
            }
        }

        val drawn = Pictures.load(source, DrawnPicture(V1_POSTER, 240, 360))
        assertNotNull(drawn)
        assertEquals(listOf<Int?>(300, null), requested)
        assertEquals(listOf(V1_POSTER to 300), failed)
    }

    @Test
    fun droppedConnectionDoesNotBlacklistSizedTierOrAskTwice() = runBlocking {
        signIn()
        val png = smallPng(20, 30)
        var calls = 0
        answer = {
            if (calls++ == 0) {
                MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build()
            } else {
                MockResponse.Builder()
                    .code(200)
                    .addHeader("Content-Type", "image/png")
                    .body(Buffer().write(png))
                    .build()
            }
        }

        // Dropped connection returns null without blacklisting the sized tier or sending a second request.
        assertEquals(null, Pictures.load(pictures, DrawnPicture(V1_POSTER, 240, 360)))
        assertEquals(listOf("$V1_POSTER?w=300&format=webp"), askedTargets)

        // Next load still asks for the sized tier rather than skipping straight to the original.
        askedTargets.clear()
        assertNotNull(Pictures.load(pictures, DrawnPicture(V1_POSTER, 240, 360)))
        assertEquals(listOf("$V1_POSTER?w=300&format=webp"), askedTargets)
    }

    @Test
    fun earlyHomeFetchPopulatesExactSizedDiskCacheKeysHomeAsksFor() = runBlocking {
        signIn()
        val png = smallPng(20, 30)
        answer = {
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Type", "image/png")
                .addHeader("Cache-Control", "public, max-age=31536000, immutable")
                .body(Buffer().write(png))
                .build()
        }
        val lead = SampleCard("Lead", SampleKind.Film(2022), null, art = SampleArt(poster = V1_POSTER, wide = V1_WIDE))
        val requests = earlyHomePictureRequests(lead, continuing = listOf(lead), recent = listOf(lead))
        assertEquals(
            listOf(
                V1_WIDE to PICTURE_TIER_LARGE,
                V1_POSTER to PICTURE_TIER_SMALL,
                V1_WIDE to PICTURE_TIER_MEDIUM,
            ),
            requests,
        )
        requests.forEach { (name, tier) ->
            assertTrue(pictures.fetch(name, tier) is Fetched.Bytes)
        }
        val firstAsks = askedTargets.size
        assertEquals(3, firstAsks)

        // When Home subsequently requests the exact same tiers, OkHttp serves every one from disk with zero server hits.
        assertTrue(pictures.fetch(V1_WIDE, PICTURE_TIER_LARGE) is Fetched.Bytes)
        assertTrue(pictures.fetch(V1_POSTER, PICTURE_TIER_SMALL) is Fetched.Bytes)
        assertTrue(pictures.fetch(V1_WIDE, PICTURE_TIER_MEDIUM) is Fetched.Bytes)
        assertEquals("second ask must reach no server", firstAsks, askedTargets.size)
    }

    private fun signIn() {
        signInTo(signIns, server)
    }

    private fun smallPng(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
}
