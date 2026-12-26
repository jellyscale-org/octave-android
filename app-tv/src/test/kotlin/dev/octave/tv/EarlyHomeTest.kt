package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import dev.octave.session.Answered
import dev.octave.tv.accounts.SAM
import dev.octave.tv.pictures.Pictures
import java.time.Duration
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock

// Well past the moment focus has to rest on a profile, and short of it.
private const val RESTED = 700L
private const val PASSING = 100L

private const val A_MINUTE = 61_000L
private const val PAST_GIVING_UP = 21_000L
private const val WAIT_MILLIS = 30_000L

private const val RETRY_REFUSAL = """{"action":"retry","reason":"unavailable","service":"jellyscale"}"""

// Home loaded for the profile that keeps focus on Who's watching?, before it is chosen.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = EarlyHomeApp::class)
class EarlyHomeTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<EarlyHomeApp>()

    // A cold start with the clock stopped, so that no profile rests until the test says.
    private fun open() {
        val scenario = compose.activityRule.scenario
        compose.waitUntil(WAIT_MILLIS) { opened(scenario) }
        compose.mainClock.autoAdvance = false
        scenario.onActivity { ViewModelProvider(it)[KeptOpening::class.java].opening = null }
        // Pictures an earlier test drew are not this cold start's.
        Pictures.forgetAll()
        compose.openAgain(scenario)
        until { compose.focusedNameOrNull()?.startsWith("Maya") == true }
        // Of the run before the activity was made again.
        app.asked.clear()
        app.loadedAhead.clear()
        app.drawn.clear()
    }

    private fun until(what: () -> Boolean) = compose.waitUntil(WAIT_MILLIS) {
        compose.mainClock.advanceTimeByFrame()
        what()
    }

    // Time passes on the screen, and what is asked meanwhile reaches its server and is answered.
    private fun pass(millis: Long) {
        compose.mainClock.advanceTimeBy(millis)
        repeat(10) {
            Thread.sleep(10)
            compose.mainClock.advanceTimeByFrame()
        }
    }

    private fun move(key: Int) {
        compose.pressUndrawn(key)
        pass(PASSING)
    }

    private fun choose(lead: String) {
        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        until { compose.hasWords(lead) && !compose.hasWords("Who’s watching?") }
        pass(RESTED)
    }

    // A TV asleep runs nothing, and its time passes all the same.
    private fun sleep(millis: Long) = ShadowSystemClock.advanceBy(Duration.ofMillis(millis))

    // Chooses the profile with focus, and says whether Home then shows another profile's film.
    private fun homeShowsSamsFilmOnChoosing(): Boolean {
        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        until { !compose.hasWords("Who’s watching?") && listOf("Maya", "Sam").any { compose.hasWords("$it's film") } }
        return compose.hasWords("Sam's film")
    }

    // With focus on a profile that rests, the server makes Sam's choice late: after its list, before Continue watching.
    private fun restWhileSamsChoiceLands() {
        val answer = hold(CONTINUE_WATCHING_ASK)
        move(KEYCODE_DPAD_LEFT)
        pass(RESTED)
        app.profileCalls.make(app.first, SAM)
        answer.countDown()
        pass(RESTED)
    }

    private fun times(request: String) = app.asked.count { it == request }

    private fun titlesAsked() = app.asked.filter { TITLE_ASK in it }

    private fun hold(request: String) = CountDownLatch(1).also { app.held[request] = it }

    @Test
    fun homeIsLoadedForTheProfileWithFocusAndNotAskedForAgainAsItIsChosen() {
        open()
        pass(RESTED)

        assertEquals(1, times("first $RECENT_FILMS"))
        assertEquals(1, times("first $CONTINUE_WATCHING_ASK"))
        assertTrue("${app.profileCalls.asked}", app.profileCalls.asked.none { it.startsWith("select") })

        choose("Maya's film")

        assertEquals("${app.asked}", 1, times("first $RECENT_FILMS"))
        assertEquals("${app.asked}", 1, times("first $RECENT_SHOWS"))
        assertEquals("${app.asked}", 1, times("first $CONTINUE_WATCHING_ASK"))
        assertTrue(app.drawn.isNotEmpty())
        assertTrue("${app.loadedAhead} ${app.drawn}", app.loadedAhead.containsAll(app.drawn))
    }

    // Home takes its lead out of the first row, so a further card is in view, and takes its color from the lead's
    // poster.
    @Test
    fun everyPictureHomeOpensWithWasLoadedBeforeThePress() {
        app.manyToContinue = true
        open()
        pass(RESTED)

        choose("Maya's film")

        assertEquals(emptyList<String>(), app.drawn.filterNot { it in app.loadedAhead })
    }

    // Dropping it would download it again, and going on would compete with Home's own.
    @Test
    fun aPictureOnItsWayAsHomeOpensIsLetFinishAndNoMoreAreStarted() {
        val arrival = CompletableDeferred<Unit>()
        app.holdPictures = arrival
        open()
        pass(RESTED)

        choose("Maya's film")
        arrival.complete(Unit)
        pass(RESTED)

        assertEquals("${app.loadedAhead}", 1, app.loadedAhead.size)
        assertEquals(app.loadedAhead.toList(), app.arrivedAhead.toList())
    }

    @Test
    fun theLeadsPageIsAskedForOnce() {
        app.nothingToContinue = true
        open()
        pass(RESTED)
        assertTrue("${app.asked}", titlesAsked().isNotEmpty())

        choose("The Quiet Coast")

        assertEquals("${app.asked}", titlesAsked().distinct(), titlesAsked())
    }

    @Test
    fun movingOnBeforeAProfileRestsAsksNothing() {
        open()
        move(KEYCODE_DPAD_RIGHT)
        move(KEYCODE_DPAD_LEFT)
        move(KEYCODE_DPAD_RIGHT)
        move(KEYCODE_DPAD_DOWN)

        assertEquals(emptyList<String>(), app.asked.toList())
    }

    @Test
    fun onlyTheProfileTheServerHasSelectedLoadsContinueWatchingEarly() {
        open()
        move(KEYCODE_DPAD_RIGHT)
        pass(RESTED)

        assertEquals("${app.asked}", 1, times("first $RECENT_FILMS"))
        assertEquals("${app.asked}", 0, times("first $CONTINUE_WATCHING_ASK"))

        choose("Sam's film")
    }

    @Test
    fun twoProfilesOfOneAccountShareRecentlyAdded() {
        open()
        pass(RESTED)
        move(KEYCODE_DPAD_RIGHT)
        pass(RESTED)

        assertEquals("${app.asked}", 1, times("first $RECENT_FILMS"))
    }

    // Another device, or a switch that failed, can leave the list on screen behind the server.
    @Test
    fun aProfileTheServerHasSinceLeftDoesNotTakeAnothersContinueWatching() {
        open()
        app.profileCalls.make(app.first, SAM)
        pass(RESTED)

        assertEquals("${app.asked}", 0, times("first $CONTINUE_WATCHING_ASK"))

        choose("Maya's film")
    }

    @Test
    fun aChoiceSentWhileContinueWatchingIsOnItsWayHasItAskedForAgain() {
        val answer = hold(CONTINUE_WATCHING_ASK)
        open()
        pass(RESTED)
        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        pass(RESTED)
        answer.countDown()
        until { compose.hasWords("Maya's film") }

        assertEquals("${app.asked}", 2, times("first $CONTINUE_WATCHING_ASK"))
    }

    @Test
    fun aPressWhileHomeIsLoadingJoinsIt() {
        val answer = hold(RECENT_FILMS)
        open()
        pass(RESTED)
        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        pass(RESTED)
        answer.countDown()
        until { compose.hasWords("Maya's film") }

        assertEquals("${app.asked}", 1, times("first $RECENT_FILMS"))
    }

    @Test
    fun whatWasLoadedEarlyIsAskedForAgainAfterAMinuteOfSleep() {
        open()
        pass(RESTED)
        sleep(A_MINUTE)

        choose("Maya's film")

        assertEquals("${app.asked}", 2, times("first $RECENT_FILMS"))
        assertEquals("${app.asked}", 2, times("first $CONTINUE_WATCHING_ASK"))
    }

    @Test
    fun aProfileRestedOnAMinuteLaterLoadsItsAccountAgain() {
        open()
        pass(RESTED)
        sleep(A_MINUTE)
        move(KEYCODE_DPAD_RIGHT)
        pass(RESTED)

        assertEquals("${app.asked}", 2, times("first $RECENT_FILMS"))
    }

    // The server may make a choice it never answered, at any time after.
    @Test
    fun aChoiceNeverAnsweredAndMadeLateDoesNotPutItsContinueWatchingUnderAnother() {
        app.profileCalls.selection = { _, id -> if (id == SAM) awaitCancellation() else null }
        open()
        move(KEYCODE_DPAD_RIGHT)
        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        until { "select $SAM" in app.profileCalls.asked }
        pass(PAST_GIVING_UP)

        restWhileSamsChoiceLands()

        assertFalse(homeShowsSamsFilmOnChoosing())
    }

    @Test
    fun aChoiceNeverAnsweredAndMadeLateDoesNotFollowTheViewerBackToTheProfileInUse() {
        app.profileCalls.selection = { _, id -> if (id == SAM) Answered.NoAnswer else null }
        open()
        choose("Maya's film")
        move(KEYCODE_BACK)
        repeat(RAIL_BUTTONS.size) { if (compose.focusedNameOrNull() != "Maya") move(KEYCODE_DPAD_UP) }
        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        until { compose.hasWords("Who’s watching?") && compose.focusedNameOrNull()?.startsWith("Maya,") == true }
        move(KEYCODE_DPAD_RIGHT)
        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        until { "select $SAM" in app.profileCalls.asked }
        pass(RESTED)

        restWhileSamsChoiceLands()

        assertFalse(homeShowsSamsFilmOnChoosing())
    }

    @Test
    fun anEarlyLoadThatFailsSaysNothingAndHomeLoadsAsBefore() {
        app.refusals[RECENT_FILMS] = RETRY_REFUSAL
        open()
        pass(RESTED)

        assertTrue(compose.hasWords("Who’s watching?"))
        assertTrue(!compose.hasWords("Try again"))

        choose("Maya's film")

        assertEquals("${app.asked}", 2, times("first $RECENT_FILMS"))
    }

    @Test
    fun anEarlyLoadThatFailsAfterThePressHasHomeLoadAsBefore() {
        app.refusals[RECENT_FILMS] = RETRY_REFUSAL
        val answer = hold(RECENT_FILMS)
        open()
        pass(RESTED)
        compose.pressUndrawn(KEYCODE_DPAD_CENTER)
        pass(RESTED)
        answer.countDown()
        until { compose.hasWords("Maya's film") }
        pass(RESTED)

        assertEquals("${app.asked}", 2, times("first $RECENT_FILMS"))
    }

    @Test
    fun aSignInFoundEndedEarlyIsNotGivenUpUnseen() {
        app.refusals[RECENT_FILMS] = NOT_SIGNED_IN_REFUSAL
        open()
        pass(RESTED)

        assertTrue(app.first in app.signIns.signedIn.value)
        assertTrue(compose.hasDisc("Maya"))

        choose("Maya's film")

        assertEquals("${app.asked}", 2, times("first $RECENT_FILMS"))
    }

    @Test
    fun anotherAccountsHomeOpensWithWhatWasLoadedForIt() {
        open()
        move(KEYCODE_DPAD_DOWN)
        pass(RESTED)

        choose("Leo's film")

        assertEquals("${app.asked}", 1, times("second $RECENT_FILMS"))
        assertEquals("${app.asked}", 1, times("second $CONTINUE_WATCHING_ASK"))
        assertEquals(emptyList<String>(), app.drawn.filterNot { it in app.loadedAhead })
    }

    @Test
    fun anotherAccountLoadsWithItsOwnSignInAndNothingIsChosen() {
        open()
        val active = app.signIns.active.value
        move(KEYCODE_DPAD_DOWN)
        pass(RESTED)

        assertEquals("${app.asked}", 1, times("second $RECENT_FILMS"))
        assertEquals("${app.asked}", 1, times("second $CONTINUE_WATCHING_ASK"))
        assertTrue("${app.asked}", app.asked.none { it.startsWith("first") })
        assertTrue(active === app.signIns.active.value)
        assertTrue("${app.profileCalls.asked}", app.profileCalls.asked.none { it.startsWith("select") })
    }
}
