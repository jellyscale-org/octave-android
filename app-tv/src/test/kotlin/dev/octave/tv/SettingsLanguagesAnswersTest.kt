package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.accounts.LEO
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.accounts.SAM
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import mockwebserver3.MockResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val LOAD_FAILED = "Couldn’t load your languages."
private const val SAVE_FAILED = "Couldn’t save this. Try again."
private const val FAILED = """{"action":"retry","reason":"failed","service":"jellyscale"}"""
private const val JAPANESE = """{"audioMode":"preferred","preferredAudioLanguage":"jpn","subtitleMode":"off"}"""

// Languages in Settings while the server is slow, fails, or another account takes the place of the one in use.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SettingsLanguagesAnswersTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()
    private val held = mutableListOf<CountDownLatch>()

    // Home reads what Settings shows as it opens: what the server is to answer then is scripted first.
    private fun openHome() {
        compose.openAsTheAccount()
        compose.setTheEvening()
    }

    // Opening reads the profile list twice; Settings' own read of it is the next.
    private fun afterOpening(answer: () -> MockResponse) {
        val asked = AtomicInteger()
        app.jellyscale.profiles.list = { if (asked.getAndIncrement() < 2) null else answer() }
    }

    @After
    fun stop() {
        held.forEach(CountDownLatch::countDown)
        restoreTheClock()
        app.server.close()
    }

    // While the answer is on its way nothing claims a value, and the other sections can be used.
    @Test
    fun aSlowAnswerShowsNoLanguagesUntilItComes() {
        val release = hold()
        app.jellyscale.languagesAnswer = { release.waitThen(null) }
        openHome()
        compose.openLanguages("Loading…")

        assertFalse(compose.languagesAre(NOTHING_SET))
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Languages, Loading…", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Playback, Skip by 10 seconds", compose.focusedName())

        // The answer moves no focus.
        release.countDown()
        compose.waitUntil(TIMEOUT) { compose.languagesAre(NOTHING_SET) }
        assertEquals("Playback, Skip by 10 seconds", compose.focusedName())
    }

    @Test
    fun languagesThatDidNotLoadCanBeAskedForAgain() {
        app.jellyscale.languagesAnswer = { answer(500, FAILED) }
        openHome()
        compose.openSettingsFromHome()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Languages, Couldn’t load" }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Try again", compose.focusedName())
        compose.onNode(hasText(LOAD_FAILED)).assertIsDisplayed()

        // Back out, the first section's end goes nowhere; into the section again, Try again has focus again.
        compose.press(KEYCODE_BACK)
        assertEquals("Languages, Couldn’t load", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Languages, Couldn’t load", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Try again", compose.focusedName())

        app.jellyscale.languagesAnswer = null
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Audio language: Film’s default" }
        assertFalse(compose.hasWords(LOAD_FAILED))
    }

    // Whose languages these are is part of the answer.
    @Test
    fun aProfileThatDidNotLoadIsTheSameFailure() {
        afterOpening { answer(500, FAILED) }
        openHome()
        compose.openSettingsFromHome()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Languages, Couldn’t load" }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Try again", compose.focusedName())
        compose.onNode(hasText(LOAD_FAILED)).assertIsDisplayed()
    }

    @Test
    fun aChoiceThatWasNotSavedGoesBackAndSaysSo() {
        openHome()
        app.jellyscale.keepLanguagesAnswer = { answer(500, FAILED) }
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        chooseBelow()

        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Subtitles: Off, $SAVE_FAILED" }
        compose.onNode(hasText(SAVE_FAILED), useUnmergedTree = true).assertIsDisplayed()
        // The language it would have started in went back with it.
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Subtitles: Off, $SAVE_FAILED", compose.focusedName())

        app.jellyscale.keepLanguagesAnswer = null
        chooseBelow()
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            app.jellyscale.languagesSent.size == 2
        }
        compose.waitForIdle()
        assertEquals("Subtitles: When the audio isn’t in English", compose.focusedName())
    }

    // The menu was open on the choice that wasn't saved: it closes on its row, which says what is kept.
    @Test
    fun aMenuOpenOnTheChoiceThatWasNotSavedCloses() {
        openHome()
        val release = hold()
        app.jellyscale.keepLanguagesAnswer = { release.waitThen(answer(500, FAILED)) }
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_DPAD_RIGHT)
        chooseBelow()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("English", compose.focusedName())

        release.countDown()
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Audio language: Film’s default, $SAVE_FAILED" }
        // Opened again, it starts on what is kept.
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Film’s default", compose.focusedName())
    }

    // Another row's menu marks what it did before, so the viewer goes on choosing in it.
    @Test
    fun aMenuOpenOnAnotherRowStaysOpen() {
        openHome()
        val release = hold()
        app.jellyscale.keepLanguagesAnswer = { release.waitThen(answer(500, FAILED)) }
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_DPAD_RIGHT)
        chooseBelow()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Off", compose.focusedName())

        release.countDown()
        compose.waitUntil(TIMEOUT) { compose.languagesAre(NOTHING_SET) }
        compose.waitForIdle()
        assertEquals("Off", compose.focusedName())
    }

    // Two choices made faster than the server answers are both kept, one request after the other.
    @Test
    fun aSecondChoiceMadeWhileTheFirstIsSavedIsKeptToo() {
        openHome()
        val release = hold()
        app.jellyscale.keepLanguagesAnswer = { release.waitThen(null) }
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_DPAD_RIGHT)
        chooseBelow()
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            app.jellyscale.languagesSent.isNotEmpty()
        }
        compose.press(KEYCODE_DPAD_DOWN)
        chooseBelow()
        assertEquals("Subtitles: When the audio isn’t in English", compose.focusedName())
        assertEquals(1, app.jellyscale.languagesSent.size)

        // Leaving Settings doesn't lose the one still waiting.
        repeat(3) { compose.press(KEYCODE_BACK) }
        release.countDown()
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            app.jellyscale.languagesSent.size == 2
        }
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            app.jellyscale.languages[MAYA].orEmpty().contains("when-needed")
        }
        assertTrue(app.jellyscale.languages.getValue(MAYA).contains(""""preferredAudioLanguage":"eng""""))
    }

    // A save on its way when another account is chosen belongs to the profile it was made for: the other one shows its own.
    @Test
    fun anotherAccountNeverShowsOrSendsTheFirstOnesLanguages() {
        openHome()
        val release = hold()
        anotherAccountKeepsJapanese()
        app.jellyscale.keepLanguagesAnswer = { release.waitThen(answer(500, FAILED)) }
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_DPAD_RIGHT)
        chooseBelow()
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            app.jellyscale.languagesSent.isNotEmpty()
        }

        switchToTheOtherAccount()
        compose.openLanguages("Japanese audio, no subtitles")
        release.countDown()
        Thread.sleep(300)
        compose.waitForIdle()

        assertEquals("Languages, Japanese audio, no subtitles", compose.focusedName())
        assertFalse(compose.hasWords(SAVE_FAILED))
        assertEquals(listOf("Bearer credential-1"), app.jellyscale.languagesSent.map { it.authorization })
        assertEquals(2, app.signIns.signedIn.value.size)
    }

    // The server ends the first sign-in only once another is in use: that one stays signed in, and in Settings.
    @Test
    fun aSignInThatEndedAfterAnotherTookItsPlaceChangesNothing() {
        openHome()
        val release = hold()
        anotherAccountKeepsJapanese()
        app.jellyscale.keepLanguagesAnswer = { release.waitThen(answer(401, NOT_SIGNED_IN_REFUSAL)) }
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_DPAD_RIGHT)
        chooseBelow()
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            app.jellyscale.languagesSent.isNotEmpty()
        }

        switchToTheOtherAccount()
        compose.openLanguages("Japanese audio, no subtitles")
        release.countDown()
        Thread.sleep(300)
        compose.waitForIdle()

        assertEquals("Languages, Japanese audio, no subtitles", compose.focusedName())
        assertEquals(2, app.signIns.signedIn.value.size)
    }

    @Test
    fun aSignInTheServerEndedLeavesSettings() {
        openHome()
        app.jellyscale.languagesAnswer = { answer(401, NOT_SIGNED_IN_REFUSAL) }
        compose.openSettingsFromHome()

        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            app.signIns.signedIn.value.isEmpty()
        }
        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Add an account" }
    }

    // Another device removed Maya, so the server now has this TV on Sam: Settings neither shows nor changes Sam's.
    @Test
    fun aProfileRemovedBeforeSettingsOpensIsLeft() {
        openHome()
        mayaIsRemovedElsewhere()
        compose.openSettingsFromHome()

        compose.waitForText("Maya’s profile was removed.")
        assertFalse(compose.hasWords("Japanese"))
    }

    @Test
    fun aProfileRemovedWhileSettingsIsOpenIsLeftAsLanguagesOpens() {
        openHome()
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_DPAD_DOWN)
        mayaIsRemovedElsewhere()
        compose.press(KEYCODE_DPAD_UP)

        compose.waitForText("Maya’s profile was removed.")
    }

    // A choice made before the server has said whose languages these are now waits for that, and goes to nobody else.
    @Test
    fun aQuickChoiceIsNotKeptForAnotherProfile() {
        openHome()
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_DPAD_DOWN)
        mayaIsRemovedElsewhere()
        val release = hold()
        app.jellyscale.profiles.list = { release.waitThen(null) }
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_RIGHT)
        chooseBelow()
        assertEquals("Audio language: English", compose.focusedName())
        release.countDown()

        compose.waitForText("Maya’s profile was removed.")
        Thread.sleep(300)
        compose.waitForIdle()
        assertTrue(app.jellyscale.languagesSent.isEmpty())
    }

    private fun mayaIsRemovedElsewhere() {
        app.jellyscale.profiles.has("credential-1", SAM to "Sam")
        app.jellyscale.languages[SAM] = JAPANESE
    }

    // Opens the focused row's menu and chooses the row below the one in use.
    private fun chooseBelow() {
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
    }

    // A second account on this TV, whose only profile, Leo, keeps Japanese audio; the first stays the one in use.
    private fun anotherAccountKeepsJapanese() {
        val first = checkNotNull(app.signIns.active.value)
        app.jellyscale.profiles.has("credential-2", LEO to "Leo")
        app.jellyscale.languages[LEO] = JAPANESE
        app.signInToServer()
        app.signIns.choose(first)
        compose.waitForIdle()
    }

    // From a languages row: the sections, the menu, up to Maya's own row and Who's watching?, then the row below hers.
    private fun switchToTheOtherAccount() {
        repeat(2) { compose.press(KEYCODE_BACK) }
        repeat(RAIL_BUTTONS.size) { if (compose.focusedName() != "Maya") compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForWhosWatching()
        compose.waitUntil(TIMEOUT) { compose.hasDisc("Leo") }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Play")
    }

    private fun hold() = CountDownLatch(1).also { held += it }

    private fun CountDownLatch.waitThen(answer: MockResponse?): MockResponse? {
        await(TIMEOUT, TimeUnit.MILLISECONDS)
        return answer
    }
}
