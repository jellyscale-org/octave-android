package dev.octave.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.saveable.SaverScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEvent
import dev.octave.tv.home.CW_SHADE_TITLE_TOP
import dev.octave.tv.home.CW_SHADE_WORDS_BOTTOM
import dev.octave.tv.home.CW_SHADE_WORDS_MID
import dev.octave.tv.home.CardKey
import dev.octave.tv.home.HOME_BACKDROP_REST_MS
import dev.octave.tv.home.HOME_BUTTONS_RIGHT_FALLBACK
import dev.octave.tv.home.HOME_WORDS_RIGHT
import dev.octave.tv.home.HeldDirectionKeys
import dev.octave.tv.home.HomeBackdropController
import dev.octave.tv.home.HomeBackdropFrame
import dev.octave.tv.home.HomeShadeStrengths
import dev.octave.tv.home.HomeState
import dev.octave.tv.home.HomeStrengthCache
import dev.octave.tv.home.HomeZone
import dev.octave.tv.home.LeadButton
import dev.octave.tv.home.ON_LEAD
import dev.octave.tv.home.ON_TRY_AGAIN
import dev.octave.tv.home.PreparedBackdrop
import dev.octave.tv.home.cardKey
import dev.octave.tv.home.computeHomeStrengths
import dev.octave.tv.home.hasStartOver
import dev.octave.tv.home.uniqueCardKeys
import dev.octave.tv.player.ROSE
import dev.octave.tv.home.homeShadePatches
import dev.octave.tv.home.printedTitle
import dev.octave.tv.home.startOverPlayAsk
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.title.stage.Rgb
import dev.octave.tv.title.stage.SAFE_STRENGTH
import dev.octave.tv.title.stage.decodeStagePicture
import dev.octave.tv.title.stage.luminance
import dev.octave.tv.title.stage.toneBounds
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.ui.theme.ambientRow
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.max
import kotlin.math.min

// Controlled 16 ms frame clock backed by TestScope's virtual delay so Animatable fades run deterministically in JVM
// unit tests without real waiting.
private class VirtualFrameClock(private val scope: TestScope) : MonotonicFrameClock {
    private var frameNanos = 0L

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        delay(16L)
        frameNanos += 16_000_000L
        return onFrame(frameNanos)
    }
}

private fun homePixelContrast(fg: Color, under: Color, ground: Color, strength: Float): Double {
    val bgR = ground.red * 255f * strength + under.red * 255f * (1f - strength)
    val bgG = ground.green * 255f * strength + under.green * 255f * (1f - strength)
    val bgB = ground.blue * 255f * strength + under.blue * 255f * (1f - strength)
    val bgLum = luminance(Rgb(bgR, bgG, bgB))
    val fgLum = luminance(Rgb.of(fg))
    return (max(fgLum, bgLum) + 0.05) / (min(fgLum, bgLum) + 0.05)
}

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HomeFullPictureUnitTest {

    private fun cwFilm(id: String, title: String = id, started: Boolean = true, watched: Float? = 0.5f) = SampleCard(
        title = title,
        kind = SampleKind.Film(2023, 120),
        note = null,
        progress = SampleProgress(watched = watched, minutesLeft = 60, started = started),
        art = SampleArt(wide = "w-$id.png"),
        id = id,
    )

    private fun cwEpisode(
        showId: String,
        showName: String,
        epId: String,
        season: Int,
        number: Int,
        started: Boolean = true,
    ) = SampleCard(
        title = showName,
        kind = SampleKind.Show(seasons = 2, year = 2022),
        note = null,
        progress = SampleProgress(watched = if (started) 0.4f else null, minutesLeft = 40, started = started),
        art = SampleArt(wide = "w-$epId.png"),
        id = showId,
        firstEpisode = SampleFirstEpisode(season = season, number = number, minutes = 40, id = epId, name = "Ep $number"),
    )

    private fun posterFilm(id: String, title: String = id, year: Int = 2023) = SampleCard(
        title = title,
        kind = SampleKind.Film(year, 100),
        note = null,
        art = SampleArt(poster = "p-$id.png", wide = "w-$id.png"),
        id = id,
    )

    private fun ready(frame: HomeBackdropFrame) = PreparedBackdrop(frame)

    @Test
    fun startOverShowsOnlyWhenProgressHasStarted() {
        assertTrue(hasStartOver(cwFilm("a", started = true)))
        assertFalse(hasStartOver(cwFilm("b", started = false, watched = null)))
        assertFalse(hasStartOver(posterFilm("c")))
        assertFalse(hasStartOver(null))
    }

    @Test
    fun startOverPlayAskPlaysFromZeroForResumedEpisode() {
        val ep = cwEpisode("show-1", "Saltmarsh", "ep-4", season = 2, number = 4)
        val ask = startOverPlayAsk(ep)
        assertTrue(ask.fromStart)
        assertNull(ask.place)
        assertEquals("ep-4", ask.titleId)
        assertEquals(2, ask.seasonNumber)
        assertEquals(4, ask.episodeNumber)
    }

    @Test
    fun duplicateTitleCardsGetUniqueLazyRowKeys() {
        val dup = cwFilm("dup")
        val keys = uniqueCardKeys(listOf(dup, dup, cwFilm("other"), dup))
        assertEquals("all row item keys must be unique", 4, keys.toSet().size)
    }

    @Test
    fun cardKeyDistinguishesSameShowEpisodeAndSpecial() {
        val regular = cwEpisode("show-1", "Saltmarsh", "ep-4", season = 2, number = 4)
        val special = cwEpisode("show-1", "Saltmarsh", "sp-1", season = 0, number = 1)
        assertNotEquals(regular.cardKey(), special.cardKey())
        assertEquals(regular.cardKey(), CardKey.decode(regular.cardKey().encode()))
    }

    @Test
    fun continueWatchingKeepsFirstCardAndShowsWithOneTitle() {
        val single = cwFilm("only", "Only Title")
        val cw = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(single))
        val recent = SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(posterFilm("r1")))
        val home = HomeState.of(listOf(cw, recent))

        assertTrue(home.hasContinueRow)
        assertEquals(1, home.rows[0].row.cards.size)
        assertEquals("only", home.rows[0].row.cards[0].id)
        assertEquals("only", home.headCard?.id)
        assertEquals(ON_LEAD, home.topRow)
    }

    @Test
    fun emptyContinueWatchingSwitchesZoneBetweenPlayAndRecentlyAdded() {
        val recent = SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(posterFilm("r1"), posterFilm("r2")))
        val home = HomeState.of(listOf(recent))

        assertEquals(HomeZone.Continue, home.activeZone)
        assertNull(home.peekingRowIndex)

        home.focusDownFromLead()
        assertEquals(0, home.topRow)
        assertEquals(HomeZone.Poster, home.activeZone)
    }

    @Test
    fun retrySucceedsWhileTryAgainFocusedMovesFocusAndHeadToFirstCard() {
        val lead = posterFilm("r1", "Lead")
        val recent = SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(lead))
        val home = HomeState.of(listOf(recent), lead = lead, continueFailed = true)
        home.topRow = ON_TRY_AGAIN

        val cwCard = cwFilm("cw1", "CW First")
        val cw = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(cwCard))
        home.update(listOf(cw, recent), newLead = lead, newContinueFailed = false, tryAgainHadFocus = true)

        assertFalse(home.continueFailed)
        assertTrue(home.hasContinueRow)
        assertEquals(0, home.topRow)
        assertEquals("cw1", home.headCard?.id)
    }

    @Test
    fun retrySucceedsWhileFocusElsewhereKeepsHeadAndFocusUntilRowEntered() {
        val lead = posterFilm("r1", "Lead")
        val recent = SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(lead))
        val home = HomeState.of(listOf(recent), lead = lead, continueFailed = true)
        home.topRow = ON_LEAD

        val cwCard = cwFilm("cw1", "CW First")
        val cw = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(cwCard))
        home.update(listOf(cw, recent), newLead = lead, newContinueFailed = false, tryAgainHadFocus = false)

        assertTrue(home.hasContinueRow)
        assertEquals(ON_LEAD, home.topRow)
        assertEquals("r1", home.headCard?.id)

        home.cardFocused(0, 0)
        assertEquals("cw1", home.headCard?.id)
    }

    @Test
    fun retryReturnsEmptySwitchesLayoutAndMovesTryAgainToPlay() {
        val lead = posterFilm("r1", "Lead")
        val recent = SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(lead))
        val home = HomeState.of(listOf(recent), lead = lead, continueFailed = true)
        home.topRow = ON_TRY_AGAIN

        home.update(listOf(recent), newLead = lead, newContinueFailed = false, tryAgainHadFocus = true)
        assertFalse(home.continueFailed)
        assertFalse(home.hasContinueRow)
        assertEquals(ON_LEAD, home.topRow)
        assertEquals(LeadButton.Play, home.leadButton)
    }

    @Test
    fun retryFailsAgainBumpsFailureCountWithoutMovingFocus() {
        val lead = posterFilm("r1", "Lead")
        val recent = SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(lead))
        val home = HomeState.of(listOf(recent), lead = lead, continueFailed = true)
        home.topRow = ON_TRY_AGAIN

        home.update(listOf(recent), newLead = lead, newContinueFailed = true, retryAttempted = true)
        assertEquals(ON_TRY_AGAIN, home.topRow)
        assertEquals(1, home.continueFailureCount)
    }

    @Test
    fun continueFailedRefreshStillUpdatesRowsAndLead() {
        val lead1 = posterFilm("r1", "Lead 1")
        val lead2 = posterFilm("r2", "Lead 2")
        val oldRecent = SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(lead1))
        val newRecent = SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(lead2, lead1))
        val home = HomeState.of(listOf(oldRecent), lead = lead1, continueFailed = true)

        home.update(listOf(newRecent), newLead = lead2, newContinueFailed = true, retryAttempted = false)

        assertEquals("r2", home.rows[0].row.cards.first().id)
        assertEquals("r2", home.headCard?.id)
        assertEquals(0, home.continueFailureCount)
    }

    @Test
    fun vanishedCardOnRefreshClampsToNeighbor() {
        val c1 = cwFilm("c1")
        val c2 = cwFilm("c2")
        val c3 = cwFilm("c3")
        val cw = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(c1, c2, c3))
        val home = HomeState.of(listOf(cw))
        home.cardFocused(0, 2)

        val refreshed = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(c1, c2))
        home.update(listOf(refreshed), newLead = null, newContinueFailed = false)

        assertEquals(1, home.rows[0].place)
        assertEquals("c2", home.headCard?.id)
    }

    @Test
    fun saverRestoresExactRowCardButtonAndSettledCard() {
        val c1 = cwFilm("c1")
        val c2 = cwFilm("c2")
        val r1 = posterFilm("r1")
        val r2 = posterFilm("r2")
        val cw = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(c1, c2))
        val recent = SampleRow(SharedR.string.heading_recently_added, wide = false, cards = listOf(r1, r2))
        val saver = HomeState.saver(listOf(cw, recent), lead = null, continueFailed = false)
        val home = HomeState.of(listOf(cw, recent))
        home.cardFocused(1, 1)
        home.settledCard = r2

        val saved = with(saver) { SaverScope { true }.save(home) }!!
        val restored = saver.restore(saved)!!

        assertEquals(1, restored.topRow)
        assertEquals(1, restored.rows[1].place)
        assertEquals("r2", restored.settledCard?.id)
    }

    @Test
    fun whiteBitmapShadeKeepsEveryWordAndDisplayRatio() {
        val white = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        white.eraseColor(AndroidColor.WHITE)
        try {
            val tones = toneBounds(Tokens)
            val neutral = ambientRow(Tokens, TitleColour.Neutral)
            val textPrimary = Color(0xFFECE8E1)
            val strengths = computeHomeStrengths(white, tones, textPrimary, textPrimary, rtl = false, focusRing = ROSE)

            assertTrue("rail >= 4.5:1", homePixelContrast(textPrimary, Color.White, neutral.ground, strengths.rail) >= 4.5)
            assertTrue("words >= 4.5:1", homePixelContrast(textPrimary, Color.White, neutral.ground, strengths.words) >= 4.5)
            assertTrue("row >= 4.5:1", homePixelContrast(textPrimary, Color.White, neutral.ground, strengths.row) >= 4.5)
        } finally {
            white.recycle()
        }
    }

    @Test
    fun brightSpotInFixedTitleAndWidenedButtonsBandRaisesWordsStrength() {
        val darkWithTitleSpot = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        darkWithTitleSpot.eraseColor(AndroidColor.BLACK)
        Canvas(darkWithTitleSpot).drawRect(
            750f,
            CW_SHADE_TITLE_TOP.toFloat() + 10f,
            900f,
            CW_SHADE_TITLE_TOP.toFloat() + 120f,
            Paint().apply { color = AndroidColor.WHITE },
        )

        val darkWithButtonSpot = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        darkWithButtonSpot.eraseColor(AndroidColor.BLACK)
        Canvas(darkWithButtonSpot).drawRect(
            1100f,
            CW_SHADE_WORDS_MID.toFloat() + 10f,
            1320f,
            CW_SHADE_WORDS_BOTTOM.toFloat() - 10f,
            Paint().apply { color = AndroidColor.WHITE },
        )

        val dark = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        dark.eraseColor(AndroidColor.BLACK)
        try {
            val tones = toneBounds(Tokens)
            val textPrimary = Color(0xFFECE8E1)
            val allDark = computeHomeStrengths(dark, tones, textPrimary, textPrimary, rtl = false, focusRing = ROSE)
            val titleSpot = computeHomeStrengths(darkWithTitleSpot, tones, textPrimary, textPrimary, rtl = false, focusRing = ROSE)
            val buttonSpot = computeHomeStrengths(darkWithButtonSpot, tones, textPrimary, textPrimary, rtl = false, focusRing = ROSE)

            assertTrue("title spot raises words strength", titleSpot.words > allDark.words)
            assertTrue("button spot past x 980 raises words strength", buttonSpot.words > allDark.words)
            assertEquals("row unaffected by spot above row", allDark.row, titleSpot.row, 0.001f)
        } finally {
            darkWithTitleSpot.recycle()
            darkWithButtonSpot.recycle()
            dark.recycle()
        }
    }

    @Test
    fun shadePatchPlaceInterpolatesSmoothlyBetweenContinueAndPoster() {
        val strengths = HomeShadeStrengths(rail = 0.5f, words = 0.8f, row = 0.6f)
        val cwPatches = homeShadePatches(strengths, posterProgress = 0f, buttonsRight = HOME_BUTTONS_RIGHT_FALLBACK, unit = 1f)
        val midPatches = homeShadePatches(strengths, posterProgress = 0.5f, buttonsRight = HOME_BUTTONS_RIGHT_FALLBACK, unit = 1f)
        val posterPatches = homeShadePatches(strengths, posterProgress = 1f, buttonsRight = HOME_BUTTONS_RIGHT_FALLBACK, unit = 1f)

        assertEquals(HOME_BUTTONS_RIGHT_FALLBACK.toFloat(), cwPatches[1].right, 0f)
        assertEquals(HOME_WORDS_RIGHT.toFloat(), posterPatches[1].right, 0f)
        assertTrue("midpoint right should sit between CW and Poster", midPatches[1].right in (HOME_WORDS_RIGHT.toFloat() + 1f)..(HOME_BUTTONS_RIGHT_FALLBACK.toFloat() - 1f))
        assertEquals(cwPatches[1].strength, posterPatches[1].strength, 0f)
        assertEquals(cwPatches[2].strength, posterPatches[2].strength, 0f)
    }

    @Test
    fun strengthCacheClearsWithPicturesForgetAllAndSeparatesButtonWidths() {
        val narrow = HomeShadeStrengths(0.1f, 0.2f, 0.3f)
        val wide = HomeShadeStrengths(0.4f, 0.5f, 0.6f)
        HomeStrengthCache.put("srv", "a.png", 1920, 1080, false, buttonsRight = 1080, strengths = narrow)
        HomeStrengthCache.put("srv", "a.png", 1920, 1080, false, buttonsRight = 1360, strengths = wide)
        assertEquals(narrow, HomeStrengthCache.get("srv", "a.png", 1920, 1080, false, buttonsRight = 1080))
        assertEquals(wide, HomeStrengthCache.get("srv", "a.png", 1920, 1080, false, buttonsRight = 1360))

        Pictures.forgetAll()
        assertNull(HomeStrengthCache.get("srv", "a.png", 1920, 1080, false, buttonsRight = 1080))
    }

    @Test
    fun heldDirectionKeysClearReleasesHeldKey() {
        val held = HeldDirectionKeys()
        held.onAndroidKey(AndroidKeyEvent(0, 0, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_RIGHT, 0))
        assertTrue(held.isHeld)
        held.clear()
        assertFalse(held.isHeld)
    }

    @Test
    fun heldDirectionKeyBlocksRestUntilReleaseEvenPast300Ms() = runTest {
        val held = HeldDirectionKeys()
        val a = posterFilm("a")
        val b = posterFilm("b")
        val controller = HomeBackdropController(backgroundScope, a, HomeZone.Poster)
        var prepared = 0

        held.onAndroidKey(AndroidKeyEvent(0, 0, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_RIGHT, 0))
        assertTrue(held.isHeld)

        val heldJob = launch {
            controller.requestTransition(
                b, HomeZone.Poster, held.isHeld, reducedMotion = true, crossfadeMs = 0,
                prepare = { card, zone ->
                    prepared++
                    ready(HomeBackdropFrame(card, zone, null, TitleColour.Neutral, HomeShadeStrengths.Safe, false))
                },
                onSettled = {},
            )
        }
        advanceTimeBy(HOME_BACKDROP_REST_MS + 200)
        runCurrent()
        heldJob.cancel()
        assertEquals("must not prepare while held", 0, prepared)

        held.onAndroidKey(AndroidKeyEvent(0, 500, AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_RIGHT, 0))
        assertFalse(held.isHeld)
        launch {
            controller.requestTransition(
                b, HomeZone.Poster, held.isHeld, reducedMotion = true, crossfadeMs = 0,
                prepare = { card, zone ->
                    prepared++
                    ready(HomeBackdropFrame(card, zone, null, TitleColour.Neutral, HomeShadeStrengths.Safe, false))
                },
                onSettled = {},
            )
        }
        advanceTimeBy(HOME_BACKDROP_REST_MS - 1)
        runCurrent()
        assertEquals(0, prepared)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, prepared)
        assertEquals("b", controller.shown.card?.id)
    }

    @Test
    fun prepareCompletesBeforeCrossfadeStartsAndLateAnswerIsIgnored() = runTest {
        val a = posterFilm("a")
        val b = posterFilm("b")
        val c = posterFilm("c")
        val controller = HomeBackdropController(
            backgroundScope,
            a,
            HomeZone.Poster,
            initialStrengths = HomeShadeStrengths(0.4f, 0.4f, 0.4f),
        )
        val gateB = CompletableDeferred<PreparedBackdrop>()
        val targetStrengths = HomeShadeStrengths(0.72f, 0.72f, 0.72f)

        val jobB = launch {
            controller.requestTransition(
                b, HomeZone.Poster, isKeyHeld = false, reducedMotion = true, crossfadeMs = 320,
                prepare = { _, _ -> withContext(NonCancellable) { gateB.await() } },
                onSettled = {},
            )
        }
        advanceTimeBy(HOME_BACKDROP_REST_MS)
        runCurrent()
        assertEquals("a", controller.shown.card?.id)
        assertEquals(0.4f, controller.shown.strengths.words, 0f)

        jobB.cancel()
        val jobC = launch {
            controller.requestTransition(
                c, HomeZone.Poster, isKeyHeld = false, reducedMotion = true, crossfadeMs = 320,
                prepare = { card, zone -> ready(HomeBackdropFrame(card, zone, null, TitleColour.Hue(4), targetStrengths, false)) },
                onSettled = {},
            )
        }
        advanceTimeBy(HOME_BACKDROP_REST_MS)
        runCurrent()
        jobC.join()

        gateB.complete(ready(HomeBackdropFrame(b, HomeZone.Poster, null, TitleColour.Hue(1), HomeShadeStrengths.Safe, false)))
        runCurrent()
        assertEquals("c", controller.shown.card?.id)
        assertEquals(0.72f, controller.shown.strengths.words, 0f)
        assertNotEquals(SAFE_STRENGTH, controller.shown.strengths.words, 0.01f)
    }

    @Test
    fun rapidWalkOnlyLoadsSettledCardAndReturningStartsNoFade() = runTest {
        val cards = List(20) { posterFilm("c$it") }
        val controller = HomeBackdropController(backgroundScope, cards[0], HomeZone.Poster)
        var loads = 0

        for (i in 1 until 20) {
            val job = launch {
                controller.requestTransition(
                    cards[i], HomeZone.Poster, isKeyHeld = false, reducedMotion = true, crossfadeMs = 0,
                    prepare = { card, zone ->
                        loads++
                        ready(HomeBackdropFrame(card, zone, null, TitleColour.Neutral, HomeShadeStrengths.Safe, false))
                    },
                    onSettled = {},
                )
            }
            advanceTimeBy(50)
            runCurrent()
            if (i < 19) job.cancel()
        }
        advanceTimeBy(HOME_BACKDROP_REST_MS)
        runCurrent()
        assertEquals("20-card walk must only load the final settled card", 1, loads)
        assertEquals("c19", controller.shown.card?.id)

        controller.requestTransition(
            cards[19], HomeZone.Poster, isKeyHeld = false, reducedMotion = true, crossfadeMs = 0,
            prepare = { card, zone ->
                loads++
                ready(HomeBackdropFrame(card, zone, null, TitleColour.Neutral, HomeShadeStrengths.Safe, false))
            },
            onSettled = {},
        )
        assertEquals(1, loads)
    }

    @Test
    fun midFadeKeyOnSameCardStillFinishesCrossfade() = runTest {
        val clock = VirtualFrameClock(this)
        val fadeScope = CoroutineScope(backgroundScope.coroutineContext + clock)
        val a = posterFilm("a")
        val b = posterFilm("b")
        val controller = HomeBackdropController(fadeScope, a, HomeZone.Poster, initialColor = TitleColour.Hue(1))

        val first = launch {
            controller.requestTransition(
                b, HomeZone.Poster, isKeyHeld = false, reducedMotion = false, crossfadeMs = 320,
                prepare = { card, zone -> ready(HomeBackdropFrame(card, zone, null, TitleColour.Hue(2), HomeShadeStrengths.Safe, false)) },
                onSettled = {},
            )
        }
        advanceTimeBy(HOME_BACKDROP_REST_MS + 100)
        runCurrent()
        assertEquals("b", controller.shown.card?.id)
        assertEquals("a", controller.previous?.card?.id)
        assertTrue("fade should be partway", controller.crossfade.value < 1f)

        // Cancel request (same as direction key changing isHeld mid-fade) and release on the same card.
        first.cancel()
        runCurrent()
        controller.requestTransition(
            b, HomeZone.Poster, isKeyHeld = false, reducedMotion = false, crossfadeMs = 320,
            prepare = { card, zone -> ready(HomeBackdropFrame(card, zone, null, TitleColour.Hue(2), HomeShadeStrengths.Safe, false)) },
            onSettled = {},
        )
        advanceTimeBy(400)
        runCurrent()

        assertEquals("b", controller.shown.card?.id)
        assertNull("interrupted crossfade must finish and clear previous", controller.previous)
        assertEquals(1f, controller.crossfade.value, 0f)
    }

    @Test
    fun midFadeFocusMoveWaitsForRunningFadeToFinishBeforeNextStarts() = runTest {
        val clock = VirtualFrameClock(this)
        val fadeScope = CoroutineScope(backgroundScope.coroutineContext + clock)
        val a = posterFilm("a")
        val b = posterFilm("b")
        val c = posterFilm("c")
        val controller = HomeBackdropController(fadeScope, a, HomeZone.Poster, initialColor = TitleColour.Hue(1))

        val toB = launch {
            controller.requestTransition(
                b, HomeZone.Poster, isKeyHeld = false, reducedMotion = false, crossfadeMs = 600,
                prepare = { card, zone -> ready(HomeBackdropFrame(card, zone, null, TitleColour.Hue(2), HomeShadeStrengths.Safe, false)) },
                onSettled = {},
            )
        }
        advanceTimeBy(HOME_BACKDROP_REST_MS + 100)
        runCurrent()
        assertEquals("b", controller.shown.card?.id)
        assertEquals("a", controller.previous?.card?.id)

        // Moving to C mid-fade lets B's 600 ms fade finish before committing C.
        toB.cancel()
        val toC = launch {
            controller.requestTransition(
                c, HomeZone.Poster, isKeyHeld = false, reducedMotion = false, crossfadeMs = 600,
                prepare = { card, zone -> ready(HomeBackdropFrame(card, zone, null, TitleColour.Hue(3), HomeShadeStrengths.Safe, false)) },
                onSettled = {},
            )
        }
        // After C's 300 ms rest (400 ms into B's 600 ms fade), B is still finishing and C waits.
        advanceTimeBy(HOME_BACKDROP_REST_MS)
        runCurrent()
        assertEquals("b", controller.shown.card?.id)

        // Once B finishes and C fades in, C settles cleanly with previous == null.
        advanceTimeBy(1_200)
        runCurrent()
        toC.join()
        assertEquals("c", controller.shown.card?.id)
        assertNull(controller.previous)
        assertEquals(1f, controller.crossfade.value, 0f)
    }

    // Along Home from an ordinary title to one whose picture carries its name, and on to another ordinary one: a name is
    // printed from the press that moves to it, and goes once, with the picture that says it instead.
    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aPrintedTitleGoesOnceWithItsLetteredPictureAndTheNextNeverFlickers() = runTest {
        val fadeScope = CoroutineScope(backgroundScope.coroutineContext + VirtualFrameClock(this))
        val before = cwFilm("before")
        val lettered = cwFilm("lettered").let { it.copy(art = it.art.copy(lettered = true)) }
        val after = cwFilm("after")
        val picture = checkNotNull(decodeStagePicture(solidPicture(Color.Black, 16, 9), 16, 9, rtl = false) { null })
        val controller = HomeBackdropController(fadeScope, before, HomeZone.Continue)
        suspend fun printedWhileMovingTo(card: SampleCard): List<Float> {
            val move = launch {
                controller.requestTransition(
                    card, HomeZone.Continue, isKeyHeld = false, reducedMotion = false, crossfadeMs = 320,
                    prepare = { target, zone ->
                        ready(HomeBackdropFrame(target, zone, picture, TitleColour.Neutral, HomeShadeStrengths.Safe, false))
                    },
                    onSettled = {},
                )
            }
            val printed = List(60) {
                controller.printedTitle(card).also {
                    advanceTimeBy(16)
                    runCurrent()
                }
            }
            move.join()
            return printed
        }

        val arriving = printedWhileMovingTo(lettered)
        assertEquals(1f, arriving.first(), 0f)
        assertEquals(0f, arriving.last(), 0f)
        assertEquals("it came back: $arriving", arriving.sortedDescending(), arriving)
        assertTrue("it cut: $arriving", arriving.count { it > 0f && it < 1f } >= 5)

        assertEquals(setOf(1f), printedWhileMovingTo(after).toSet())
    }

    @Test
    fun aLetteredPictureThatFailsLeavesTheTitlePrinted() {
        val lettered = cwFilm("lettered").let { it.copy(art = it.art.copy(lettered = true)) }
        val scope = CoroutineScope(EmptyCoroutineContext)
        val controller = HomeBackdropController(scope, lettered, HomeZone.Continue, initialLonePoster = true)

        assertEquals(1f, controller.printedTitle(lettered), 0f)
    }

    @Test
    fun laterAnswerShowsNewGroundImmediatelyThenCommitsArrivedFrame() = runTest {
        val a = posterFilm("a")
        val b = posterFilm("b")
        val gate = CompletableDeferred<HomeBackdropFrame?>()
        val controller = HomeBackdropController(backgroundScope, a, HomeZone.Poster, initialColor = TitleColour.Hue(1))

        val job = launch {
            controller.requestTransition(
                b, HomeZone.Poster, isKeyHeld = false, reducedMotion = true, crossfadeMs = 0,
                prepare = { card, zone ->
                    PreparedBackdrop(
                        frame = HomeBackdropFrame(card, zone, null, TitleColour.Hue(9), HomeShadeStrengths.Safe, false),
                        retryLater = { gate.await() },
                    )
                },
                onSettled = {},
            )
        }
        advanceTimeBy(HOME_BACKDROP_REST_MS)
        runCurrent()
        // New title's ground is committed immediately instead of keeping A's picture.
        assertEquals("b", controller.shown.card?.id)
        assertEquals(TitleColour.Hue(9), controller.shown.color)

        val arrivedStrengths = HomeShadeStrengths(0.55f, 0.65f, 0.45f)
        gate.complete(HomeBackdropFrame(b, HomeZone.Poster, null, TitleColour.Hue(9), arrivedStrengths, false))
        runCurrent()
        job.join()
        assertEquals(0.65f, controller.shown.strengths.words, 0f)
    }

    @Test
    fun failedWideFallbackPosterDoesNotReloadOnKeyRelease() = runTest {
        val a = cwFilm("a")
        val controller = HomeBackdropController(
            backgroundScope,
            a,
            HomeZone.Continue,
            initialLonePoster = true,
            initialComplete = true,
        )
        var loads = 0

        controller.requestTransition(
            a, HomeZone.Continue, isKeyHeld = false, reducedMotion = true, crossfadeMs = 0,
            prepare = { card, zone ->
                loads++
                ready(HomeBackdropFrame(card, zone, null, TitleColour.Neutral, HomeShadeStrengths.Safe, true))
            },
            onSettled = {},
        )
        assertEquals("same (card, zone) must not reload even when lone poster fell back", 0, loads)
    }

    @Test
    fun keyPressWhileLaterRetryingNeverLosesPicture() = runTest {
        val a = posterFilm("a")
        val retryGate = CompletableDeferred<HomeBackdropFrame?>()
        val arrivedStrengths = HomeShadeStrengths(0.4f, 0.5f, 0.6f)
        val controller = HomeBackdropController(
            backgroundScope,
            a,
            HomeZone.Poster,
            initialColor = TitleColour.Hue(1),
            initialComplete = false,
        )
        var prepares = 0

        controller.scheduleTransition(
            a, HomeZone.Poster, isKeyHeld = false, reducedMotion = true, crossfadeMs = 0,
            restMs = 0L, forceReload = true,
            prepare = { card, zone ->
                prepares++
                PreparedBackdrop(
                    frame = HomeBackdropFrame(card, zone, null, TitleColour.Hue(2), HomeShadeStrengths.Safe, false),
                    retryLater = { retryGate.await() },
                )
            },
            onSettled = {},
        )
        runCurrent()
        assertEquals(1, prepares)

        // Pressing and releasing a key while focus stays on A must not cancel the retry or skip completing A.
        controller.scheduleTransition(
            a, HomeZone.Poster, isKeyHeld = true, reducedMotion = true, crossfadeMs = 0,
            prepare = { _, _ -> error("must not restart prepare while retrying") },
            onSettled = {},
        )
        controller.scheduleTransition(
            a, HomeZone.Poster, isKeyHeld = false, reducedMotion = true, crossfadeMs = 0,
            prepare = { _, _ -> error("must not restart prepare on release") },
            onSettled = {},
        )
        runCurrent()

        retryGate.complete(HomeBackdropFrame(a, HomeZone.Poster, null, TitleColour.Hue(2), arrivedStrengths, false))
        runCurrent()
        assertEquals(0.5f, controller.shown.strengths.words, 0f)
    }

    @Test
    fun keyPressWhileSlowLoadRunningNeverLosesPicture() = runTest {
        val a = posterFilm("a")
        val loadGate = CompletableDeferred<PreparedBackdrop>()
        val arrivedStrengths = HomeShadeStrengths(0.3f, 0.7f, 0.4f)
        val controller = HomeBackdropController(
            backgroundScope,
            a,
            HomeZone.Poster,
            initialComplete = false,
        )
        var prepares = 0

        controller.scheduleTransition(
            a, HomeZone.Poster, isKeyHeld = false, reducedMotion = true, crossfadeMs = 0,
            restMs = 0L, forceReload = true,
            prepare = { _, _ ->
                prepares++
                loadGate.await()
            },
            onSettled = {},
        )
        runCurrent()
        assertEquals(1, prepares)

        controller.scheduleTransition(
            a, HomeZone.Poster, isKeyHeld = true, reducedMotion = true, crossfadeMs = 0,
            prepare = { _, _ -> error("must keep slow load running") },
            onSettled = {},
        )
        controller.scheduleTransition(
            a, HomeZone.Poster, isKeyHeld = false, reducedMotion = true, crossfadeMs = 0,
            prepare = { _, _ -> error("must keep slow load running") },
            onSettled = {},
        )
        loadGate.complete(ready(HomeBackdropFrame(a, HomeZone.Poster, null, TitleColour.Hue(4), arrivedStrengths, false)))
        runCurrent()
        assertEquals(0.7f, controller.shown.strengths.words, 0f)
    }

    @Test
    fun normalRefreshAfterViewerMovesKeepsSelectedResumeCard() {
        val first = cwFilm("first", started = true, watched = 0.2f)
        val second = cwFilm("second", started = true, watched = 0.5f)
        val cw = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(first, second))
        val home = HomeState.of(listOf(cw))

        // Return from playback, then viewer moves Down -> Right (second) -> Up (Resume is now `second`).
        home.noteReturnedFromPlay()
        home.focusDownFromLead()
        home.cardFocused(0, 1)
        home.focusUpFromRow(0)
        assertEquals("second", home.headCard?.id)

        // Slow refresh updates progress on `first` only; Resume must NOT switch back to `first`.
        val refreshedFirst = cwFilm("first", started = true, watched = 0.25f)
        val refreshedCw = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(refreshedFirst, second))
        home.update(listOf(refreshedCw), newLead = refreshedFirst, newContinueFailed = false)
        assertEquals("second", home.headCard?.id)
    }

    @Test
    fun normalRefreshWithoutMovingAfterPlayReplacesWithNewestTitle() {
        val first = cwFilm("first", started = true, watched = 0.2f)
        val second = cwFilm("second", started = true, watched = 0.5f)
        val cw = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(first, second))
        val home = HomeState.of(listOf(cw))

        home.noteReturnedFromPlay()
        val refreshedCw = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(second, first))
        home.update(listOf(refreshedCw), newLead = second, newContinueFailed = false)
        assertEquals("second", home.headCard?.id)
    }

    @Test
    fun normalRefreshRemovingStartOverMovesLeadButtonToPlayAndRequestsFocus() {
        val started = cwFilm("a", started = true)
        val unstarted = cwFilm("b", started = false, watched = null)
        val home = HomeState.of(listOf(SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(started))))
        home.hasFocus = true
        home.focusLeadButton(LeadButton.StartOver)
        val beforePending = home.pendingFocus

        home.update(
            listOf(SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(unstarted))),
            newLead = unstarted,
            newContinueFailed = false,
        )
        assertEquals(LeadButton.Play, home.leadButton)
        assertTrue("pendingFocus must bump so Play regains focus", home.pendingFocus > beforePending)
    }

    @Test
    fun rowStateReusesFocusRequestersByCardKeyAcrossReorder() {
        val a = cwFilm("a")
        val b = cwFilm("b")
        val home = HomeState.of(listOf(SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(a, b))))
        val bRequesterBefore = home.rows[0].requesterFor(b.cardKey())
        home.hasFocus = true
        home.focusDownFromLead()
        home.cardFocused(0, 1)

        // Refresh reverses order so `b` moves to index 0; its FocusRequester must stay attached to `b`.
        home.update(
            listOf(SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(b, a))),
            newLead = b,
            newContinueFailed = false,
        )
        assertEquals(0, home.rows[0].place)
        assertTrue(bRequesterBefore === home.rows[0].requesterFor(b.cardKey()))
    }

    @Test
    fun largeTextStillUpdatesGroundColorAfterRest() = runTest {
        val a = posterFilm("a")
        val b = posterFilm("b")
        val controller = HomeBackdropController(backgroundScope, a, HomeZone.Poster, initialColor = TitleColour.Hue(0))

        launch {
            controller.requestTransition(
                b, HomeZone.Poster, isKeyHeld = false, reducedMotion = true, crossfadeMs = 0,
                prepare = { card, zone -> ready(HomeBackdropFrame(card, zone, null, TitleColour.Hue(12), HomeShadeStrengths.Safe, false)) },
                onSettled = {},
            )
        }
        advanceTimeBy(HOME_BACKDROP_REST_MS)
        runCurrent()
        assertEquals("b", controller.shown.card?.id)
        assertNull(controller.shown.picture)
        assertEquals(TitleColour.Hue(12), controller.shown.color)
    }
}
