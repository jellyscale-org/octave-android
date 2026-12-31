package dev.octave.tv

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.graphics.Color
import dev.octave.tv.home.CW_SHADE_TITLE_TOP
import dev.octave.tv.home.CardKey
import dev.octave.tv.home.HOME_BACKDROP_REST_MS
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
import dev.octave.tv.home.cardKey
import dev.octave.tv.home.computeHomeStrengths
import dev.octave.tv.home.hasStartOver
import dev.octave.tv.home.homePixelContrast
import dev.octave.tv.home.homeShadePatches
import dev.octave.tv.home.startOverPlayAsk
import dev.octave.tv.home.transitionStrength
import dev.octave.tv.pictures.Pictures
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleFirstEpisode
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleProgress
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.title.stage.SAFE_STRENGTH
import dev.octave.tv.title.stage.toneBounds
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.ui.theme.ambientRow
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// Unit tests for Home's state, card keys, Start over rule, Continue watching retry rules, three-clock backdrop
// controller, held-key gating, and fixed-place shade strength calculations.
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
        home.topRow = ON_LEAD // Focus stayed on Play.

        val cwCard = cwFilm("cw1", "CW First")
        val cw = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(cwCard))
        home.update(listOf(cw, recent), newLead = lead, newContinueFailed = false, tryAgainHadFocus = false)

        assertTrue(home.hasContinueRow)
        assertEquals(ON_LEAD, home.topRow)
        assertEquals("r1", home.headCard?.id)

        // Once focus enters Continue watching, title & buttons become that card's.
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
    fun vanishedCardOnRefreshClampsToNeighbor() {
        val c1 = cwFilm("c1")
        val c2 = cwFilm("c2")
        val c3 = cwFilm("c3")
        val cw = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = listOf(c1, c2, c3))
        val home = HomeState.of(listOf(cw))
        home.cardFocused(0, 2) // focused on c3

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

        val saved = with(saver) { androidx.compose.runtime.saveable.SaverScope { true }.save(home) }!!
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
            val textDisplay = Color(0xFFECE8E1)
            val strengths = computeHomeStrengths(white, tones, textPrimary, textDisplay, rtl = false)

            assertTrue("rail >= 4.5:1", homePixelContrast(textPrimary, Color.White, neutral.ground, strengths.rail) >= 4.5)
            assertTrue("cwWords >= 4.5:1", homePixelContrast(textPrimary, Color.White, neutral.ground, strengths.cwWords) >= 4.5)
            assertTrue("cwRow >= 4.5:1", homePixelContrast(textPrimary, Color.White, neutral.ground, strengths.cwRow) >= 4.5)
            assertTrue("posterWords >= 4.5:1", homePixelContrast(textPrimary, Color.White, neutral.ground, strengths.posterWords) >= 4.5)
            assertTrue("posterRow >= 4.5:1", homePixelContrast(textPrimary, Color.White, neutral.ground, strengths.posterRow) >= 4.5)
        } finally {
            white.recycle()
        }
    }

    @Test
    fun brightSpotInFixedBoxRaisesStrengthEvenPastShortTitle() {
        val darkWithSpot = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        darkWithSpot.eraseColor(AndroidColor.BLACK)
        // Bright white rectangle at x=750..900 (far right of short title, still inside the fixed 860 box).
        val canvas = Canvas(darkWithSpot)
        canvas.drawRect(750f, CW_SHADE_TITLE_TOP.toFloat() + 10f, 900f, CW_SHADE_TITLE_TOP.toFloat() + 120f, Paint().apply { color = AndroidColor.WHITE })

        val dark = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        dark.eraseColor(AndroidColor.BLACK)
        try {
            val tones = toneBounds(Tokens)
            val textPrimary = Color(0xFFECE8E1)
            val withSpot = computeHomeStrengths(darkWithSpot, tones, textPrimary, textPrimary, rtl = false)
            val allDark = computeHomeStrengths(dark, tones, textPrimary, textPrimary, rtl = false)

            assertTrue("expected spot inside fixed box to raise cwWords (${withSpot.cwWords} > ${allDark.cwWords})", withSpot.cwWords > allDark.cwWords)
            assertEquals("poster row unaffected by dark bottom", allDark.posterRow, withSpot.posterRow, 0.001f)
        } finally {
            darkWithSpot.recycle()
            dark.recycle()
        }
    }

    @Test
    fun shadePatchPlaceDoesNotChangeAndTransitionHoldsStronger() {
        val strengths = HomeShadeStrengths(rail = 0.5f, cwWords = 0.8f, cwRow = 0.6f, posterWords = 0.4f, posterRow = 0.7f)
        val patches = homeShadePatches(strengths, HomeZone.Continue, HomeZone.Continue, 1f, unit = 1f)
        val wordsPatch = patches[1]
        assertEquals(HOME_WORDS_RIGHT.toFloat(), wordsPatch.right, 0f)
        assertEquals(CW_SHADE_TITLE_TOP.toFloat(), wordsPatch.top, 0f)

        assertEquals(0.8f, transitionStrength(0.8f, 0.4f, 0.5f), 0f)
        assertEquals(0.4f, transitionStrength(0.8f, 0.4f, 1.0f), 0f)
    }

    @Test
    fun strengthCacheClearsWithPicturesForgetAll() {
        val strengths = HomeShadeStrengths(0.1f, 0.2f, 0.3f, 0.4f, 0.5f)
        HomeStrengthCache.put("srv", "a.png", 1920, 1080, false, strengths)
        assertEquals(strengths, HomeStrengthCache.get("srv", "a.png", 1920, 1080, false))

        Pictures.forgetAll()
        assertNull(HomeStrengthCache.get("srv", "a.png", 1920, 1080, false))
    }

    @Test
    fun heldDirectionKeyBlocksRestUntilReleaseEvenPast300Ms() = runTest {
        val held = HeldDirectionKeys()
        val a = posterFilm("a")
        val b = posterFilm("b")
        val controller = HomeBackdropController(a)
        var prepared = 0

        // Press Right (repeatCount 0 — before Android's first repeat at ~400-500 ms).
        held.onKey(KeyEvent(AndroidKeyEvent(0, 0, AndroidKeyEvent.ACTION_DOWN, AndroidKeyEvent.KEYCODE_DPAD_RIGHT, 0)))
        assertTrue(held.isHeld)

        val heldJob = launch {
            controller.requestTransition(
                b, HomeZone.Poster, held.isHeld, largeText = false, reducedMotion = true, crossfadeMs = 0,
                prepare = { card, _ ->
                    prepared++
                    HomeBackdropFrame(card, null, TitleColour.Neutral, HomeShadeStrengths.Safe, false)
                },
                onSettled = {},
            )
        }
        advanceTimeBy(HOME_BACKDROP_REST_MS + 200)
        runCurrent()
        heldJob.cancel()
        assertEquals("must not prepare while held", 0, prepared)

        // Release starts the 300 ms rest.
        held.onKey(KeyEvent(AndroidKeyEvent(0, 500, AndroidKeyEvent.ACTION_UP, AndroidKeyEvent.KEYCODE_DPAD_RIGHT, 0)))
        assertFalse(held.isHeld)
        launch {
            controller.requestTransition(
                b, HomeZone.Poster, held.isHeld, largeText = false, reducedMotion = true, crossfadeMs = 0,
                prepare = { card, _ ->
                    prepared++
                    HomeBackdropFrame(card, null, TitleColour.Neutral, HomeShadeStrengths.Safe, false)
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
        val controller = HomeBackdropController(a, initialStrengths = HomeShadeStrengths(0.4f, 0.4f, 0.4f, 0.4f, 0.4f))
        val gateB = CompletableDeferred<HomeBackdropFrame>()
        val targetStrengths = HomeShadeStrengths(0.72f, 0.72f, 0.72f, 0.72f, 0.72f)

        val jobB = launch {
            controller.requestTransition(
                b, HomeZone.Poster, isKeyHeld = false, largeText = false, reducedMotion = true, crossfadeMs = 320,
                prepare = { _, _ -> gateB.await() },
                onSettled = {},
            )
        }
        advanceTimeBy(HOME_BACKDROP_REST_MS)
        runCurrent()
        // While prepare is pending, shown card stays A and strength stays A's (never drops to 0.94 fallback).
        assertEquals("a", controller.shown.card?.id)
        assertEquals(0.4f, controller.shown.strengths.cwWords, 0f)

        // Focus moves to C before B finishes; C completes first.
        jobB.cancel()
        val jobC = launch {
            controller.requestTransition(
                c, HomeZone.Poster, isKeyHeld = false, largeText = false, reducedMotion = true, crossfadeMs = 320,
                prepare = { card, _ -> HomeBackdropFrame(card, null, TitleColour.Hue(4), targetStrengths, false) },
                onSettled = {},
            )
        }
        advanceTimeBy(HOME_BACKDROP_REST_MS)
        runCurrent()
        jobC.join()

        // B completes late — must NOT overwrite C.
        gateB.complete(HomeBackdropFrame(b, null, TitleColour.Hue(1), HomeShadeStrengths.Safe, false))
        runCurrent()
        assertEquals("c", controller.shown.card?.id)
        assertEquals(0.72f, controller.shown.strengths.cwWords, 0f)
        assertNotEquals(SAFE_STRENGTH, controller.shown.strengths.cwWords, 0.01f)
    }

    @Test
    fun rapidWalkOnlyLoadsSettledCardAndReturningStartsNoFade() = runTest {
        val cards = List(20) { posterFilm("c$it") }
        val controller = HomeBackdropController(cards[0])
        var loads = 0

        for (i in 1 until 20) {
            val job = launch {
                controller.requestTransition(
                    cards[i], HomeZone.Poster, isKeyHeld = false, largeText = false, reducedMotion = true, crossfadeMs = 0,
                    prepare = { card, _ ->
                        loads++
                        HomeBackdropFrame(card, null, TitleColour.Neutral, HomeShadeStrengths.Safe, false)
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

        // Requesting the already-shown card loads nothing.
        controller.requestTransition(
            cards[19], HomeZone.Poster, isKeyHeld = false, largeText = false, reducedMotion = true, crossfadeMs = 0,
            prepare = { card, _ ->
                loads++
                HomeBackdropFrame(card, null, TitleColour.Neutral, HomeShadeStrengths.Safe, false)
            },
            onSettled = {},
        )
        assertEquals(1, loads)
    }

    @Test
    fun largeTextStillUpdatesGroundColorAfterRest() = runTest {
        val a = posterFilm("a")
        val b = posterFilm("b")
        val controller = HomeBackdropController(a, initialColor = TitleColour.Hue(0))

        launch {
            controller.requestTransition(
                b, HomeZone.Poster, isKeyHeld = false, largeText = true, reducedMotion = true, crossfadeMs = 0,
                prepare = { card, _ -> HomeBackdropFrame(card, null, TitleColour.Hue(12), HomeShadeStrengths.Safe, false) },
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
