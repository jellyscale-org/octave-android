package dev.octave.tv

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.octave.tv.home.Artwork
import dev.octave.tv.home.HomeBackdropController
import dev.octave.tv.home.HomeZone
import dev.octave.tv.home.LETTER_TAG
import dev.octave.tv.home.NAME_TAG
import dev.octave.tv.home.PICTURE_TAG
import dev.octave.tv.home.prepareBackdropFrame
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.PICTURE_WAIT_BEFORE_CARD_MS
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.title.PageColor
import dev.octave.tv.title.ShownColor
import dev.octave.tv.title.TitleColored
import dev.octave.tv.title.TitleSubject
import dev.octave.tv.title.stage.Stage
import dev.octave.tv.title.stage.StageMarks
import dev.octave.tv.title.stage.toneBounds
import dev.octave.tv.ui.theme.OctaveTheme
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.ui.theme.nameColour
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private val CARD_PICTURE_COLOR = Color(0xFF1E9A62)
private val WIDE_STAGE_COLOR = Color(0xFF12C04A)
private val POSTER_STAGE_COLOR = Color(0xFF2F6FD0)

private fun solidBytes(color: Color, width: Int, height: Int): ByteArray {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color.toArgb()) }
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

// Covers cards, lone posters behind titles, and title color when a picture fails, asks to wait, or goes unanswered.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class FailedPictureCardTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun clear() {
        drawPicturesInStep()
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
    fun aPosterWhosePictureCannotBeReadShowsTheTypeCard() {
        val source = PictureSource { Fetched.Bytes("not an image".toByteArray()) }
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalPictureSource provides source) {
                    Artwork(
                        title = "Harbour Mist",
                        art = SampleArt(poster = "failed-poster-unreadable"),
                        wide = false,
                        width = 240.tvDp,
                        height = 360.tvDp,
                        showTitle = { true },
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNode(hasTestTag(NAME_TAG) and hasText("Harbour Mist"), useUnmergedTree = true).assertExists()
    }

    @Test
    fun aWideCardWhosePictureCannotBeReadShowsTheTypeCardAndPlaceLine() {
        val source = PictureSource { Fetched.Missing }
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalPictureSource provides source) {
                    Artwork(
                        title = "Copper Sky",
                        art = SampleArt(wide = "failed-wide-missing"),
                        wide = true,
                        width = 352.tvDp,
                        height = 198.tvDp,
                        showTitle = { true },
                        place = 0.45f,
                    )
                }
            }
        }
        compose.waitForIdle()

        compose.onNode(hasTestTag(NAME_TAG) and hasText("Copper Sky"), useUnmergedTree = true).assertExists()
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.ProgressBarRangeInfo, ProgressBarRangeInfo(0.45f, 0f..1f)),
            useUnmergedTree = true,
        ).assertExists()
    }

    @Test
    fun aCardThatReturnsLaterShowsTheTypeCardThenReplacesItWhenRetrySucceeds() {
        val asks = AtomicInteger()
        val bytes = solidBytes(CARD_PICTURE_COLOR, 240, 360)
        val source = PictureSource {
            if (asks.incrementAndGet() == 1) Fetched.Later else Fetched.Bytes(bytes)
        }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalPictureSource provides source) {
                    Artwork(
                        title = "Lantern Walk",
                        art = SampleArt(poster = "failed-poster-retry"),
                        wide = false,
                        width = 240.tvDp,
                        height = 360.tvDp,
                        showTitle = { true },
                    )
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitUntil(TIMEOUT) { asks.get() == 1 }
        compose.mainClock.advanceTimeBy(100)
        compose.onNode(hasTestTag(NAME_TAG) and hasText("Lantern Walk"), useUnmergedTree = true).assertExists()
        val before = compose.onNode(hasTestTag(PICTURE_TAG), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

        // Wait past the 1-second retry delay so the second attempt succeeds.
        compose.mainClock.advanceTimeBy(1_100)
        compose.waitUntil(TIMEOUT) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodes(hasTestTag(NAME_TAG), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }

        val after = compose.onNode(hasTestTag(PICTURE_TAG), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(2, asks.get())
        assertEquals(before, after)
    }

    @Test
    fun aPendingPictureKeepsThePlaceholderUntilTenSecondsThenShowsTheCardAndAcceptsLateArrival() {
        val gate = CompletableDeferred<Fetched>()
        val source = PictureSource { gate.await() }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalPictureSource provides source) {
                    Artwork(
                        title = "Slow Tide",
                        art = SampleArt(poster = "failed-poster-slow"),
                        wide = false,
                        width = 240.tvDp,
                        height = 360.tvDp,
                        showTitle = { true },
                    )
                }
            }
        }
        compose.mainClock.advanceTimeBy(PICTURE_WAIT_BEFORE_CARD_MS - 100)
        compose.onAllNodes(hasTestTag(NAME_TAG) or hasTestTag(LETTER_TAG), useUnmergedTree = true).assertCountEquals(0)

        compose.mainClock.advanceTimeBy(100)
        compose.onNode(hasTestTag(NAME_TAG) and hasText("Slow Tide"), useUnmergedTree = true).assertExists()

        // The original request is still alive and replaces the card once it answers.
        gate.complete(Fetched.Bytes(solidBytes(CARD_PICTURE_COLOR, 240, 360)))
        compose.waitUntil(TIMEOUT) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodes(hasTestTag(NAME_TAG), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun aLonePosterThatFailsShowsNoTypeCardOrLetter() {
        val source = PictureSource { Fetched.Missing }
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalPictureSource provides source) {
                    Box {
                        Artwork(
                            title = "Saltmarsh",
                            art = SampleArt(poster = "failed-lone-poster"),
                            wide = false,
                            width = 290.tvDp,
                            height = 435.tvDp,
                            showTitle = { false },
                            typeCardWhenMissing = false,
                        )
                    }
                }
            }
        }
        compose.waitForIdle()

        compose.onAllNodes(hasTestTag(NAME_TAG) or hasTestTag(LETTER_TAG), useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodes(hasTestTag(PICTURE_TAG), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun aTitlePageWhosePosterAndWideBothFailShowsOnlyItsGroundAndNameColor() {
        val source = PictureSource { Fetched.Missing }
        var shownColor by mutableStateOf<ShownColor?>(null)
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalPictureSource provides source) {
                    TitleColored(TitleSubject("Quiet Harbour", SampleArt(poster = "missing-p", wide = "missing-w"))) {
                        Stage(
                            title = "Quiet Harbour",
                            art = SampleArt(poster = "missing-p", wide = "missing-w"),
                            words = { Rect(120f, 300f, 900f, 600f) },
                            marks = StageMarks(),
                        )
                    }
                }
            }
        }
        compose.waitUntil(TIMEOUT) {
            shownColor = compose.onNode(SemanticsMatcher.keyIsDefined(PageColor), useUnmergedTree = true)
                .fetchSemanticsNode().config.getOrNull(PageColor)
            shownColor?.color != TitleColour.Neutral
        }

        assertEquals(nameColour("Quiet Harbour"), shownColor?.color)
        compose.onAllNodes(hasTestTag(NAME_TAG) or hasTestTag(LETTER_TAG), useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodes(hasTestTag(PICTURE_TAG), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun aTitlePageWithALaterPictureShowsItsNameColorUntilThePictureArrives() {
        val asks = AtomicInteger()
        val posterBytes = solidBytes(POSTER_STAGE_COLOR, 240, 360)
        val source = PictureSource {
            if (asks.incrementAndGet() == 1) Fetched.Later else Fetched.Bytes(posterBytes)
        }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = true) {
                CompositionLocalProvider(LocalPictureSource provides source) {
                    TitleColored(TitleSubject("Storm Glass", SampleArt(poster = "later-color-poster"))) {}
                }
            }
        }
        compose.waitUntil(TIMEOUT) {
            compose.mainClock.advanceTimeByFrame()
            asks.get() == 1
        }
        compose.mainClock.advanceTimeBy(100)
        val duringRetry = compose.onNode(SemanticsMatcher.keyIsDefined(PageColor), useUnmergedTree = true)
            .fetchSemanticsNode().config.getOrNull(PageColor)
        assertEquals(nameColour("Storm Glass"), duringRetry?.color)

        compose.mainClock.advanceTimeBy(1_100)
        compose.waitUntil(TIMEOUT) {
            compose.mainClock.advanceTimeByFrame()
            val color = compose.onNode(SemanticsMatcher.keyIsDefined(PageColor), useUnmergedTree = true)
                .fetchSemanticsNode().config.getOrNull(PageColor)?.color
            color != null && color != nameColour("Storm Glass") && color != TitleColour.Neutral
        }
        assertEquals(2, asks.get())
    }

    @Test
    fun aLatePictureCrossfadesInOverTheTypeCard() {
        val gate = CompletableDeferred<Fetched>()
        val source = PictureSource { gate.await() }
        compose.mainClock.autoAdvance = false
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                CompositionLocalProvider(LocalPictureSource provides source) {
                    Artwork(
                        title = "Quay",
                        art = SampleArt(poster = "failed-poster-fade"),
                        wide = false,
                        width = 240.tvDp,
                        height = 360.tvDp,
                        showTitle = { true },
                    )
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(PICTURE_WAIT_BEFORE_CARD_MS)
        compose.onNode(hasTestTag(NAME_TAG) and hasText("Quay"), useUnmergedTree = true).assertExists()

        // Capture the type card color, then verify the picture blends across frames before settling whole.
        val before = compose.onNode(hasTestTag(PICTURE_TAG), useUnmergedTree = true).captureToImage().asAndroidBitmap().getPixel(120, 40)
        gate.complete(Fetched.Bytes(solidBytes(CARD_PICTURE_COLOR, 240, 360)))
        compose.mainClock.advanceTimeByFrame()
        compose.mainClock.advanceTimeBy(Tokens.sysMotionDurationCrossfade / 2L)
        val during = compose.onNode(hasTestTag(PICTURE_TAG), useUnmergedTree = true).captureToImage().asAndroidBitmap().getPixel(120, 40)
        assertNotEquals("picture must start fading from the type card", before, during)
        assertNotEquals("picture must not snap in one frame", CARD_PICTURE_COLOR.toArgb(), during)

        compose.mainClock.advanceTimeBy(Tokens.sysMotionDurationCrossfade + 100L)
        val after = compose.onNode(hasTestTag(PICTURE_TAG), useUnmergedTree = true).captureToImage().asAndroidBitmap().getPixel(120, 40)
        assertEquals(CARD_PICTURE_COLOR.toArgb(), after)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class FailedHomeBackdropTest {
    @Before
    fun clear() {
        drawPicturesInStep()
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
    fun aLaterWidePictureOnContinueWatchingShowsTheLonePosterImmediately() = runTest {
        val poster = solidBytes(POSTER_STAGE_COLOR, 240, 360)
        val asks = AtomicInteger()
        val source = PictureSource { name ->
            when (name) {
                "p-later-cw" -> Fetched.Bytes(poster)
                "w-later-cw" -> if (asks.incrementAndGet() == 1) Fetched.Later else Fetched.Bytes(solidBytes(WIDE_STAGE_COLOR, 320, 180))
                else -> Fetched.Missing
            }
        }
        val card = SampleCard("Later Show", SampleKind.Film(2024), note = null, art = SampleArt(poster = "p-later-cw", wide = "w-later-cw"), id = "cw-1")
        val controller = HomeBackdropController(backgroundScope, initialCard = null, initialZone = HomeZone.Continue)
        val tones = toneBounds(Tokens)

        controller.scheduleScopedTransition(
            target = card,
            zone = HomeZone.Continue,
            isKeyHeld = false,
            reducedMotion = true,
            crossfadeMs = 0,
            restMs = 0L,
            prepare = { workScope, nextCard, nextZone ->
                prepareBackdropFrame(
                    nextCard, nextZone, source, 320, 180, rtl = false, largeText = false, higherContrast = true,
                    tones = tones, textPrimary = Color.White, textDisplay = Color.White, focusRing = Color.White,
                    workScope = workScope,
                )
            },
            onSettled = {},
        )
        awaitCondition { controller.shown.showLonePoster }
        assertNull(controller.shown.picture)

        advanceTimeBy(1_000)
        awaitCondition { controller.shown.picture != null }
        assertFalse(controller.shown.showLonePoster)
    }

    @Test
    fun anUnansweredWidePictureShowsTheLonePosterAfterTenSecondsThenAcceptsArrival() = runTest {
        val wideGate = CompletableDeferred<Fetched>()
        val source = PictureSource { name ->
            when (name) {
                "p-hang-cw" -> Fetched.Bytes(solidBytes(POSTER_STAGE_COLOR, 240, 360))
                "w-hang-cw" -> wideGate.await()
                else -> Fetched.Missing
            }
        }
        val card = SampleCard("Slow Show", SampleKind.Film(2024), note = null, art = SampleArt(poster = "p-hang-cw", wide = "w-hang-cw"), id = "cw-2")
        val controller = HomeBackdropController(backgroundScope, initialCard = null, initialZone = HomeZone.Continue)
        val tones = toneBounds(Tokens)

        controller.scheduleScopedTransition(
            target = card,
            zone = HomeZone.Continue,
            isKeyHeld = false,
            reducedMotion = true,
            crossfadeMs = 0,
            restMs = 0L,
            prepare = { workScope, nextCard, nextZone ->
                prepareBackdropFrame(
                    nextCard, nextZone, source, 320, 180, rtl = false, largeText = false, higherContrast = true,
                    tones = tones, textPrimary = Color.White, textDisplay = Color.White, focusRing = Color.White,
                    workScope = workScope,
                )
            },
            onSettled = {},
        )
        advanceTimeBy(PICTURE_WAIT_BEFORE_CARD_MS - 1)
        runCurrent()
        assertFalse("must not flash lone poster before 10 seconds", controller.shown.showLonePoster)

        advanceTimeBy(1)
        awaitCondition { controller.shown.showLonePoster }
        assertNull(controller.shown.picture)

        wideGate.complete(Fetched.Bytes(solidBytes(WIDE_STAGE_COLOR, 320, 180)))
        awaitCondition { controller.shown.picture != null }
        assertFalse(controller.shown.showLonePoster)
    }

    @Test
    fun anUnansweredPosterColorFallsBackToNameColorAtTenSecondsThenUpdates() = runTest {
        val colorGate = CompletableDeferred<Fetched>()
        val source = PictureSource { colorGate.await() }
        val card = SampleCard("Muted Film", SampleKind.Film(2024), note = null, art = SampleArt(poster = "p-hang-color"), id = "cw-3")
        val controller = HomeBackdropController(backgroundScope, initialCard = null, initialZone = HomeZone.Poster)
        val tones = toneBounds(Tokens)

        controller.scheduleScopedTransition(
            target = card,
            zone = HomeZone.Poster,
            isKeyHeld = false,
            reducedMotion = true,
            crossfadeMs = 0,
            restMs = 0L,
            prepare = { workScope, nextCard, nextZone ->
                prepareBackdropFrame(
                    nextCard, nextZone, source, 320, 180, rtl = false, largeText = false, higherContrast = true,
                    tones = tones, textPrimary = Color.White, textDisplay = Color.White, focusRing = Color.White,
                    workScope = workScope,
                )
            },
            onSettled = {},
        )
        advanceTimeBy(PICTURE_WAIT_BEFORE_CARD_MS - 1)
        runCurrent()
        assertEquals(TitleColour.Neutral, controller.shown.color)

        advanceTimeBy(1)
        awaitCondition { controller.shown.color == nameColour("Muted Film") }

        colorGate.complete(Fetched.Bytes(solidBytes(WIDE_STAGE_COLOR, 240, 360)))
        awaitCondition { controller.shown.color != nameColour("Muted Film") && controller.shown.color != TitleColour.Neutral }
    }

    private fun TestScope.awaitCondition(check: () -> Boolean) {
        val deadline = System.nanoTime() + TIMEOUT * 1_000_000L
        while (!check()) {
            runCurrent()
            if (check()) return
            check(System.nanoTime() < deadline) { "timed out waiting for backdrop transition" }
            Thread.yield()
        }
    }
}
