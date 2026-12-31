package dev.octave.tv.player

import androidx.compose.ui.input.key.Key
import dev.octave.player.Media
import dev.octave.player.PlayerPhase
import dev.octave.tv.FakePlayer
import java.util.Locale
import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val TWO_HOURS_MS = 7_200_000L
private const val HALFWAY_MS = 3_600_000L
private const val SKIP_MS = 10_000L
private const val PRESS_MS = 80L
private const val O_PATIENCE_MS = 500L
private const val FRAME_MS = 50L
private const val SHORT_PRESS_WINDOW_MS = 400L
private const val LOADING_LIVENESS_MS = 600L

private val DIRECTION_KEYS = listOf(
    Key.DirectionRight,
    Key.DirectionLeft,
    Key.MediaFastForward,
    Key.MediaRewind,
)

// Plain JVM rules and known-failure tests for picture skip arrow, seek hold, and loading mark handoff.
class PictureSkipRulesTest {
    private class Harness(startPositionMs: Long = HALFWAY_MS, playing: Boolean = true) {
        val player = FakePlayer().apply {
            load(Media("https://tv.example/film", startPositionMs))
            publish(state.copy(durationMs = TWO_HOURS_MS, playWhenReady = playing))
        }
        val controls = PlayerControls(startPositionMs, Locale.ENGLISH, "Unknown") { SKIP_MS }.also { ctrl ->
            player.setListener { ctrl.state = it }
            ctrl.player = player
            ctrl.state = player.state
        }

        var clockMs = 0L
            private set

        // Tracks O's mid-film patience timer from PlayerScreen.waiting(loading).
        private var loadingContinuousMs = 0L
        var oWaiting = false
            private set

        val loadingNow: Boolean
            get() = player.state.phase == PlayerPhase.BUFFERING || player.state.phase == PlayerPhase.IDLE

        val arrowShows: Boolean
            get() = !controls.failed && controls.shown == Shown.Nothing && controls.pictureSkip.snapshot != null

        val arrowRose: Boolean
            get() = arrowShows && controls.pictureSkip.rose

        val arrowLoads: Boolean
            get() = controls.arrowLoads

        val oShows: Boolean
            get() = controls.showsO(oWaiting)

        val loadingForMs: Long
            get() = loadingContinuousMs

        fun keyDown(key: Key, repeats: Int = 0, atMs: Long = clockMs): Boolean {
            if (atMs > clockMs) clockMs = atMs
            val handled = controls.keyDown(key, repeats, atMs)
            syncLoading()
            return handled
        }

        fun keyUp(key: Key, cancelled: Boolean = false, atMs: Long = clockMs) {
            if (atMs > clockMs) clockMs = atMs
            controls.released(key, cancelled, atMs)
            syncLoading()
        }

        fun back(): Boolean {
            val handled = controls.back()
            syncLoading()
            return handled
        }

        fun pauseForSound() {
            player.pauseForSound()
            syncLoading()
        }

        fun startBuffering(loading: Boolean = true) {
            player.buffer(loading = loading)
            syncLoading()
        }

        fun stopBuffering() {
            player.ready()
            syncLoading()
        }

        fun syncLoading() {
            if (!loadingNow) {
                loadingContinuousMs = 0L
                oWaiting = false
                controls.pictureSkip.handedOverToO = false
            }
            if (oShows) {
                controls.onOShown()
            }
        }

        // Advances simulated time in a single jump (for late frames) or one tick.
        fun advanceFrame(dtMs: Long, onAfterFrame: (() -> Unit)? = null) {
            require(dtMs >= 0L)
            clockMs += dtMs
            if (loadingNow) {
                loadingContinuousMs += dtMs
                if (loadingContinuousMs >= O_PATIENCE_MS) {
                    oWaiting = true
                }
            } else {
                loadingContinuousMs = 0L
                oWaiting = false
                controls.pictureSkip.handedOverToO = false
            }
            if (controls.seekUnderWay) {
                controls.seekFrame(clockMs)
            }
            if (controls.pictureSkip.visible) {
                controls.pictureSkip.frame(clockMs, loadingNow, reducedMotion = false)
            }
            if (oShows) {
                controls.onOShown()
            }
            onAfterFrame?.invoke()
        }

        // Advances simulated time in small ticks, calling `onAfterFrame` after every tick.
        fun advance(totalMs: Long, stepMs: Long = FRAME_MS, onAfterFrame: (() -> Unit)? = null) {
            if (totalMs == 0L) {
                advanceFrame(0L, onAfterFrame)
                return
            }
            var remaining = totalMs
            while (remaining > 0L) {
                val dt = minOf(stepMs, remaining)
                remaining -= dt
                advanceFrame(dt, onAfterFrame)
            }
        }

        // Holds `key` down for `durationMs`, delivering repeats and frames every `everyMs`.
        fun hold(key: Key, durationMs: Long, everyMs: Long = FRAME_MS, onAfterFrame: (() -> Unit)? = null) {
            keyDown(key, repeats = 0, atMs = clockMs)
            advanceFrame(0L, onAfterFrame)
            var remaining = durationMs
            while (remaining > 0L) {
                val dt = minOf(everyMs, remaining)
                remaining -= dt
                advanceFrame(dt, onAfterFrame)
                keyDown(key, repeats = 1, atMs = clockMs)
            }
        }

        fun shortPress(key: Key, gapAfterMs: Long = 0L, onAfterFrame: (() -> Unit)? = null) {
            keyDown(key, repeats = 0, atMs = clockMs)
            advanceFrame(0L, onAfterFrame)
            advance(PRESS_MS, onAfterFrame = onAfterFrame)
            keyUp(key, cancelled = false, atMs = clockMs)
            if (gapAfterMs > 0L) advance(gapAfterMs, onAfterFrame = onAfterFrame)
        }
    }

    @Test
    fun twoPressesOrFourQuickPressesThenBufferingShowsOnlyArrowNeverO() {
        val scenarios = listOf(
            Triple("2 presses 250 ms apart, buffer after 100 ms", 2 to 170L, 100L),
            Triple("2 presses 250 ms apart, buffer after 250 ms", 2 to 170L, 250L),
            Triple("4 presses 100 ms apart, buffer after 100 ms", 4 to 20L, 100L),
            Triple("4 presses 100 ms apart, buffer after 250 ms", 4 to 20L, 250L),
        )
        for ((name, pressSpec, delayBeforeBufferMs) in scenarios) {
            val (pressCount, gapAfterReleaseMs) = pressSpec
            val h = Harness()
            val checkMarks: () -> Unit = {
                assertFalse(
                    "$name at ${h.clockMs} ms: arrow and O showed together (arrowRose=${h.arrowRose}, oShows=${h.oShows})",
                    h.arrowShows && h.oShows,
                )
            }
            repeat(pressCount) { index ->
                val gap = if (index < pressCount - 1) gapAfterReleaseMs else 0L
                h.shortPress(Key.DirectionRight, gapAfterMs = gap, onAfterFrame = checkMarks)
            }
            h.advance(delayBeforeBufferMs, onAfterFrame = checkMarks)
            h.startBuffering(loading = true)
            val bufferStartMs = h.clockMs
            h.advance(600L, onAfterFrame = {
                checkMarks()
                val bufferedForMs = h.clockMs - bufferStartMs
                if (bufferedForMs >= 350L) {
                    assertTrue(
                        "$name after $bufferedForMs ms buffering: expected rose arrow (snapshot=${h.controls.pictureSkip.snapshot}, oShows=${h.oShows})",
                        h.arrowRose,
                    )
                    assertFalse(
                        "$name after $bufferedForMs ms buffering: expected O hidden",
                        h.oShows,
                    )
                }
            })
        }
    }

    @Test
    fun holdRightGoesUnheardThenRepeatsReturnAndReleaseDoesNothing() {
        val h = Harness()
        h.hold(Key.DirectionRight, durationMs = 1_000L)
        h.advance(2_500L)
        assertFalse("arrow should be gone after going unheard", h.arrowShows)
        assertEquals("bar should stay hidden after going unheard", Shown.Nothing, h.controls.shown)

        var elapsed = 0L
        while (elapsed < 800L) {
            h.advanceFrame(FRAME_MS)
            elapsed += FRAME_MS
            h.keyDown(Key.DirectionRight, repeats = 1, atMs = h.clockMs)
        }
        h.keyUp(Key.DirectionRight, cancelled = false, atMs = h.clockMs)

        assertEquals("bar must never open after unheard key repeats return", Shown.Nothing, h.controls.shown)
        assertFalse("arrow must stay hidden after unheard key repeats return", h.arrowShows)
        assertEquals("unheard hold must not seek", 0, h.player.seeks)
        assertEquals("film position must stay unchanged", HALFWAY_MS, h.player.position)
    }

    @Test
    fun holdFastForwardThenUpOrPauseForSoundNeverSkipsPerRepeatOrSeeksBack() {
        // Case A: Up during FastForward hold
        run {
            val h = Harness()
            h.hold(Key.MediaFastForward, durationMs = 1_000L)
            val seeksBeforeUp = h.player.seeks
            h.keyDown(Key.DirectionUp)
            assertEquals("Up should open the band", Shown.Band, h.controls.shown)

            val seeksAfterUp = h.player.seeks
            repeat(5) {
                h.advanceFrame(FRAME_MS)
                h.keyDown(Key.MediaFastForward, repeats = 1, atMs = h.clockMs)
            }
            val seeksAfterRepeats = h.player.seeks
            val markerBeforeRelease = h.controls.seekingTo
            assertEquals(
                "Case A: repeats after Up must never seek (before=$seeksAfterUp, after=$seeksAfterRepeats)",
                seeksAfterUp,
                seeksAfterRepeats,
            )

            h.keyUp(Key.MediaFastForward, cancelled = false, atMs = h.clockMs)
            assertEquals("Case A: band must remain shown", Shown.Band, h.controls.shown)
            assertTrue(
                "Case A: at most 1 seek total, got ${h.player.seeks}",
                h.player.seeks <= 1,
            )
            assertEquals(0, seeksBeforeUp)
            if (markerBeforeRelease != null && h.player.seeks > seeksAfterRepeats) {
                assertEquals(
                    "Case A: release must land where the marker stood",
                    markerBeforeRelease,
                    h.player.position,
                )
            }
        }

        // Case B: pauseForSound during FastForward hold
        run {
            val h = Harness()
            h.hold(Key.MediaFastForward, durationMs = 1_000L)
            val seeksBeforePause = h.player.seeks
            h.pauseForSound()
            assertEquals("pauseForSound should open the band", Shown.Band, h.controls.shown)
            assertFalse("film should be paused after pauseForSound", h.player.state.playWhenReady)

            val seeksAfterPause = h.player.seeks
            repeat(5) {
                h.advanceFrame(FRAME_MS)
                h.keyDown(Key.MediaFastForward, repeats = 1, atMs = h.clockMs)
            }
            val seeksAfterRepeats = h.player.seeks
            val markerBeforeRelease = h.controls.seekingTo
            assertEquals(
                "Case B: repeats after pauseForSound must never seek (before=$seeksAfterPause, after=$seeksAfterRepeats)",
                seeksAfterPause,
                seeksAfterRepeats,
            )

            h.keyUp(Key.MediaFastForward, cancelled = false, atMs = h.clockMs)
            assertEquals("Case B: band must remain shown", Shown.Band, h.controls.shown)
            assertFalse("Case B: film must stay paused", h.player.state.playWhenReady)
            assertTrue(
                "Case B: at most 1 seek total, got ${h.player.seeks}",
                h.player.seeks <= 1,
            )
            assertEquals(0, seeksBeforePause)
            if (markerBeforeRelease != null) {
                assertEquals(
                    "Case B: release must seek once to the marker's final place",
                    markerBeforeRelease,
                    h.player.position,
                )
            }
        }
    }

    @Test
    fun lateFrameOnThirdPressOrNearEndsMatchesActualMovement() {
        // Case A: Third short Right press with 2 s late frame before release
        run {
            val h = Harness(startPositionMs = HALFWAY_MS)
            h.shortPress(Key.DirectionRight, gapAfterMs = 120L)
            h.shortPress(Key.DirectionRight, gapAfterMs = 120L)
            val downAt = h.clockMs
            h.keyDown(Key.DirectionRight, repeats = 0, atMs = downAt)
            h.advanceFrame(0L)
            h.advanceFrame(2_000L)
            h.keyUp(Key.DirectionRight, cancelled = false, atMs = downAt + PRESS_MS)

            assertEquals("Case A: film position", HALFWAY_MS + 3 * SKIP_MS, h.player.position)
            val snapshot = h.controls.pictureSkip.snapshot
            assertNotNull("Case A: arrow must show", snapshot)
            assertEquals("Case A: distanceMs", 30_000L, snapshot!!.distanceMs)
            assertEquals("Case A: formatted distance", "30", formatSkipDistance(snapshot.distanceMs))
            assertEquals("Case A: targetMs", HALFWAY_MS + 3 * SKIP_MS, snapshot.targetMs)
        }

        // Case B: Near the end (2h - 5s), short Right press with 2 s late frame
        run {
            val h = Harness(startPositionMs = TWO_HOURS_MS - 5_000L)
            val downAt = h.clockMs
            h.keyDown(Key.DirectionRight, repeats = 0, atMs = downAt)
            h.advanceFrame(0L)
            h.advanceFrame(2_000L)
            h.keyUp(Key.DirectionRight, cancelled = false, atMs = downAt + PRESS_MS)

            assertEquals("Case B: film position", TWO_HOURS_MS, h.player.position)
            val snapshot = h.controls.pictureSkip.snapshot
            assertNotNull("Case B: arrow must show", snapshot)
            assertEquals("Case B: distanceMs", 5_000L, snapshot!!.distanceMs)
            assertEquals("Case B: formatted distance", "5", formatSkipDistance(snapshot.distanceMs))
            assertEquals("Case B: targetMs", TWO_HOURS_MS, snapshot.targetMs)
        }

        // Case C: Near the start (4s), short Left press with 2 s late frame
        run {
            val h = Harness(startPositionMs = 4_000L)
            val downAt = h.clockMs
            h.keyDown(Key.DirectionLeft, repeats = 0, atMs = downAt)
            h.advanceFrame(0L)
            h.advanceFrame(2_000L)
            h.keyUp(Key.DirectionLeft, cancelled = false, atMs = downAt + PRESS_MS)

            assertEquals("Case C: film position", 0L, h.player.position)
            val snapshot = h.controls.pictureSkip.snapshot
            assertNotNull("Case C: arrow must show", snapshot)
            assertEquals("Case C: distanceMs", 4_000L, snapshot!!.distanceMs)
            assertEquals("Case C: formatted distance", "4", formatSkipDistance(snapshot.distanceMs))
            assertEquals("Case C: targetMs", 0L, snapshot.targetMs)
        }
    }

    @Test
    fun repeatingDirectionRightOnBandButtonsMovesFocusButCancelledPictureHoldDoesNot() {
        val h = Harness()
        h.controls.showBand(BandControl.PlayPause)
        assertEquals(BandControl.PlayPause, h.controls.spot)

        h.keyDown(Key.DirectionRight, repeats = 1)
        assertEquals(BandControl.Tracks, h.controls.spot)
        h.keyDown(Key.DirectionRight, repeats = 1)
        assertEquals(BandControl.Info, h.controls.spot)

        // Start a picture hold, cancel it with Back, then verify repeats neither seek nor move focus.
        h.controls.hide()
        h.hold(Key.DirectionRight, durationMs = 600L)
        assertTrue(h.back())
        h.keyDown(Key.DirectionRight, repeats = 1)
        assertEquals(Shown.Nothing, h.controls.shown)
        h.controls.showBand(BandControl.PlayPause)
        h.keyDown(Key.DirectionRight, repeats = 1)
        assertEquals(BandControl.PlayPause, h.controls.spot)
        assertEquals(0, h.player.seeks)
    }

    @Test
    fun generatedKeySequencesHoldAllThreeRules() {
        val startPositions = listOf(HALFWAY_MS, 4_000L, TWO_HOURS_MS - 5_000L, 0L)
        val seeds = (1..50).toList()

        for (seed in seeds) {
            val rng = Random(seed)
            val startPos = startPositions[seed % startPositions.size]
            val h = Harness(startPositionMs = startPos)
            val oracle = RuleOracle(seed, h)
            val steps = 100

            for (step in 1..steps) {
                val action = chooseAction(rng, h, oracle)
                oracle.perform(step, action, rng)
            }
        }
    }

    private enum class Action {
        PRESS_DIRECTION,
        REPEAT_KEY,
        RELEASE_KEY,
        RELEASE_CANCELLED,
        PRESS_OTHER_DIRECTION,
        BACK,
        UP,
        MEDIA_PREVIOUS,
        PAUSE_FOR_SOUND,
        OTHER_KEY,
        LATE_FRAME,
        NORMAL_FRAME,
        BUFFER_START,
        BUFFER_STOP,
    }

    private fun chooseAction(rng: Random, h: Harness, oracle: RuleOracle): Action {
        val roll = rng.nextInt(100)
        return when {
            roll < 16 -> Action.PRESS_DIRECTION
            roll < 28 && oracle.hasRepeatableKey -> Action.REPEAT_KEY
            roll < 38 && oracle.hasReleasableKey -> Action.RELEASE_KEY
            roll < 42 && oracle.hasReleasableKey -> Action.RELEASE_CANCELLED
            roll < 48 && oracle.activeKey != null -> Action.PRESS_OTHER_DIRECTION
            roll < 53 -> Action.BACK
            roll < 57 -> Action.UP
            roll < 60 -> Action.MEDIA_PREVIOUS
            roll < 64 -> Action.PAUSE_FOR_SOUND
            roll < 68 -> Action.OTHER_KEY
            roll < 75 -> Action.LATE_FRAME
            roll < 89 -> Action.NORMAL_FRAME
            roll < 95 && !h.loadingNow -> Action.BUFFER_START
            h.loadingNow -> Action.BUFFER_STOP
            else -> Action.NORMAL_FRAME
        }
    }

    private class RuleOracle(private val seed: Int, private val h: Harness) {
        private data class UnheardInfo(val pressedAtMs: Long, val anchorMs: Long, val sawLateRepeat: Boolean)

        var activeKey: Key? = null
            private set
        private var activeKeyOnPicture = false
        private var activeKeyPressedAtMs = 0L
        private var activeKeySawLateRepeat = false
        private var activeKeyAnchorMs = 0L
        private var activeKeySeeks = 0
        private var activeKeyUnheard = false

        private val cancelledKeys = mutableSetOf<Key>()
        private val unheardPictureKeys = mutableMapOf<Key, UnheardInfo>()
        private val recentKeys = mutableListOf<Key>()

        private var expectedAnchorMs: Long? = null
        private var lastPressMs = Long.MIN_VALUE / 4
        private var arrowFirstFrameMs: Long? = null
        private var history = mutableListOf<String>()

        val hasRepeatableKey: Boolean
            get() = activeKey != null || cancelledKeys.isNotEmpty() || unheardPictureKeys.isNotEmpty()

        val hasReleasableKey: Boolean
            get() = activeKey != null || cancelledKeys.isNotEmpty() || unheardPictureKeys.isNotEmpty()

        private fun context(step: Int, action: String): String =
            "seed=$seed step=$step ($action) t=${h.clockMs} shown=${h.controls.shown} pos=${h.player.position} " +
                "loading=${h.loadingNow} arrow=${h.controls.pictureSkip.snapshot} o=${h.oShows} " +
                "history=${history.takeLast(8)}"

        private fun record(entry: String) {
            history.add(entry)
        }

        private fun observableState(): String =
            "${h.controls.shown}|${h.controls.spot}|${h.controls.seekingTo}|${h.controls.pictureSkip.snapshot}|" +
                "${h.player.position}|${h.player.seeks}|${h.player.state.playWhenReady}"

        fun perform(step: Int, action: Action, rng: Random) {
            val seeksBefore = h.player.seeks
            val stateBefore = observableState()
            val arrowBefore = h.controls.pictureSkip.snapshot
            val heldBefore = h.arrowShows && arrowBefore?.holding == true

            when (action) {
                Action.PRESS_DIRECTION -> {
                    val key = DIRECTION_KEYS[rng.nextInt(DIRECTION_KEYS.size)]
                    record("press($key)@${h.clockMs}")
                    handleFreshDirectionPress(key, step)
                }

                Action.PRESS_OTHER_DIRECTION -> {
                    val current = activeKey
                    val choices = DIRECTION_KEYS.filter { it != current }
                    val key = choices[rng.nextInt(choices.size)]
                    record("pressOther($key over $current)@${h.clockMs}")
                    if (current != null) cancelledKeys.add(current)
                    handleFreshDirectionPress(key, step)
                }

                Action.REPEAT_KEY -> {
                    val key = pickRepeatableKey(rng) ?: return
                    record("repeat($key)@${h.clockMs}")
                    val isCancelled = key in cancelledKeys && key != activeKey
                    val isUnheard = key in unheardPictureKeys && key != activeKey
                    h.keyDown(key, repeats = 1, atMs = h.clockMs)
                    val seeksDelta = h.player.seeks - seeksBefore
                    if (isCancelled || isUnheard) {
                        val reason = if (isCancelled) "cancelled" else "unheard"
                        assertEquals(
                            "Rule 3 violated: repeat of $reason $key caused seek: ${context(step, "repeat($key)")}",
                            0,
                            seeksDelta,
                        )
                        assertEquals(
                            "Rule 3 violated: repeat of $reason $key changed marker/overlay: ${context(step, "repeat($key)")}",
                            stateBefore,
                            observableState(),
                        )
                    } else if (key == activeKey) {
                        if (h.clockMs - activeKeyPressedAtMs >= SHORT_PRESS_WINDOW_MS) {
                            activeKeySawLateRepeat = true
                        }
                        activeKeySeeks += seeksDelta
                        assertTrue(
                            "Rule 3 violated: press/hold of $key sought $activeKeySeeks times: ${context(step, "repeat($key)")}",
                            activeKeySeeks <= 1,
                        )
                    }
                }

                Action.RELEASE_KEY, Action.RELEASE_CANCELLED -> {
                    val cancelled = action == Action.RELEASE_CANCELLED
                    val key = pickReleasableKey(rng) ?: return
                    val unheardInfo = unheardPictureKeys[key]
                    val canSimulateShortPress = when {
                        key == activeKey && !activeKeySawLateRepeat -> true
                        unheardInfo != null && key != activeKey && !unheardInfo.sawLateRepeat -> true
                        else -> false
                    }
                    val effectiveAt = if (canSimulateShortPress && rng.nextBoolean()) {
                        val pressedAt = if (key == activeKey) activeKeyPressedAtMs else unheardInfo!!.pressedAtMs
                        pressedAt + rng.nextLong(20L, 120L)
                    } else {
                        h.clockMs
                    }
                    record("release($key, cancelled=$cancelled, at=$effectiveAt)")
                    val isCancelled = key in cancelledKeys && key != activeKey
                    val isUnheard = unheardInfo != null && key != activeKey
                    val isShortUnheardRelease = isUnheard && !cancelled &&
                        (effectiveAt - unheardInfo.pressedAtMs < SHORT_PRESS_WINDOW_MS)
                    val isShortActiveRelease = key == activeKey &&
                        (effectiveAt - activeKeyPressedAtMs < SHORT_PRESS_WINDOW_MS)
                    val wasActivePictureHold = key == activeKey && activeKeyOnPicture && heldBefore &&
                        !cancelled && !activeKeyUnheard && !isShortActiveRelease
                    val expectedLandTarget = if (wasActivePictureHold) arrowBefore.targetMs else null

                    h.keyUp(key, cancelled = cancelled, atMs = effectiveAt)
                    val seeksDelta = h.player.seeks - seeksBefore

                    if (isCancelled || (isUnheard && !isShortUnheardRelease)) {
                        val reason = if (isCancelled) "cancelled" else "unheard"
                        assertEquals(
                            "Rule 3 violated: release of $reason $key caused seek: ${context(step, "release($key)")}",
                            0,
                            seeksDelta,
                        )
                        assertEquals(
                            "Rule 3 violated: release of $reason $key changed marker/overlay: ${context(step, "release($key)")}",
                            stateBefore,
                            observableState(),
                        )
                        cancelledKeys.remove(key)
                        unheardPictureKeys.remove(key)
                    } else {
                        if (key == activeKey) {
                            activeKeySeeks += seeksDelta
                            assertTrue(
                                "Rule 3 violated: press/hold of $key sought $activeKeySeeks times on release: ${context(step, "release($key)")}",
                                activeKeySeeks <= 1,
                            )
                            if (expectedLandTarget != null && seeksDelta > 0) {
                                assertEquals(
                                    "Rule 1 violated: held release landed off shown target: ${context(step, "release($key)")}",
                                    expectedLandTarget,
                                    h.player.position,
                                )
                            }
                            activeKey = null
                            activeKeyOnPicture = false
                            activeKeyUnheard = false
                        } else if (isShortUnheardRelease) {
                            unheardPictureKeys.remove(key)
                            if (seeksDelta > 0 && h.controls.shown == Shown.Nothing) {
                                expectedAnchorMs = unheardInfo.anchorMs
                            }
                        }
                    }
                    syncAnchor()
                }

                Action.BACK -> {
                    record("back@${h.clockMs}")
                    if (h.controls.seekingTo != null) {
                        activeKey?.let { cancelledKeys.add(it) }
                        activeKey = null
                        activeKeyOnPicture = false
                        activeKeyUnheard = false
                    }
                    h.back()
                    syncAnchor()
                }

                Action.UP -> {
                    record("up@${h.clockMs}")
                    // Opening the band hides the arrow and dismisses unheard recovery, but leaves an active hold open.
                    unheardPictureKeys.clear()
                    activeKeyOnPicture = false
                    h.keyDown(Key.DirectionUp)
                    expectedAnchorMs = null
                }

                Action.MEDIA_PREVIOUS -> {
                    record("mediaPrevious@${h.clockMs}")
                    activeKey?.let { cancelledKeys.add(it) }
                    activeKey = null
                    activeKeyOnPicture = false
                    activeKeyUnheard = false
                    h.keyDown(Key.MediaPrevious)
                    expectedAnchorMs = null
                }

                Action.PAUSE_FOR_SOUND -> {
                    record("pauseForSound@${h.clockMs}")
                    // Pausing for sound opens the band and hides the arrow, but leaves an active hold open.
                    unheardPictureKeys.clear()
                    activeKeyOnPicture = false
                    h.pauseForSound()
                    expectedAnchorMs = null
                }

                Action.OTHER_KEY -> {
                    record("otherKey@${h.clockMs}")
                    h.keyDown(Key.VolumeUp)
                }

                Action.LATE_FRAME -> {
                    val dt = rng.nextLong(600L, 3_001L)
                    record("lateFrame($dt)@${h.clockMs}")
                    h.advanceFrame(dt) {
                        if (h.arrowShows && arrowFirstFrameMs == null) arrowFirstFrameMs = h.clockMs
                        detectUnheard()
                        checkInvariants(step, "lateFrame($dt)")
                    }
                }

                Action.NORMAL_FRAME -> {
                    val dt = rng.nextLong(50L, 301L)
                    record("frame($dt)@${h.clockMs}")
                    h.advance(dt, stepMs = 50L) {
                        if (h.arrowShows && arrowFirstFrameMs == null) arrowFirstFrameMs = h.clockMs
                        detectUnheard()
                        checkInvariants(step, "frame($dt)")
                    }
                }

                Action.BUFFER_START -> {
                    record("bufferStart@${h.clockMs}")
                    h.startBuffering(loading = true)
                }

                Action.BUFFER_STOP -> {
                    record("bufferStop@${h.clockMs}")
                    h.stopBuffering()
                }
            }

            detectUnheard()
            checkInvariants(step, action.name)
        }

        private fun handleFreshDirectionPress(key: Key, step: Int) {
            val wasOnPicture = h.controls.shown == Shown.Nothing || h.controls.shown == Shown.Timeline
            val wasOnTimeline = h.controls.shown == Shown.Band && h.controls.spot == BandControl.Timeline
            val isMediaSkip = key == Key.MediaFastForward || key == Key.MediaRewind
            val startsHold = wasOnPicture || (wasOnTimeline && !isMediaSkip)
            val isMediaSkipOnBar = isMediaSkip && !wasOnPicture
            val forward = key == Key.DirectionRight || key == Key.MediaFastForward
            val prevSnapshot = h.controls.pictureSkip.snapshot
            val sameDir = prevSnapshot?.forward == forward

            if (wasOnPicture) {
                val anchor = if (!h.arrowShows || !sameDir || activeKeyOnPicture) {
                    h.player.position
                } else {
                    expectedAnchorMs ?: h.player.position
                }
                expectedAnchorMs = anchor
                activeKeyAnchorMs = anchor
                lastPressMs = h.clockMs
                if (!h.arrowShows) arrowFirstFrameMs = null
            } else if (isMediaSkipOnBar) {
                activeKey?.let { cancelledKeys.add(it) }
                activeKey = null
                activeKeyOnPicture = false
                activeKeyUnheard = false
                expectedAnchorMs = null
            }

            cancelledKeys.remove(key)
            unheardPictureKeys.remove(key)
            if (key !in recentKeys) recentKeys.add(key)

            val seeksBefore = h.player.seeks
            h.keyDown(key, repeats = 0, atMs = h.clockMs)
            val seeksDelta = h.player.seeks - seeksBefore

            if (startsHold) {
                activeKey = key
                activeKeyOnPicture = wasOnPicture
                activeKeyPressedAtMs = h.clockMs
                activeKeySawLateRepeat = false
                activeKeySeeks = seeksDelta
                activeKeyUnheard = false
            }

            assertTrue(
                "Rule 3 violated: fresh press of $key sought $activeKeySeeks times: ${context(step, "press($key)")}",
                seeksDelta <= 1 && (!startsHold || activeKeySeeks <= 1),
            )
        }

        private fun detectUnheard() {
            if (activeKey != null && activeKeyOnPicture && !activeKeyUnheard && !h.controls.seekUnderWay && h.controls.seekingTo == null) {
                val key = activeKey!!
                unheardPictureKeys[key] = UnheardInfo(activeKeyPressedAtMs, activeKeyAnchorMs, activeKeySawLateRepeat)
                activeKeyUnheard = true
                activeKey = null
                activeKeyOnPicture = false
                expectedAnchorMs = null
            }
        }

        private fun syncAnchor() {
            if (!h.arrowShows) {
                expectedAnchorMs = null
            }
        }

        private fun pickRepeatableKey(rng: Random): Key? {
            val candidates = buildList {
                activeKey?.let { add(it) }
                addAll(cancelledKeys)
                addAll(unheardPictureKeys.keys)
            }
            return if (candidates.isEmpty()) null else candidates[rng.nextInt(candidates.size)]
        }

        private fun pickReleasableKey(rng: Random): Key? {
            val candidates = buildList {
                activeKey?.let { add(it) }
                addAll(cancelledKeys)
                addAll(unheardPictureKeys.keys)
            }
            return if (candidates.isEmpty()) null else candidates[rng.nextInt(candidates.size)]
        }

        private fun checkInvariants(step: Int, action: String) {
            val snapshot = h.controls.pictureSkip.snapshot
            if (h.arrowShows && snapshot != null) {
                assertTrue(
                    "Rule 1 violated: targetMs=${snapshot.targetMs} out of range 0..$TWO_HOURS_MS: ${context(step, action)}",
                    snapshot.targetMs in 0L..TWO_HOURS_MS,
                )
                val anchor = expectedAnchorMs
                if (!snapshot.holding && !activeKeyOnPicture && anchor != null) {
                    assertEquals(
                        "Rule 1 violated: targetMs mismatch with player position: ${context(step, action)}",
                        h.player.position,
                        snapshot.targetMs,
                    )
                    assertEquals(
                        "Rule 1 violated: distanceMs mismatch with anchor=$anchor: ${context(step, action)}",
                        abs(h.player.position - anchor),
                        snapshot.distanceMs,
                    )
                }
            } else {
                expectedAnchorMs = null
            }

            // Rule 2: exclusivity
            assertFalse(
                "Rule 2 violated: arrow and O showed together: ${context(step, action)}",
                h.arrowShows && h.oShows,
            )

            if (!h.arrowShows) arrowFirstFrameMs = null

            // Rule 2: liveness once continuous buffering passes patience grace
            val arrowMeasuredLongEnough = arrowFirstFrameMs?.let { h.clockMs - it >= LOADING_LIVENESS_MS } ?: !h.arrowShows
            if (h.loadingNow && arrowMeasuredLongEnough && h.loadingForMs >= LOADING_LIVENESS_MS &&
                h.clockMs - lastPressMs >= LOADING_LIVENESS_MS
            ) {
                assertTrue(
                    "Rule 2 violated: buffering for ${h.loadingForMs} ms with neither rose arrow nor O: ${context(step, action)}",
                    h.arrowRose || h.oShows,
                )
            }
        }
    }
}
