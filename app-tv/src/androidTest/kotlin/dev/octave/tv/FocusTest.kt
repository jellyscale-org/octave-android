package dev.octave.tv

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_DEL
import android.view.KeyEvent.KEYCODE_MENU
import android.view.KeyEvent.KEYCODE_MOVE_END
import android.view.KeyEvent.keyCodeToString
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

private const val PRESSES = 537

// The scripted tour is longer than PRESSES, so it stops early, once Films' grid is walked, to leave every seed its own
// random presses.
private const val TOUR_TAPS = 437

// Longer than any address the sign-in walk types.
private const val FIELD_LENGTH = 40
private const val MOVE_QUIET_MILLIS = 300L

// Longer than a lift takes, so a capture partway through one never agrees with the next.
private const val SETTLE_PAUSE_MILLIS = 150L

// Select and Back can change the whole screen, so they get longer.
private const val SCREEN_QUIET_MILLIS = 1_000L

// The player takes a moment to open after Select; Back goes as soon as it has.
private const val PLAYER_WAIT_MILLIS = 3_000L

// The test holds its own copy of the design's values, as it does of the expected focus: pink,
// the two text colours, and the TV's safe area and sizes in dp. Screenshots may be a shade off.
private const val PINK_RGB = 0xF29AC0
private const val TEXT_PRIMARY_RGB = 0xECE8E1
private const val TEXT_SECONDARY_RGB = 0xAAA59D
private const val TEXT_BLUE_SECONDARY_RGB = 0xC9D2DD
private const val SHADE = 4
private const val SAFE_SIDE = 48
private const val SAFE_TOP = 27
private const val SAFE_FOOT = 540 - 27
private const val RING_MIDDLE = 3
private const val RING_OUTER = 4

// How far a focused side menu row's ring may reach into the top and foot margins: its 1.9 dp, rounded up to whole
// pixels with room for a pixel's rounding either way.
private const val MENU_RING_HANG = 3

// A focus ring found anywhere on the screen, right after a key: at least this wide inside, its band no thicker.
private const val RING_LEAST = 24
private const val RING_BAND = 4

// How far a lifted picture's ring moves out, as a share of its distance from the picture's center: the greatest
// lift the design gives (pictures); standalone buttons lift less, and everything else not at all.
private const val LIFT_GROWTH = 0.08f
private const val CAPTION_LEAST = 30

// A card's foot: its second line, starting below the title's descenders, with the title's last line above.
private const val SECOND_LINE = 17
private const val CAPTION_FOOT = 36
private const val RING_REACH = 4

// Pixels in a line's exact colour: fewer than even a year draws.
private const val LINE_LEAST = 30

// How many steps a failure reports, enough to find the screen they started on.
private const val HISTORY = 30

// A side menu row with focus, the menu open: 296 by 72 canvas pixels, 148 by 36 dp, fully round.
private const val MENU_ROW_WIDTH = 148
private const val MENU_ROW_HEIGHT = 36

// Rows in a sheet are this tall, and this far apart, top to top: a row and the gap after it.
private const val SHEET_ROW_HEIGHT = 36
private const val SHEET_ROW_PITCH = 40
private val CLOCK_TIME = Regex("""^\d{1,2}:\d{2}( ?[APap]\.?[Mm]\.?)?$""")

private val DIRECTIONS = listOf(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT)

// The binding gate: no wrong, lost or invisible focus in three runs of PRESSES checked single taps, the sign-in's first.
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 34)
class FocusTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val remote = Remote(instrumentation.uiAutomation)

    @Test fun firstRun() = run(seed = 1)

    @Test fun secondRun() = run(seed = 2)

    @Test fun thirdRun() = run(seed = 3)

    // Where a failed run's screenshot is left for focus-gate.sh to fetch. One run per process method.
    private var failureShot = ""

    // The middle of Any time when last checked, the times being below it.
    private var anyTimeMiddle: Int? = null

    private fun run(seed: Int) {
        failureShot = "focus-gate-failure-seed$seed.png"
        val random = Random(seed)
        val tour = ArrayDeque(tour())
        val history = ArrayDeque<String>()
        // The sign-in's taps are on top of PRESSES.
        val signInTaps = walkSignIn(seed)
        var taps = 0
        // Every counted press, so the three seeds can be compared once they have all finished.
        val presses = mutableListOf<String>()

        val oracle = HomeOracle(openSampleHome(seed))
        check(oracle, SCREEN_QUIET_MILLIS) { "seed $seed, at start" }

        while (taps < PRESSES) {
            // Held keys and bursts are extra: only individually checked single taps count towards PRESSES.
            val scripted = taps < TOUR_TAPS && tour.isNotEmpty()
            val step = if (scripted) tour.removeFirst() else randomStep(random, oracle)
            history.addLast(describe(step))
            if (history.size > HISTORY) history.removeFirst()

            val context = { "seed $seed, tap $taps of $PRESSES\nlast steps: ${history.joinToString()}" }
            perform(step, context)
            val quietMillis = try {
                quietAfter(step, tell(oracle, step))
            } catch (failure: IllegalStateException) {
                throw IllegalStateException("${failure.message}\n${context()}", failure)
            }
            if (!scripted && KEYCODE_DPAD_CENTER in step.keys) leavePlayer(oracle)
            check(oracle, quietMillis) {
                "seed $seed, tap $taps of $PRESSES\nlast steps: ${history.joinToString()}"
            }
            oracle.settle()
            if (step is Step.Tap) {
                taps++
                presses.add(describe(step))
            }
        }
        GateRuns.record(seed, presses)
        Log.i("FocusTest", "seed $seed: $signInTaps + $taps checked single taps, no wrong, lost or clipped focus")
    }

    // The sample with one account this TV holds, opened from Who's watching? as the profile with focus there, which it
    // answers: Maya at first, and then the one used last. The account's sign-outs meet a server that never answers, as
    // an offline TV's do. Its Home has titles to continue.
    private fun openSampleHome(seed: Int): String {
        openOctave(mapOf("dev.octave.tv.signin" to "sample", "dev.octave.tv.home" to "continue"))
        val deadline = SystemClock.uptimeMillis() + PLAYER_WAIT_MILLIS
        while (SystemClock.uptimeMillis() < deadline) {
            val focused = remote.focusNow()?.label
            val profile = SAMPLE_PROFILES.firstOrNull { it == focused }
            if (profile != null) {
                remote.tap(KEYCODE_DPAD_CENTER)
                return profile
            }
            SystemClock.sleep(50)
        }
        throw AssertionError("seed $seed: Who's watching? never showed its profiles")
    }

    private fun openOctave(extras: Map<String, String> = emptyMap()) {
        val context = instrumentation.targetContext
        val intent = Intent()
            .setClassName(context.packageName, "dev.octave.tv.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        extras.forEach { (name, value) -> intent.putExtra(name, value) }
        instrumentation.setInTouchMode(false)
        instrumentation.startActivitySync(intent)
    }

    // The sign-in first, opened as a debug build opens it to sign in, every screen walked; then Octave opens afresh.
    // Answers the checked single taps.
    private fun walkSignIn(seed: Int): Int {
        openOctave(mapOf("dev.octave.tv.signin" to "fake"))
        val history = ArrayDeque<String>()
        var taps = 0
        checkExpected(SIGN_IN_OPENING, SCREEN_QUIET_MILLIS) { "seed $seed, sign-in at start" }
        for (step in signInWalk()) {
            when (step) {
                is WalkStep.Type -> type(step.words)
                is WalkStep.Tap -> {
                    history.addLast(keyCodeToString(step.key).removePrefix("KEYCODE_").removePrefix("DPAD_"))
                    if (history.size > 12) history.removeFirst()
                    val context = { "seed $seed, sign-in tap $taps\nlast steps: ${history.joinToString()}" }
                    tapChecked(step.key, context)
                    checkExpected(step.expected, quietAfter(Step.Tap(step.key)), context)
                    taps++
                }
            }
        }
        return taps
    }

    // As a keyboard types, into the field that has focus: what was there is deleted first.
    private fun type(words: String) {
        instrumentation.sendKeyDownUpSync(KEYCODE_MOVE_END)
        repeat(FIELD_LENGTH) { instrumentation.sendKeyDownUpSync(KEYCODE_DEL) }
        instrumentation.sendStringSync(words)
    }

    // Every run first opens a show's page, plays a Continue watching card, and opens a film's page and a show's from
    // Home, then visits each row to its end, the whole menu, every screen, a page from each grid and the risky key
    // pairs, then goes at random.
    private fun tour(): List<Step> = buildList {
        addAll(homePages())
        HomeOracle.ROW_SIZES.forEach { size ->
            add(Step.Hold(KEYCODE_DPAD_RIGHT, size + 1))
            add(Step.Tap(KEYCODE_DPAD_LEFT))
            add(Step.Tap(KEYCODE_DPAD_DOWN))
        }
        // Back to the menu with the page where it is, and Right back to the card.
        addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN, KEYCODE_BACK, KEYCODE_DPAD_RIGHT))
        // Left from the row's first card to the menu, along it past both ends and Search, the profile's row and Who's
        // watching?, and Settings. Settings' walk ends on the menu's Settings row: Select returns to Settings, Left
        // leaves it again, and Back there opens Home on Home's row.
        add(Step.Tap(KEYCODE_DPAD_LEFT))
        add(Step.Hold(KEYCODE_DPAD_UP, HomeOracle.RAIL_SIZE + 1))
        add(Step.Hold(KEYCODE_DPAD_DOWN, HomeOracle.RAIL_SIZE + 1))
        add(Step.Hold(KEYCODE_DPAD_UP, HomeOracle.RAIL_SIZE + 1))
        addAll(whosWatchingWalk())
        add(Step.Tap(KEYCODE_DPAD_LEFT))
        add(Step.Hold(KEYCODE_DPAD_DOWN, HomeOracle.RAIL_SIZE + 1))
        add(Step.Tap(KEYCODE_DPAD_CENTER))
        addAll(settingsWalk())
        addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_LEFT, KEYCODE_BACK))
        // Films, then Shows, each walked through its letters to its short last row, then through its filters, Sort
        // and both sheets; then Home again, where the viewer left it. Select on a screen's row moves focus into it;
        // each walk ends on the menu.
        addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
        addAll(inTitleOrder())
        addAll(filmFromFilms())
        // Four films in Films' short last row; the chosen letter's first film is seven rows down, the fourth in its
        // row.
        addAll(gridWalk(along = 4, toFirst = 3, upToFirst = 7))
        addAll(controlsWalk())
        // Back on Films' row opens Home on its own row; down to Shows from there.
        addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
        addAll(inTitleOrder())
        addAll(showsFromShows())
        // Down from Shows' chosen letter lands on the last show, at its short row's end; the letter chosen again, Q,
        // has its first show two rows down, the fifth in its row.
        addAll(gridWalk(along = 1, toFirst = 4, upToFirst = 2))
        addAll(controlsWalk())
        addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN))
        // Home chosen again while its rows are scrolled; Up from the lead does nothing.
        HomeOracle.ROW_SIZES.asReversed().forEach { size ->
            add(Step.Hold(KEYCODE_DPAD_RIGHT, size))
            add(Step.Tap(KEYCODE_DPAD_UP))
        }
        add(Step.Tap(KEYCODE_DPAD_DOWN))
        add(Step.Hold(KEYCODE_DPAD_RIGHT, HomeOracle.ROW_SIZES.first()))
        // Back to the menu, and Select on Home's row, the screen shown, returns into it.
        addAll(taps(KEYCODE_BACK, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN))
        // Pairs with nothing between their keys. Each starts where its note says.
        add(Step.Burst(List(5) { KEYCODE_DPAD_DOWN }))
        add(Step.Burst(listOf(KEYCODE_BACK, KEYCODE_DPAD_RIGHT)))
        add(Step.Burst(listOf(KEYCODE_DPAD_DOWN, KEYCODE_BACK)))
        // From the menu: up to the lead, which plays and pauses, Back twice returns to it, then pairs on its buttons,
        // and Up from it going nowhere.
        add(Step.Burst(listOf(KEYCODE_DPAD_RIGHT, KEYCODE_BACK)))
        addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER))
        addAll(taps(KEYCODE_BACK, KEYCODE_BACK))
        add(Step.Burst(listOf(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT)))
        add(Step.Burst(listOf(KEYCODE_BACK, KEYCODE_DPAD_RIGHT)))
        add(Step.Burst(List(4) { KEYCODE_DPAD_UP }))
        // From the menu: choosing Home, the screen shown, and moving on in it at once.
        add(Step.Tap(KEYCODE_DPAD_LEFT))
        add(Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT)))
    }

    // From the grid's first card: along its first row into the letters, down them, Select to choose one, down to the
    // short last row and along it into the letters, up them and Select again, then up to the first row, `toFirst`
    // along to its first card, Left to the menu and Right back, and Back to the menu.
    private fun gridWalk(along: Int, toFirst: Int, upToFirst: Int): List<Step> = buildList {
        add(Step.Hold(KEYCODE_DPAD_RIGHT, 5))
        addAll(List(7) { Step.Tap(KEYCODE_DPAD_DOWN) })
        add(Step.Tap(KEYCODE_DPAD_CENTER))
        addAll(List(8) { Step.Tap(KEYCODE_DPAD_DOWN) })
        addAll(List(along) { Step.Tap(KEYCODE_DPAD_RIGHT) })
        addAll(List(8) { Step.Tap(KEYCODE_DPAD_UP) })
        add(Step.Tap(KEYCODE_DPAD_CENTER))
        // `upToFirst` rows stand between the chosen letter's title and the first row: one more Up would leave the
        // grid for the sort line.
        addAll(List(upToFirst) { Step.Tap(KEYCODE_DPAD_UP) })
        addAll(List(toFirst) { Step.Tap(KEYCODE_DPAD_LEFT) })
        addAll(taps(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_RIGHT, KEYCODE_BACK))
    }

    // From a grid's first card: up to the sort line and title order chosen, whatever order an earlier run left kept
    // on the device, and down to the first card again, which the walks after it count from.
    private fun inTitleOrder(): List<Step> = buildList {
        addAll(taps(KEYCODE_DPAD_UP, KEYCODE_DPAD_CENTER))
        add(Step.Hold(KEYCODE_DPAD_UP, 4))
        addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN))
    }

    // From the menu: right to the first card and up to the sort line, its sheet to Newest added, along the first row
    // into the letters, down them and Left choosing one, and Back to the menu.
    private fun controlsWalk(): List<Step> = buildList {
        addAll(taps(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP))
        // The sheet opens on the order in use: Newest added is two rows down.
        addAll(taps(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_CENTER))
        // Choosing leaves focus on Sort: down to the first card, along its row and on into the letters.
        add(Step.Tap(KEYCODE_DPAD_DOWN))
        addAll(List(4) { Step.Tap(KEYCODE_DPAD_RIGHT) })
        add(Step.Tap(KEYCODE_DPAD_RIGHT))
        addAll(taps(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_LEFT, KEYCODE_BACK))
    }

    private fun randomStep(random: Random, oracle: HomeOracle): Step {
        if (oracle.onRail) return randomRailStep(random, oracle)
        val roll = random.nextInt(100)
        if (roll < 66) return Step.Tap(oracle.movingKeys.random(random))
        if (roll < 76) return Step.Hold(DIRECTIONS.random(random), random.nextInt(3, 10))
        if (roll < 86) return Step.Burst(List(random.nextInt(3, 7)) { DIRECTIONS.random(random) })
        // Select in Finish by's sheet would choose a time.
        if (roll < 92 && !oracle.maySelect) return Step.Tap(oracle.movingKeys.random(random))
        if (roll < 88) return Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_CENTER))
        if (roll < 92) return Step.Burst(listOf(KEYCODE_DPAD_CENTER, KEYCODE_DPAD_RIGHT))
        if (roll < 96) return Step.Burst(listOf(KEYCODE_DPAD_DOWN, KEYCODE_BACK))
        return Step.Burst(listOf(KEYCODE_BACK, KEYCODE_DPAD_DOWN))
    }

    // Back on the menu leaves Octave unless it closes a page, so in a burst it only follows a Right that leaves the
    // menu first.
    private fun randomRailStep(random: Random, oracle: HomeOracle): Step {
        if (random.nextInt(100) < 15) return Step.Burst(listOf(KEYCODE_DPAD_RIGHT, KEYCODE_BACK))
        return Step.Tap(oracle.movingKeys.random(random))
    }

    private fun perform(step: Step, context: () -> String) {
        when (step) {
            is Step.Tap -> tapChecked(step.key, context)
            is Step.Hold -> remote.hold(step.key, step.presses)
            // Nothing is read between a burst's keys, which would slow them down: focus is checked after the burst.
            is Step.Burst -> step.keys.forEach(remote::tap)
        }
    }

    // A random Select can leave the browse pages for the player, whose band hides by itself after five seconds while
    // playing: Back returns to the page the oracle is on, so no check races that hide. The scripted walks still check
    // the player itself, paused. The player takes a moment to appear, and its band can take the first Back, so this
    // waits for the picture and then presses Back until it is gone.
    private fun leavePlayer(oracle: HomeOracle) {
        val screen = instrumentation.targetContext.resources.displayMetrics
        val picture = Rect(0, 0, screen.widthPixels, screen.heightPixels)
        val deadline = SystemClock.uptimeMillis() + PLAYER_WAIT_MILLIS
        var focused = remote.focusNow()
        while (focused?.bounds != picture && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(50)
            focused = remote.focusNow()
        }
        if (focused?.bounds != picture) return
        for (attempt in 0 until 2) {
            if (focused?.bounds != picture) break
            remote.tap(KEYCODE_BACK)
            SystemClock.sleep(SCREEN_QUIET_MILLIS)
            focused = remote.focusNow()
        }
        // One Back leaves the player in the oracle, whatever the band took on screen.
        if (oracle.playing) tell(oracle, Step.Tap(KEYCODE_BACK))
    }

    // Sample focus immediately after any single key that is not a screen change. Where the tree has not caught up,
    // the screen must show a focus ring at every read until it has; the last screen read is kept for a failure.
    private fun tapChecked(key: Int, context: () -> String) {
        val pressedAt = SystemClock.uptimeMillis()
        remote.tap(key)
        if (key == KEYCODE_DPAD_CENTER || key == KEYCODE_BACK || key == KEYCODE_MENU) return
        var lastShot: Bitmap? = null
        val result = remote.focusRightAfterKey(pressedAt, ringDrawn = {
            lastShot?.recycle()
            val shot = screenshot()
            lastShot = shot
            ringOnScreen(shot)
        })
        if (result is AfterKey.Found) {
            lastShot?.recycle()
            return
        }
        val why = (result as AfterKey.Gap).why
        failShowing(lastShot ?: screenshot(), "$NO_FOCUS right after ${keyCodeToString(key)}: $why\n${context()}")
    }

    // Answers whether any of the step's keys showed a title's cast or left it. A held Select is one press past the
    // long-press time, not a run of Selects.
    private fun tell(oracle: HomeOracle, step: Step): Boolean {
        if (step is Step.Hold && step.key == KEYCODE_DPAD_CENTER) {
            oracle.holdSelect()
            return false
        }
        val shown = listOf(oracle.castShown) + step.keys.map { key ->
            oracle.press(key)
            oracle.castShown
        }
        return shown.zipWithNext().any { (before, after) -> before != after }
    }

    // Up and Down change the whole screen too where they show a title's cast or leave it. The page is only drawn on its
    // way there, so the tree's focus is still before the screen is.
    private fun quietAfter(step: Step, showsOrLeavesCast: Boolean = false): Long {
        if (showsOrLeavesCast) return SCREEN_QUIET_MILLIS
        val changesScreen = step.keys.any { it == KEYCODE_DPAD_CENTER || it == KEYCODE_BACK || it == KEYCODE_MENU }
        if (changesScreen) return SCREEN_QUIET_MILLIS
        return MOVE_QUIET_MILLIS
    }

    private fun describe(step: Step): String {
        val names = step.keys.map { keyCodeToString(it).removePrefix("KEYCODE_").removePrefix("DPAD_") }
        return when (step) {
            is Step.Tap -> names.first()
            is Step.Hold -> "hold ${names.first()} x${step.presses}"
            is Step.Burst -> "burst $names"
        }
    }

    private fun check(oracle: HomeOracle, quietMillis: Long, context: () -> String) =
        checkExpected(oracle.expected, quietMillis, context)

    // Focus once the tree has settled, judged on captures until one passes: see `settledCapture`.
    private fun checkExpected(expected: Expected, quietMillis: Long, context: () -> String) {
        remote.settledFocus(quietMillis)
        val start = SystemClock.uptimeMillis()
        val result = settledCapture(
            capture = { instrumentation.uiAutomation.takeScreenshot() },
            judge = { shot -> judge(remote.focusNow(), expected, shot) },
            release = Bitmap::recycle,
            elapsed = { (SystemClock.uptimeMillis() - start).toInt() },
            pause = { SystemClock.sleep(SETTLE_PAUSE_MILLIS) },
        )
        if (result is Settled.Passed) return result.capture.recycle()
        val failed = result as Settled.Failed
        val message = "${failed.why}\nexpected $expected, focused ${remote.focusNow()}\n${context()}"
        failShowing(failed.last ?: throw AssertionError(withTrail(message)), message)
    }

    // Focus as the tree reports it with this capture. Only what the screen contradicts is taken again.
    private fun judge(focused: Focused?, expected: Expected, shot: Bitmap): Judged =
        judged(problemWith(focused, expected, shot)) { ringOnScreen(shot) }

    // Whether any focus ring is drawn on the screen at all, wherever focus is.
    private fun ringOnScreen(shot: Bitmap) = shot.pixels().anyRing(px(RING_LEAST), px(RING_BAND), ::isPink) != null

    // Keeps the screenshot that failed the check: what was on screen may be gone a moment later.
    private fun failShowing(screenshot: Bitmap, message: String): Nothing {
        File(instrumentation.targetContext.filesDir, failureShot).outputStream()
            .use { screenshot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        throw AssertionError(withTrail(message))
    }

    // The last presses and where focus settled after each step, by uptime: what led to the failure.
    private fun withTrail(message: String) = "$message\npresses and settled focus, by uptime in ms:\n${remote.trail}"

    // The emulator can time out a capture once; a failed capture must never read as a passing ring.
    private fun screenshot(): Bitmap {
        repeat(3) {
            val bitmap = instrumentation.uiAutomation.takeScreenshot()
            if (bitmap != null) return bitmap
            SystemClock.sleep(100)
        }
        throw AssertionError("NO SCREENSHOT")
    }

    private fun problemWith(focused: Focused?, expected: Expected, screenshot: Bitmap): String? {
        val label = focused?.label ?: return NO_FOCUS
        if (!isNamed(label, expected)) return "WRONG focus"
        if (!focused.visible) return "INVISIBLE focus"
        return when (expected) {
            is Expected.Card -> problemWithCard(focused.bounds, expected, screenshot)
            is Expected.RailButton -> problemWithRailButton(focused, screenshot)
            is Expected.Control -> problemWithControl(focused, expected, screenshot)
            is Expected.Row -> problemWithRow(focused, expected, screenshot)
            is Expected.Block -> problemWithBlock(focused.bounds, screenshot)
            is Expected.Disc -> problemWithDisc(focused.bounds, expected, screenshot)
            is Expected.TimeRow -> problemWithTimeRow(focused, expected, screenshot)
            is Expected.ReadOnlyPanel -> "A RING WHERE NONE SHOWS".takeIf { ringOnScreen(screenshot) }
            is Expected.Picture -> null
        }
    }

    private fun isNamedControl(label: String, control: Expected.Control): Boolean {
        if (control.named == Naming.Start) return label.startsWith(control.name)
        return label == control.name
    }

    private fun isNamed(label: String, expected: Expected): Boolean = when (expected) {
        is Expected.Card -> label.startsWith("${expected.name}, ")
        is Expected.Row -> label.startsWith("${expected.name}, ")
        is Expected.Block -> label.startsWith(expected.name)
        is Expected.ReadOnlyPanel -> label.startsWith(expected.name)
        is Expected.Control -> isNamedControl(label, expected)
        is Expected.TimeRow -> CLOCK_TIME.matches(label)
        else -> label == expected.name
    }

    // A control is reported at least as large as a touch target, shared with its neighbours, so what is drawn is
    // found from where its name is drawn: level with it, and across, for a control narrower than a touch target, at
    // its middle, else at the middle of the width reported. What is drawn must be whole inside the safe area, with the
    // ring on all four sides of it.
    private fun problemWithControl(focused: Focused, control: Expected.Control, screenshot: Bitmap): String? {
        val middleY = focused.content.centerY()
        val middleX = if (control.width != null) focused.content.centerX() else focused.bounds.centerX()
        val halfWidth = control.width?.let { px(it) / 2 } ?: (focused.bounds.width() / 2)
        val halfHeight = control.height?.let { px(it) / 2 } ?: (focused.content.height() / 2)
        val drawn = Rect(middleX - halfWidth, middleY - halfHeight, middleX + halfWidth, middleY + halfHeight)
        val side = px(SAFE_SIDE - control.hangs)
        val safe = drawn.left >= side && drawn.right <= screenshot.width - side
        if (!safe || drawn.top < 0 || drawn.bottom > px(SAFE_FOOT)) return "OUTSIDE THE SAFE AREA"
        // A lifted control's lifted shape and whole ring stay inside the safe area, allowing its room's hang.
        if (control.lift > 1f) {
            val outerX = (halfWidth + px(RING_OUTER)) * control.lift
            val outerY = (halfHeight + px(RING_OUTER)) * control.lift
            val liftedSafe = middleX - outerX >= side && middleX + outerX <= screenshot.width - side &&
                middleY - outerY >= px(SAFE_TOP) && middleY + outerY <= px(SAFE_FOOT)
            if (!liftedSafe) return "OUTSIDE THE SAFE AREA"
        }
        if (control.roomEdge != null && !isAbout(drawn.left, control.roomEdge)) return "OFF ITS EDGE"
        ringProblem(screenshot, drawn, halfWidth + px(RING_MIDDLE), halfHeight + px(RING_MIDDLE), control.lift, control.hangs)
            ?.let { return it }
        if (control.name == "Any time") anyTimeMiddle = middleY
        return null
    }

    // An episode row is drawn as large as it is reported, never shorter than its still, the ring round all four
    // sides. A row cut by the list's edge reports less, so it is too short, or its ring is cut there.
    private fun problemWithRow(focused: Focused, row: Expected.Row, screenshot: Bitmap): String? {
        if (focused.bounds.height() < px(row.leastHeight)) return "CLIPPED focus"
        return problemWithBlock(focused.bounds, screenshot)
    }

    // A block drawn as large as it is reported: whole inside the safe area, the ring round all four sides.
    private fun problemWithBlock(bounds: Rect, screenshot: Bitmap): String? {
        val safe = bounds.left >= px(SAFE_SIDE) && bounds.right <= screenshot.width - px(SAFE_SIDE)
        if (!safe || bounds.top < 0 || bounds.bottom > px(SAFE_FOOT)) return "OUTSIDE THE SAFE AREA"
        val out = px(RING_MIDDLE)
        return ringProblem(screenshot, bounds, bounds.width() / 2 + out, bounds.height() / 2 + out, 1f)
    }

    // The disc at the top of what is reported, in its middle, the ring round it lifted with it.
    private fun problemWithDisc(bounds: Rect, disc: Expected.Disc, screenshot: Bitmap): String? {
        val half = px(disc.size) / 2
        val drawn = Rect(bounds.centerX() - half, bounds.top, bounds.centerX() + half, bounds.top + 2 * half)
        val out = px(RING_MIDDLE)
        return ringProblem(screenshot, drawn, half + out, half + out, LIFT_BUTTON)
    }

    // A time is the row-th below Any time: the right row, not only a time.
    private fun problemWithTimeRow(focused: Focused, time: Expected.TimeRow, screenshot: Bitmap): String? {
        val anyTime = anyTimeMiddle ?: return "WRONG focus: a time before Any time was seen"
        val expectedMiddle = anyTime + time.row * px(SHEET_ROW_PITCH)
        if (abs(focused.content.centerY() - expectedMiddle) > px(2)) return "WRONG focus: another time"
        return problemWithControl(focused, Expected.Control(time.name, height = SHEET_ROW_HEIGHT), screenshot)
    }

    // The reported bounds are cut to what is on screen, so anything smaller than its full size is clipped.
    private fun problemWithCard(bounds: Rect, card: Expected.Card, screenshot: Bitmap): String? {
        if (!isAbout(bounds.width(), card.width)) return "CLIPPED focus"
        if (bounds.height() < px(card.pictureHeight + CAPTION_LEAST)) return "CLIPPED focus"
        val safe = bounds.left >= px(SAFE_SIDE) && bounds.right <= screenshot.width - px(SAFE_SIDE)
        if (!safe || bounds.bottom > px(SAFE_FOOT)) return "OUTSIDE THE SAFE AREA"
        // The lifted picture's whole ring stays inside the safe area on all four sides.
        val foot = bounds.top + px(card.pictureHeight)
        val middle = (bounds.top + foot) / 2
        val centerX = bounds.centerX()
        val lift = 1f + LIFT_GROWTH
        val liftedSafe = centerX - lift * (centerX - bounds.left + px(RING_OUTER)) >= px(SAFE_SIDE) - 1 &&
            centerX + lift * (bounds.right - centerX + px(RING_OUTER)) <= screenshot.width - px(SAFE_SIDE) + 1 &&
            middle - lift * (middle - bounds.top + px(RING_OUTER)) >= px(SAFE_TOP) - 1 &&
            middle + lift * (foot - middle + px(RING_OUTER)) <= px(SAFE_FOOT) + 1
        if (!liftedSafe) return "OUTSIDE THE SAFE AREA"
        ringProblemRoundCard(screenshot, bounds, card)?.let { return it }
        if (!card.captioned) return null
        return problemWithCaption(bounds, screenshot)
    }

    // The ring round the card's picture, which is drawn outside it and lifts with it to 1.08 about its center.
    private fun ringProblemRoundCard(screenshot: Bitmap, bounds: Rect, card: Expected.Card): String? {
        val out = px(RING_MIDDLE)
        val picture = Rect(bounds.left, bounds.top, bounds.right, bounds.top + px(card.pictureHeight))
        return ringProblem(screenshot, picture, picture.width() / 2 + out, picture.height() / 2 + out, 1f + LIFT_GROWTH)
    }

    // The focused card must keep both its lines of words drawn, in whatever text colour.
    private fun problemWithCaption(bounds: Rect, screenshot: Bitmap): String? {
        val foot = bounds.bottom - px(CAPTION_FOOT)
        val secondTop = bounds.bottom - px(SECOND_LINE)
        val titleLine = Rect(bounds.left, foot, bounds.right, secondTop)
        if (!hasWords(screenshot, titleLine)) return "NO CAPTION TITLE"
        val secondLine = Rect(bounds.left, secondTop, bounds.right, bounds.bottom)
        if (!hasWords(screenshot, secondLine)) return "NO CAPTION SECOND LINE"
        return null
    }

    private fun hasWords(screenshot: Bitmap, area: Rect): Boolean =
        listOf(TEXT_PRIMARY_RGB, TEXT_SECONDARY_RGB, TEXT_BLUE_SECONDARY_RGB).sumOf { count(screenshot, area, it) } >= LINE_LEAST

    private fun count(screenshot: Bitmap, area: Rect, wanted: Int): Int =
        (area.top until area.bottom).sumOf { y ->
            (area.left until area.right).count { x -> isShade(screenshot.getPixel(x, y), wanted) }
        }

    // A side menu row is shorter than a touch target, which Android reports it as: what is drawn is its content.
    // Lifted to 1.04 with focus, its ring closes round it; the menu sits in the left margin by design, so its ring may
    // reach the screen's edge there, and the lifted ring round its first and last rows reaches about 1.9 dp into the top
    // and foot margins, where the design places them.
    private fun problemWithRailButton(focused: Focused, screenshot: Bitmap): String? {
        val drawn = focused.content
        if (!isAbout(drawn.width(), MENU_ROW_WIDTH) || !isAbout(drawn.height(), MENU_ROW_HEIGHT)) return "CLIPPED focus"
        val across = px(MENU_ROW_WIDTH / 2 + RING_MIDDLE)
        val down = px(MENU_ROW_HEIGHT / 2 + RING_MIDDLE)
        return ringProblem(screenshot, drawn, across, down, LIFT_BUTTON, hangs = SAFE_SIDE, hangsEnds = MENU_RING_HANG)
    }

    // Why no ring is drawn whole round the bounds' center, its stroke's middle `across` and `down` from it before
    // the lift, null where one is. The ring must close all the way round where `lift` puts it; where it lifts, its
    // drawn pixels stay inside the safe area, allowing a room that hangs `hangs` into a side margin and `hangsEnds` into
    // the top and foot ones, as the menu's first and last rows do where the design places them.
    private fun ringProblem(
        screenshot: Bitmap,
        bounds: Rect,
        across: Int,
        down: Int,
        lift: Float,
        hangs: Int = 0,
        hangsEnds: Int = 0,
    ): String? {
        val halfStroke = px(RING_OUTER - RING_MIDDLE)
        val expected = ringBox(bounds, across, down, lift)
        val side = px(SAFE_SIDE - hangs)
        val screen = PixelBox(0, 0, screenshot.width - 1, screenshot.height - 1)
        val top = px(SAFE_TOP - hangsEnds)
        val foot = px(SAFE_FOOT + hangsEnds)
        val safe = if (lift > 1f) PixelBox(side, top, screenshot.width - side - 1, foot - 1) else screen
        val unlifted = if (lift > 1f) ringBox(bounds, across, down, 1f) else null
        return screenshot.pixels().ringProblem(expected, (2 * halfStroke * lift).roundToInt(), safe, ::isPink, unlifted = unlifted)
    }

    // The outer edge of the ring `across` and `down` from the middle of `bounds` to its stroke's middle, lifted.
    private fun ringBox(bounds: Rect, across: Int, down: Int, lift: Float): PixelBox {
        val halfStroke = px(RING_OUTER - RING_MIDDLE)
        val halfWidth = (across + halfStroke) * lift
        val halfHeight = (down + halfStroke) * lift
        val centerX = bounds.exactCenterX()
        val centerY = bounds.exactCenterY()
        return PixelBox(
            (centerX - halfWidth).roundToInt(),
            (centerY - halfHeight).roundToInt(),
            (centerX + halfWidth).roundToInt() - 1,
            (centerY + halfHeight).roundToInt() - 1,
        )
    }

    private fun isPink(pixel: Int) = isShade(pixel, PINK_RGB)

    private fun isShade(pixel: Int, wanted: Int): Boolean = listOf(16, 8, 0).all { shift ->
        abs((pixel shr shift and 0xFF) - (wanted shr shift and 0xFF)) <= SHADE
    }

    private fun isAbout(pixels: Int, dp: Int) = abs(pixels - px(dp)) <= 1

    private fun px(dp: Int): Int {
        val density = instrumentation.targetContext.resources.displayMetrics.density
        return (dp * density).roundToInt()
    }
}

// The gate's three runs share one process: the last to finish proves every seed pressed all PRESSES of its taps, each
// on its own steps. A filtered single-run check leaves this waiting for runs that never come.
private object GateRuns {
    private const val RUNS = 3
    private val pressesBySeed = mutableMapOf<Int, List<String>>()

    @Synchronized
    fun record(seed: Int, presses: List<String>) {
        pressesBySeed[seed] = presses
        if (pressesBySeed.size < RUNS) return
        val seeds = pressesBySeed.keys.sorted()
        seeds.forEach { each ->
            check(pressesBySeed.getValue(each).size == PRESSES) {
                "seed $each pressed ${pressesBySeed.getValue(each).size} of $PRESSES taps"
            }
        }
        check(pressesBySeed.values.toSet().size == RUNS) { "seeds $seeds pressed the same steps" }
    }
}
