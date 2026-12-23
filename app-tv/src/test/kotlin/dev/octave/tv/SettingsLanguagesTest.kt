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
import org.json.JSONObject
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

// The languages a profile keeps, in Settings: what each row says, choosing in its menu, and what the server is sent.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = SignOutApp::class)
class SettingsLanguagesTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<SignOutApp>()

    @Before
    fun open() {
        compose.openAsTheAccount()
        compose.setTheEvening()
    }

    @After
    fun stop() {
        restoreTheClock()
        app.server.close()
    }

    // Languages is first, under the profile's name; what stays on this TV is under This TV.
    @Test
    fun settingsOpensOnTheProfilesLanguagesWithThisTvsOwnSettingsBelow() {
        compose.openLanguages(NOTHING_SET)

        compose.onNode(hasText("Ada") and isHeading()).assertIsDisplayed()
        compose.onNode(hasText("This TV") and isHeading()).assertIsDisplayed()
        compose.onNode(hasText("Ada’s own, on every device where Ada is chosen.")).assertIsDisplayed()
        compose.assertRingAroundControl()
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Languages, $NOTHING_SET", compose.focusedName())
        val below = List(5) {
            compose.press(KEYCODE_DPAD_DOWN)
            compose.focusedName().substringBefore(",")
        }
        assertEquals(listOf("Playback", "Sound", "Shared screen", "Signed-in devices", "About"), below)
    }

    // The viewer's own language comes first, then the rest A to Z; a choice applies at once and lasts.
    @Test
    fun anAudioLanguageChosenIsKeptForTheProfile() {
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
        compose.waitUntil(TIMEOUT) { app.jellyscale.languagesSent.isNotEmpty() }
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
        compose.waitUntil(TIMEOUT) { app.jellyscale.languagesSent.size == 2 }
        assertKept(NO_LANGUAGES_SET)
    }

    // Turning subtitles on the first time takes the viewer's own language with it; there is no language to choose
    // while they are off.
    @Test
    fun subtitlesTurnedOnStartInTheViewersOwnLanguage() {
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
        compose.waitUntil(TIMEOUT) { app.jellyscale.languagesSent.isNotEmpty() }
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
        app.jellyscale.languages["Bearer credential-1"] =
            """{"audioMode":"preferred","preferredAudioLanguage":"por-BR","subtitleMode":"off"}"""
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
        compose.waitUntil(TIMEOUT) { app.jellyscale.languagesSent.isNotEmpty() }
        assertKept(
            """{"audioMode":"preferred","preferredAudioLanguage":"por-BR","preferredSubtitleLanguage":"eng",""" +
                """"subtitleMode":"always"}""",
        )
    }

    // A profile the server gives no name is called by its account's address.
    @Test
    fun aProfileWithNoNameIsCalledByItsAccount() {
        app.jellyscale.profilesAnswer = { answer(200, """{"profiles":[{"current":true,"id":"one","name":" "}]}""") }
        compose.openLanguages(NOTHING_SET)

        compose.onNode(hasText(app.shownAddress) and isHeading()).assertIsDisplayed()
        assertFalse(compose.hasWords("Ada"))
    }

    // So is one the server doesn't say is this TV's, rather than seeming to load for good.
    @Test
    fun aProfileTheServerDoesNotNameIsCalledByItsAccount() {
        app.jellyscale.profilesAnswer = { answer(200, """{"profiles":[{"current":false,"id":"two","name":"Ben"}]}""") }
        compose.openLanguages(NOTHING_SET)

        compose.onNode(hasText(app.shownAddress) and isHeading()).assertIsDisplayed()
        assertFalse(compose.hasWords("Ben"))
    }

    private fun assertKept(expected: String) {
        val sent = app.jellyscale.languagesSent.last()
        assertEquals("Bearer credential-1", sent.authorization)
        assertEquals(JSONObject(expected).toString(), JSONObject(sent.body).toString())
    }
}
