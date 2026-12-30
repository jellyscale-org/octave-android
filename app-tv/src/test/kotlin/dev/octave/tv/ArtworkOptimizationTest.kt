package dev.octave.tv

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Rect
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.Profile
import dev.octave.session.SignIns
import dev.octave.tv.accounts.AccountProfile
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.ScriptedProfiles
import dev.octave.tv.accounts.TvProfiles
import dev.octave.tv.library.EarlyHome
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.pictures.DECODE_AT_ONCE
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.NETWORK_AT_ONCE
import dev.octave.tv.pictures.PictureFetches
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.pictures.Turn
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.title.stage.StagePicture
import dev.octave.tv.title.stage.StagePictures
import dev.octave.tv.title.stage.StageSource
import dev.octave.tv.title.stage.StoredPicture
import dev.octave.tv.ui.theme.toOklab
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Dns
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val SERVER_A = "https://a.example.com/"
private const val SERVER_B = "https://b.example.com/"
private const val WAIT_SECONDS = 5L
private const val STAGE_WAIT_MS = 3_000L

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class ArtworkOptimizationTest {
    @Before
    fun reset() {
        Pictures.decodeContext = Dispatchers.Default
        Pictures.forgetAll()
        KeptColours.forgetAll()
        StagePictures.forgetAll()
    }

    @After
    fun cleanUp() {
        Pictures.decodeContext = Dispatchers.Default
        Pictures.forgetAll()
        KeptColours.forgetAll()
        StagePictures.forgetAll()
    }

    @Test
    fun turnUprightReturnsOriginalBitmapWhenIdentity() {
        val turn = Turn.of(jpeg(60, 40, ExifInterface.ORIENTATION_NORMAL))
        val decoded = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888)

        val result = turn.upright(decoded, 60, 40)

        assertSame(decoded, result)
        result.recycle()
    }

    @Test
    fun turnUprightTransformsWhenScaledOrRotated() {
        val upright = Turn.of(jpeg(60, 40, ExifInterface.ORIENTATION_NORMAL))
        val decoded = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888)
        val scaled = upright.upright(decoded, 30, 20)
        assertNotSame(decoded, scaled)
        assertEquals(30 to 20, scaled.width to scaled.height)
        scaled.recycle()

        val rotated = Turn.of(jpeg(60, 40, ExifInterface.ORIENTATION_ROTATE_90))
        val side = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888)
        val turned = rotated.upright(side, 40, 60)
        assertNotSame(side, turned)
        assertEquals(40 to 60, turned.width to turned.height)
        turned.recycle()
    }

    @Test
    fun toOklabMatchesExpectedValuesForPrimaryAndNeutralColors() {
        val black = toOklab(0.0, 0.0, 0.0)
        assertEquals(0.0, black[0], 1e-6)
        assertEquals(0.0, black[1], 1e-6)
        assertEquals(0.0, black[2], 1e-6)

        val white = toOklab(1.0, 1.0, 1.0)
        assertEquals(1.0, white[0], 1e-4)
        assertEquals(0.0, white[1], 1e-4)
        assertEquals(0.0, white[2], 1e-4)

        val red = toOklab(1.0, 0.0, 0.0)
        assertEquals(0.627955, red[0], 1e-4)
        assertEquals(0.224863, red[1], 1e-4)
        assertEquals(0.125846, red[2], 1e-4)

        val blue = toOklab(0.0, 0.0, 1.0)
        assertEquals(0.452014, blue[0], 1e-4)
        assertEquals(-0.032457, blue[1], 1e-4)
        assertEquals(-0.311528, blue[2], 1e-4)
    }

    @Test
    fun picturesReusesLargerCachedBitmapWithinTwoXAndNeverUpscales() = runBlocking {
        Pictures.decodeContext = Dispatchers.Default
        val bytes = pngBytes(600, 900)
        val calls = AtomicInteger()
        val source = object : PictureSource {
            override val server = SERVER_A

            override suspend fun fetch(name: String): Fetched {
                calls.incrementAndGet()
                return Fetched.Bytes(bytes)
            }
        }

        val grid = Pictures.load(source, DrawnPicture("shared-poster", 280, 420))
        assertNotNull(grid)
        assertEquals(1, calls.get())

        val home = Pictures.cached(SERVER_A, DrawnPicture("shared-poster", 198, 297))
        assertSame(grid, home)

        val homeLoaded = Pictures.load(source, DrawnPicture("shared-poster", 198, 297))
        assertSame(grid, homeLoaded)
        assertEquals(1, calls.get())

        // Never upscale a smaller cached bitmap for a larger slot.
        assertNull(Pictures.cached(SERVER_A, DrawnPicture("shared-poster", 400, 600)))

        // Do not reuse a bitmap larger than 2x each side.
        assertNull(Pictures.cached(SERVER_A, DrawnPicture("shared-poster", 100, 150)))

        // Never cross servers.
        assertNull(Pictures.cached(SERVER_B, DrawnPicture("shared-poster", 198, 297)))

        Pictures.forgetAll()
        assertNull(Pictures.cached(SERVER_A, DrawnPicture("shared-poster", 280, 420)))
        assertNull(Pictures.cached(SERVER_A, DrawnPicture("shared-poster", 198, 297)))
    }

    @Test
    fun picturesPrefersSmallestCoveringCachedBitmap() = runBlocking {
        val bytes = pngBytes(600, 900)
        val source = object : PictureSource {
            override val server = SERVER_A

            override suspend fun fetch(name: String): Fetched = Fetched.Bytes(bytes)
        }

        val large = checkNotNull(Pictures.load(source, DrawnPicture("multi", 320, 480)))
        val medium = checkNotNull(Pictures.load(source, DrawnPicture("multi", 240, 360)))

        assertSame(medium, Pictures.cached(SERVER_A, DrawnPicture("multi", 200, 300)))
        assertSame(large, Pictures.cached(SERVER_A, DrawnPicture("multi", 300, 450)))
    }

    @Test
    fun pictureFetchesDeduplicatesAndKeepsFlightWhileAnyWaiterRemains() = runBlocking {
        val started = CountDownLatch(1)
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val cancelled = AtomicBoolean(false)
        val bytes = pngBytes(40, 60)
        val source = object : PictureSource {
            override val server = SERVER_A

            override suspend fun fetch(name: String): Fetched {
                calls.incrementAndGet()
                started.countDown()
                try {
                    release.await()
                } catch (stop: kotlinx.coroutines.CancellationException) {
                    cancelled.set(true)
                    throw stop
                }
                return Fetched.Bytes(bytes)
            }
        }

        val first = launch(Dispatchers.IO) { Pictures.fetchBytes(source, "dedup-item") }
        assertTrue(started.await(WAIT_SECONDS, TimeUnit.SECONDS))
        // Unconfined enters `acquire()` before returning, so both waiters are registered before `first` cancels.
        val second = async(Dispatchers.Unconfined) { Pictures.fetchBytes(source, "dedup-item") }
        val colour = async(Dispatchers.Unconfined) { KeptColours.load(SERVER_A, "dedup-item", source) }

        val joined = withTimeoutOrNull(STAGE_WAIT_MS) {
            first.cancelAndJoin()
            release.complete(Unit)
            second.await() to colour.await()
        }

        assertNotNull(joined)
        assertEquals(1, calls.get())
        assertTrue("shared fetch must not cancel while another waiter remains", !cancelled.get())
        assertTrue(joined!!.first is Fetched.Bytes)
        assertNotNull(joined.second)
    }

    @Test
    fun pictureFetchesSupportsFullNetworkConcurrencyAndReleasesOnCancel() = runBlocking {
        val entered = CountDownLatch(NETWORK_AT_ONCE)
        val gate = CompletableDeferred<Unit>()
        val bytes = pngBytes(20, 30)
        val source = object : PictureSource {
            override val server = SERVER_A

            override suspend fun fetch(name: String): Fetched {
                if (name == "ninth") return Fetched.Bytes(bytes)
                entered.countDown()
                gate.await()
                return Fetched.Bytes(bytes)
            }
        }

        val jobs = List(NETWORK_AT_ONCE) { index ->
            launch(Dispatchers.IO) { Pictures.load(source, DrawnPicture("slot-$index", 20, 30)) }
        }
        assertTrue(entered.await(WAIT_SECONDS, TimeUnit.SECONDS))
        jobs.forEach { it.cancelAndJoin() }

        val ninth = withTimeoutOrNull(STAGE_WAIT_MS) {
            Pictures.load(source, DrawnPicture("ninth", 20, 30))
        }
        assertNotNull(ninth)
        assertTrue(DECODE_AT_ONCE in 2..4)
    }

    @Test
    fun stagePicturesCachesEvictsAndClearsOnForgetAll() {
        val first = stagePicture(400, 200)
        val second = stagePicture(400, 200)
        val third = stagePicture(400, 200)
        val fourth = stagePicture(400, 200)
        val gen = Pictures.generation()

        StagePictures.keep(SERVER_A, "one", 400, 200, rtl = false, first, gen)
        StagePictures.keep(SERVER_A, "two", 400, 200, rtl = false, second, gen)
        StagePictures.keep(SERVER_A, "three", 400, 200, rtl = false, third, gen)
        assertSame(first, StagePictures.cached(SERVER_A, "one", 400, 200, rtl = false))
        assertNull(StagePictures.cached(SERVER_B, "one", 400, 200, rtl = false))

        // Touching "one" keeps it warm, so adding "four" evicts least-recently-used "two".
        StagePictures.keep(SERVER_A, "four", 400, 200, rtl = false, fourth, gen)
        assertSame(first, StagePictures.cached(SERVER_A, "one", 400, 200, rtl = false))
        assertNull(StagePictures.cached(SERVER_A, "two", 400, 200, rtl = false))

        // Byte cap evicts older large backdrops so memory stays bounded.
        val largeA = stagePicture(1920, 908)
        val largeB = stagePicture(1920, 908)
        val largeC = stagePicture(1920, 908)
        StagePictures.keep(SERVER_A, "large-a", 1920, 908, rtl = false, largeA, gen)
        StagePictures.keep(SERVER_A, "large-b", 1920, 908, rtl = false, largeB, gen)
        StagePictures.keep(SERVER_A, "large-c", 1920, 908, rtl = false, largeC, gen)
        assertNull(StagePictures.cached(SERVER_A, "large-a", 1920, 908, rtl = false))
        assertSame(largeB, StagePictures.cached(SERVER_A, "large-b", 1920, 908, rtl = false))
        assertSame(largeC, StagePictures.cached(SERVER_A, "large-c", 1920, 908, rtl = false))

        // Forget clears everything and rejects stale-generation writes.
        StagePictures.forgetAll()
        assertNull(StagePictures.cached(SERVER_A, "large-c", 1920, 908, rtl = false))
        Pictures.forgetAll()
        StagePictures.keep(SERVER_A, "stale", 400, 200, rtl = false, first, gen)
        assertNull(StagePictures.cached(SERVER_A, "stale", 400, 200, rtl = false))
    }

    @Test
    fun earlyHomeRunsFirstPictureAloneThenPrefetchesRestInParallel() = runBlocking {
        val signIns = SignIns()
        val account = signIns.add(TwoAccountsApp.FIRST, "cred", Dns.SYSTEM, TwoAccountsApp.FIRST_SIGNED_IN_ON)
        val calls = ScriptedProfiles().apply { has(account, MAYA to "Maya") }
        val profiles = TvProfiles(signIns, calls)
        val profile = AccountProfile(account, Profile(current = true, id = MAYA, name = "Maya"))

        val bytes = pngBytes(2, 3)
        val firstDone = AtomicBoolean(false)
        val restSawFirstDone = AtomicBoolean(true)
        val inFlight = AtomicInteger()
        val peakInFlight = AtomicInteger()
        val fourParallel = CountDownLatch(4)
        val releaseRest = CompletableDeferred<Unit>()
        // `wide-0` + `poster-0` + 5 remaining wide cards (`continuing.drop(1).take(5)`).
        val allFinished = CountDownLatch(7)

        val continuing = (0 until 6).map { index ->
            SampleCard(
                title = "Film $index",
                kind = SampleKind.Film(2024),
                note = null,
                art = SampleArt(wide = "wide-$index", poster = "poster-$index"),
                id = "film-$index",
            )
        }
        val fakeSource = object : PictureSource {
            override val server = SERVER_A

            override suspend fun fetch(name: String): Fetched {
                if (name == "wide-0") {
                    firstDone.set(true)
                    allFinished.countDown()
                    return Fetched.Bytes(bytes)
                }
                if (!firstDone.get()) restSawFirstDone.set(false)
                val current = inFlight.incrementAndGet()
                peakInFlight.accumulateAndGet(current, ::maxOf)
                fourParallel.countDown()
                releaseRest.await()
                inFlight.decrementAndGet()
                allFinished.countDown()
                return Fetched.Bytes(bytes)
            }
        }
        val accountLibrary = object : Library by SampleLibrary {
            override fun home(): Loaded<List<SampleRow>> = Loaded.Ready(emptyList())

            override fun continueWatching(): Loaded<List<SampleCard>> = Loaded.Ready(continuing)

            override fun pictures(assets: AssetManager): PictureSource = fakeSource
        }
        val rootLibrary = object : Library by SampleLibrary {
            override fun ofAccount(account: dev.octave.session.SignedInServer): Library = accountLibrary
        }

        val assets = ApplicationProvider.getApplicationContext<android.app.Application>().assets
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val early = EarlyHome(rootLibrary, profiles, scope, assets)
            early.rest(profile)

            assertTrue("expected remaining pictures to fetch in parallel", fourParallel.await(WAIT_SECONDS, TimeUnit.SECONDS))
            releaseRest.complete(Unit)
            assertTrue(allFinished.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertTrue("first picture should complete before rest start", restSawFirstDone.get())
            assertEquals(4, peakInFlight.get())
        } finally {
            scope.cancel()
            PictureFetches.forgetAll()
        }
    }

    private fun stagePicture(width: Int, height: Int): StagePicture {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val turn = Turn.of(ByteArray(0))
        val source = StageSource(ByteArray(0), { null }, StoredPicture(turn, width, height), Rect(0, 0, width, height), width, height)
        return StagePicture(bitmap, source)
    }

    private fun pngBytes(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
}
