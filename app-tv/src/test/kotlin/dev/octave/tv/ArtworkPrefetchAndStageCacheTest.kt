package dev.octave.tv

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import dev.octave.design.R as SharedR
import dev.octave.tv.grid.Collection
import dev.octave.tv.grid.GridScreen
import dev.octave.tv.grid.GridState
import dev.octave.tv.home.HomeRow
import dev.octave.tv.home.RowState
import dev.octave.tv.pictures.DECODE_AT_ONCE
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.pictures.fetchPatiently
import dev.octave.tv.pictures.rememberPicture
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.title.stage.StageLoad
import dev.octave.tv.title.stage.rememberStagePicture
import dev.octave.tv.ui.theme.OctaveTheme
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val PREFETCH_SERVER = "https://prefetch.example.com/"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class ArtworkPrefetchAndStageCacheTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun reset() {
        restorePictureDispatchers()
        Pictures.forgetAll()
        KeptColours.forgetAll()
    }

    @After
    fun restore() {
        restorePictureDispatchers()
        Pictures.forgetAll()
        KeptColours.forgetAll()
    }

    @Test
    fun fetchThreadFromAScreen() {
        val threads = ConcurrentHashMap<String, Boolean>()
        val source = object : PictureSource {
            override val server = PREFETCH_SERVER

            override suspend fun fetch(name: String): Fetched {
                threads[name] = Looper.myLooper() == Looper.getMainLooper()
                return Fetched.Missing
            }
        }

        compose.setContent {
            CompositionLocalProvider(LocalPictureSource provides source) {
                rememberPicture(DrawnPicture("poster-thread", 40, 60))
                rememberStagePicture("stage-thread", 160, 90, rtl = false)
                LaunchedEffect(Unit) { fetchPatiently(source, "colour-thread") }
            }
        }

        compose.waitUntil(5_000) { threads.size == 3 }
        assertEquals(mapOf("poster-thread" to false, "stage-thread" to false, "colour-thread" to false), threads)
    }

    @Test
    fun stageDecodeThroughRememberStagePictureCountsTowardDecodeLimit() {
        val entered = CountDownLatch(DECODE_AT_ONCE)
        val release = CountDownLatch(1)
        val holderScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        repeat(DECODE_AT_ONCE) {
            holderScope.launch {
                Pictures.withDecodePlace {
                    entered.countDown()
                    release.await()
                }
            }
        }
        assertTrue(entered.await(5, TimeUnit.SECONDS))

        val bytes = pngBytes(320, 180)
        val fetched = CountDownLatch(1)
        val source = object : PictureSource {
            override val server = PREFETCH_SERVER

            override suspend fun fetch(name: String): Fetched {
                fetched.countDown()
                return Fetched.Bytes(bytes)
            }
        }
        var load: StageLoad? = null
        try {
            compose.setContent {
                CompositionLocalProvider(LocalPictureSource provides source) {
                    load = rememberStagePicture("gated-stage", 320, 180, rtl = false)
                }
            }
            assertTrue(fetched.await(5, TimeUnit.SECONDS))
            runBlocking { delay(150) }
            assertFalse("stage decode must wait while decode places are full", load is StageLoad.Shown)

            release.countDown()
            compose.waitUntil(5_000) { load is StageLoad.Shown }
        } finally {
            release.countDown()
            holderScope.cancel()
        }
    }

    @Test
    fun homeRowPrefetchesUpcomingOffscreenCard() {
        drawPicturesInStep()
        val fetched = ConcurrentHashMap.newKeySet<String>()
        val bytes = pngBytes(20, 30)
        val source = object : PictureSource {
            override val server = PREFETCH_SERVER

            override suspend fun fetch(name: String): Fetched {
                fetched.add(name)
                return Fetched.Bytes(bytes)
            }
        }
        val cards = List(16) { index ->
            SampleCard("Card $index", SampleKind.Film(2024), null, art = SampleArt(poster = "row-poster-$index"), id = "c-$index")
        }
        val row = RowState(SampleRow(SharedR.string.heading_recently_added, wide = false, cards))

        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                CompositionLocalProvider(LocalPictureSource provides source) {
                    val dummyHome = dev.octave.tv.home.HomeState.of(listOf(row.row))
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            HomeRow(
                                state = row,
                                rowIndex = 0,
                                home = dummyHome,
                                headingTop = 0,
                                cardsTop = 64,
                                large = false,
                                interactive = true,
                                showPosition = false,
                                listHeight = 400.dp,
                                onOpen = { _, _, _ -> },
                                onPlay = {},
                            )
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val lastVisible = row.scroll.layoutInfo.visibleItemsInfo.maxOf { it.index }
        compose.runOnUiThread {
            Snapshot.withMutableSnapshot { row.place = 1 }
            Snapshot.sendApplyNotifications()
        }
        compose.waitForIdle()

        assertEquals(1, row.place)
        assertTrue(
            "expected offscreen row card past $lastVisible to prefetch, saw $fetched",
            fetched.any { it.startsWith("row-poster-") && it.removePrefix("row-poster-").toInt() > lastVisible },
        )
    }

    @Test
    fun gridScreenPrefetchesUpcomingOffscreenRow() {
        drawPicturesInStep()
        val fetched = ConcurrentHashMap.newKeySet<String>()
        val bytes = pngBytes(20, 30)
        val source = object : PictureSource {
            override val server = PREFETCH_SERVER

            override suspend fun fetch(name: String): Fetched {
                fetched.add(name)
                return Fetched.Bytes(bytes)
            }
        }
        val titles = List(48) { index ->
            SampleTitle.Film("Title ${index.toString().padStart(2, '0')}", 2024, 90, poster = "grid-poster-$index", id = "t-$index")
        }
        val grid = GridState(Collection.Films, titles)

        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                CompositionLocalProvider(LocalPictureSource provides source) {
                    GridScreen(grid = grid, onOpen = { _, _, _ -> }, takesFocus = { false })
                }
            }
        }
        compose.waitForIdle()
        val offscreen = (0 until titles.size).firstOrNull { index ->
            compose.onAllNodes(hasContentDescription("Title ${index.toString().padStart(2, '0')}", substring = true))
                .fetchSemanticsNodes().isEmpty()
        }
        assertTrue("expected an offscreen title in grid", offscreen != null)
        assertTrue(
            "expected offscreen grid poster grid-poster-$offscreen to prefetch, saw ${fetched.sorted()}",
            "grid-poster-$offscreen" in fetched,
        )
    }

    @Test
    fun rememberStagePictureReusesCachedBackdrop() {
        drawPicturesInStep()
        val asks = AtomicInteger()
        val bytes = pngBytes(320, 180)
        val source = object : PictureSource {
            override val server = PREFETCH_SERVER

            override suspend fun fetch(name: String): Fetched {
                asks.incrementAndGet()
                return Fetched.Bytes(bytes)
            }
        }
        var mount by mutableIntStateOf(0)
        var lastLoad: StageLoad? = null

        compose.setContent {
            CompositionLocalProvider(LocalPictureSource provides source) {
                key(mount) {
                    lastLoad = rememberStagePicture("reused-stage", 320, 180, rtl = false)
                }
            }
        }

        compose.waitUntil(5_000) { lastLoad is StageLoad.Shown }
        assertEquals(1, asks.get())

        compose.runOnUiThread {
            lastLoad = null
            mount = 1
        }
        compose.waitForIdle()

        assertTrue(lastLoad is StageLoad.Shown)
        assertEquals(1, asks.get())
    }

    private fun pngBytes(width: Int, height: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
}
