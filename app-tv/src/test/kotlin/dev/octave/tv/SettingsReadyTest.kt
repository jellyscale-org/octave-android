package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.SAM
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val FAILED = """{"action":"retry","reason":"failed","service":"jellyscale"}"""
private const val JAPANESE_AUDIO = """{"audioMode":"preferred","preferredAudioLanguage":"jpn","subtitleMode":"off"}"""
private const val JAPANESE = "Japanese audio, no subtitles"
private const val THREE = "Signed-in devices, 3 devices"

// Settings is read before it is opened, and what was read stays until it is read afresh.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SettingsReadyTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()
    private val held = mutableListOf<CountDownLatch>()

    @Before
    fun serverAnswers() {
        app.jellyscale.servesIdentity = true
        app.jellyscale.deviceListAnswer = { threeDevices() }
    }

    @After
    fun stop() {
        held.forEach(CountDownLatch::countDown)
        restoreTheClock()
        app.server.close()
    }

    @Test
    fun nothingOfSettingsIsAskedBeforeHomeIsUp() {
        val home = hold()
        app.jellyscale.continueWatching = { home.waitThen(answer(200, NOTHING_TO_CONTINUE)) }
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitUntil(TIMEOUT) { app.jellyscale.continueWatchingAsks.isNotEmpty() }
        compose.waitForIdle()

        assertTrue(app.jellyscale.deviceLists.isEmpty())
        assertTrue(app.jellyscale.languageAsks.isEmpty())
        home.countDown()
        compose.waitUntil(TIMEOUT) { app.jellyscale.deviceLists.isNotEmpty() && app.jellyscale.languageAsks.isNotEmpty() }
    }

    @Test
    fun everyValueIsThereAsSettingsOpens() {
        answerOnlyTheFirstReads()
        openHomeAndLetItRead()
        compose.openSettingsFromHome()

        compose.waitUntil(TIMEOUT) { shows(THREE) && shows("Languages, $NOTHING_SET") }
        repeat(6) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.waitForText("jellyscale 1.0.0")
    }

    @Test
    fun openingAgainShowsWhatWasReadThenChangesItInPlace() {
        openHomeAndLetItRead()
        compose.openSettingsFromHome()
        compose.waitUntil(TIMEOUT) { shows(THREE) && shows("Languages, $NOTHING_SET") }
        closeSettings()

        val release = hold()
        app.jellyscale.deviceListAnswer = { release.waitThen(answer(200, deviceListJson(listOf(current())))) }
        compose.openSettingsFromHome()
        assertTrue(shows(THREE))

        val focused = compose.focusedName()
        release.countDown()
        compose.waitUntil(TIMEOUT) { shows("Signed-in devices, 1 device") }
        assertEquals(focused, compose.focusedName())
    }

    @Test
    fun whatWasReadOutlivesTheScreenBeingRecreated() {
        answerOnlyTheFirstReads()
        openHomeAndLetItRead()
        compose.activityRule.scenario.recreate()
        compose.waitForLead("The Quiet Coast")
        compose.openSettingsFromHome()

        compose.waitUntil(TIMEOUT) { shows(THREE) && shows("Languages, $NOTHING_SET") }
    }

    @Test
    fun devicesThatFailToLoadMoveNoFocus() {
        val release = hold()
        app.jellyscale.deviceListAnswer = { release.waitThen(answer(500, FAILED)) }
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForLead("The Quiet Coast")
        compose.openSignedInDevices()
        assertEquals("Signed-in devices, Loading…", compose.focusedName())

        release.countDown()
        compose.waitUntil(TIMEOUT) { shows("Signed-in devices, Couldn’t load") }
        compose.waitForIdle()
        assertEquals("Signed-in devices, Couldn’t load", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Try again", compose.focusedName())
    }

    @Test
    fun tryAgainGivesWayToItsSectionWhenOnlyThisTvTurnsOutToBeSignedIn() {
        app.jellyscale.deviceListAnswer = { answer(500, FAILED) }
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForLead("The Quiet Coast")
        compose.openSettingsFromHome()
        compose.waitUntil(TIMEOUT) { shows("Signed-in devices, Couldn’t load") }
        closeSettings()

        val release = hold()
        app.jellyscale.deviceListAnswer = { release.waitThen(answer(200, deviceListJson(listOf(current())))) }
        compose.openSignedInDevices()
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Try again", compose.focusedName())

        release.countDown()
        compose.waitUntil(TIMEOUT) { shows("Signed-in devices, 1 device") }
        compose.waitForIdle()
        assertEquals("Signed-in devices, 1 device", compose.focusedName())
    }

    // One account's profiles share its sign-in, so the other profile must not be shown what this one keeps.
    @Test
    fun anotherProfileIsNeverShownTheOneBeforesLanguages() {
        app.jellyscale.profiles.has("credential-1", MAYA to "Maya", SAM to "Sam")
        app.jellyscale.languages[MAYA] = JAPANESE_AUDIO
        compose.openAndChooseTheFirstProfile()
        compose.waitUntil(TIMEOUT) { app.jellyscale.languageAsks.isNotEmpty() }
        compose.openLanguages(JAPANESE)
        compose.press(KEYCODE_BACK)

        holdEveryFurtherAnswer()
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(RAIL_BUTTONS.size) { if (compose.focusedName() != "Maya") compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForWhosWatching()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForLead("The Quiet Coast")
        compose.openSettingsFromHome()

        assertTrue(shows("Languages, Loading…"))
        assertTrue(!shows("Languages, $JAPANESE"))
    }

    // Back leaves Settings open with focus in the side menu; choosing Home closes it.
    private fun closeSettings() {
        compose.press(KEYCODE_BACK)
        repeat(RAIL_BUTTONS.size) { if (compose.focusedName() != "Home") compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForLead("The Quiet Coast")
    }

    private fun current() = deviceJson(DEVICE_CURRENT_ID, "SHIELD Android TV", current = true)

    private fun threeDevices() = answer(
        200,
        deviceListJson(
            listOf(current(), deviceJson(DEVICE_CHROME_ID, "Chrome"), deviceJson(DEVICE_LIVING_ROOM_ID, "Living room")),
        ),
    )

    private fun identity() = answer(
        200,
        """{"release":"1.0.0","service":"jellyscale","versions":[{"operations":["identity","contract"],""" +
            """"version":"v1"}]}""",
    )

    private fun openHomeAndLetItRead() {
        compose.openAsTheAccount()
        compose.setTheEvening()
        compose.waitUntil(TIMEOUT) { app.jellyscale.deviceLists.isNotEmpty() && app.jellyscale.languageAsks.isNotEmpty() }
    }

    // The first of each read is answered and every later one is not, so only what was read first can fill Settings.
    private fun answerOnlyTheFirstReads() {
        val never = hold()
        val devices = AtomicInteger()
        val languages = AtomicInteger()
        val releases = AtomicInteger()
        app.jellyscale.deviceListAnswer = {
            if (devices.getAndIncrement() == 0) threeDevices() else never.waitThen(threeDevices())
        }
        app.jellyscale.languagesAnswer = {
            if (languages.getAndIncrement() == 0) null else never.waitThen(answer(200, NO_LANGUAGES_SET))
        }
        app.jellyscale.identityAnswer = {
            if (releases.getAndIncrement() == 0) identity() else never.waitThen(identity())
        }
    }

    private fun holdEveryFurtherAnswer() {
        val never = hold()
        app.jellyscale.deviceListAnswer = { never.waitThen(threeDevices()) }
        app.jellyscale.languagesAnswer = { never.waitThen(answer(200, NO_LANGUAGES_SET)) }
    }

    private fun shows(name: String) = compose.onAllNodes(hasContentDescription(name)).fetchSemanticsNodes().isNotEmpty()

    private fun hold() = CountDownLatch(1).also { held += it }

    private fun CountDownLatch.waitThen(answer: MockResponse): MockResponse {
        await(TIMEOUT, TimeUnit.MILLISECONDS)
        return answer
    }
}
