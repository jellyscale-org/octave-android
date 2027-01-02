package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.accounts.MAYA
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONObject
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

private const val MAYA_NOT_CURRENT = """{"current":false,"id":"$MAYA","name":"Maya"}"""
private const val BEN = """{"current":false,"id":"two","name":"Ben"}"""

// The languages a profile keeps, in Settings: what each row says, choosing in its menu, and what the server is sent.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SettingsLanguagesTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()

    // Home reads what Settings shows as it opens: what the server is to answer then is scripted first.
    private fun openHome() {
        compose.openAsTheAccount()
        compose.setTheEvening()
    }

    @After
    fun stop() {
        restoreTheClock()
        app.server.close()
    }

    // Languages is first, under the profile's name, then the name itself; what stays on this TV is under This TV.
    @Test
    fun settingsOpensOnTheProfilesLanguagesWithThisTvsOwnSettingsBelow() {
        openHome()
        compose.openLanguages(NOTHING_SET)

        compose.onNode(hasText("Maya") and isHeading()).assertIsDisplayed()
        compose.onNode(hasText("This TV") and isHeading()).assertIsDisplayed()
        compose.onNode(hasText("Maya’s own, on every device where Maya is chosen.")).assertIsDisplayed()
        compose.assertRingAroundControl()
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Languages, $NOTHING_SET", compose.focusedName())
        val below = List(6) {
            compose.press(KEYCODE_DPAD_DOWN)
            compose.focusedName().substringBefore(",")
        }
        assertEquals(listOf("Name", "Playback", "Sound", "Signed-in devices", "Account", "About"), below)
    }

    // The viewer's own language comes first, then the rest A to Z; a choice applies at once and lasts.
    @Test
    fun anAudioLanguageChosenIsKeptForTheProfile() {
        openHome()
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Audio language: Film’s default", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Film’s default", compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Film’s default", compose.focusedName())
        val first = List(3) {
            compose.press(KEYCODE_DPAD_DOWN)
            compose.focusedName()
        }
        assertEquals(listOf("English", "Abkhazian", "Afar"), first)
        compose.pressDownTo("Japanese")
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals("Audio language: Japanese", compose.focusedName())
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            app.jellyscale.languagesSent.isNotEmpty()
        }
        assertKept("""{"audioMode":"preferred","preferredAudioLanguage":"jpn","subtitleMode":"off"}""")

        // Settings opened again asks the server again.
        repeat(3) { compose.press(KEYCODE_BACK) }
        compose.openLanguages("Japanese audio, no subtitles")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Japanese", compose.focusedName())
        repeat(200) { compose.press(KEYCODE_DPAD_UP) }
        assertEquals("Film’s default", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            app.jellyscale.languagesSent.size == 2
        }
        assertKept(NO_LANGUAGES_SET)
    }

    // Turning subtitles on the first time takes the viewer's own language with it; there is no language to choose
    // while they are off.
    @Test
    fun subtitlesTurnedOnStartInTheViewersOwnLanguage() {
        openHome()
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_DPAD_RIGHT)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Subtitles: Off", compose.focusedName())

        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Off", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("When the audio isn’t in English", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Subtitles: When the audio isn’t in English", compose.focusedName())
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            app.jellyscale.languagesSent.isNotEmpty()
        }
        assertKept("""{"audioMode":"original","preferredSubtitleLanguage":"eng","subtitleMode":"when-needed"}""")

        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Subtitle language: English", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("English", compose.focusedName())
        compose.pressDownTo("French")
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Subtitle language: French", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals("Languages, Film’s audio, French subtitles when needed", compose.focusedName())

        // Off keeps the language for the next time.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Subtitles: Off", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Always", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)
        assertEquals("Languages, Film’s audio, French subtitles", compose.focusedName())
    }

    @Test
    fun backClosesAMenuOnItsRowChangingNothing() {
        openHome()
        compose.openLanguages(NOTHING_SET)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals("Afar", compose.focusedName())

        compose.press(KEYCODE_BACK)
        assertEquals("Audio language: Film’s default", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals("Languages, $NOTHING_SET", compose.focusedName())
        assertTrue(app.jellyscale.languagesSent.isEmpty())
    }

    // Another device can keep a language with its region, which this menu doesn't list: it is named, shown as the one in
    // use, and sent back as it came when something else changes.
    @Test
    fun aLanguageKeptWithItsRegionIsNamedAndSentBackAsItCame() {
        app.jellyscale.languages[MAYA] =
            """{"audioMode":"preferred","preferredAudioLanguage":"por-BR","subtitleMode":"off"}"""
        openHome()
        compose.openLanguages("Portuguese (Brazil) audio, no subtitles")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Portuguese (Brazil)", compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.press(KEYCODE_BACK)

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.waitForIdle()
            app.jellyscale.languagesSent.isNotEmpty()
        }
        assertKept(
            """{"audioMode":"preferred","preferredAudioLanguage":"por-BR","preferredSubtitleLanguage":"eng",""" +
                """"subtitleMode":"always"}""",
        )
    }

    // A profile the server gives no name is called by its account's address, where the account has no name either.
    @Test
    fun aProfileWithNoNameIsCalledByItsAccount() {
        app.jellyscale.profiles.has("credential-1", MAYA to " ")
        openHome()
        compose.openLanguages(NOTHING_SET)

        compose.onNode(hasText(app.shownAddress) and isHeading()).assertIsDisplayed()
        assertFalse(compose.hasWords("Maya"))
    }

    // The account's own name comes before its address, as everywhere a profile has no name, and comes even when the
    // viewer has chosen the profile before the server says it.
    @Test
    fun aProfileWithNoNameIsCalledByItsAccountsName() {
        openHome()
        val chosen = CountDownLatch(1)
        app.jellyscale.profiles.accountName = "Beach house"
        app.jellyscale.profiles.naming = {
            chosen.await(TIMEOUT, TimeUnit.MILLISECONDS)
            null
        }
        chooseMayaAgain()
        chosen.countDown()
        app.jellyscale.profiles.has("credential-1", MAYA to " ")
        compose.openLanguages(NOTHING_SET)

        compose.waitForText("Beach house")
        compose.onNode(hasText("Beach house") and isHeading()).assertIsDisplayed()
        compose.onNode(hasText("Beach house’s own, on every device where Beach house is chosen.")).assertIsDisplayed()
    }

    // So is one the server doesn't say is this TV's, rather than seeming to load for good.
    @Test
    fun aProfileTheServerDoesNotNameIsCalledByItsAccount() {
        // Opening reads the profile list twice; Settings' own read of it is the next.
        val asked = AtomicInteger()
        app.jellyscale.profiles.list = {
            if (asked.getAndIncrement() < 2) null else answer(200, """{"profiles":[$MAYA_NOT_CURRENT,$BEN]}""")
        }
        openHome()
        compose.openLanguages(NOTHING_SET)

        compose.onNode(hasText(app.shownAddress) and isHeading()).assertIsDisplayed()
        assertFalse(compose.hasWords("Ben"))
    }

    // From Home, through Who's watching?, which reads the account's name.
    private fun chooseMayaAgain() {
        compose.press(KEYCODE_DPAD_LEFT)
        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        assertEquals("Maya", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForWhosWatching()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForFocus("Play")
    }

    private fun assertKept(expected: String) {
        val sent = app.jellyscale.languagesSent.last()
        assertEquals("Bearer credential-1", sent.authorization)
        assertEquals(JSONObject(expected).toString(), JSONObject(sent.body).toString())
    }
}
