package dev.octave.tv

import android.provider.Settings
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import dev.octave.player.DECODED_UNLESS_CHOSEN
import dev.octave.player.SoundFormat
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import dev.octave.tv.settings.KeptSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val OFF_IN_TV = "Off in this TV’s sound settings"
private const val TURNED_OFF = "Turned off by you: decoded on this TV"
private const val SEND_AS_IT_IS = "Send as it is"

// A TV whose sound output takes Dolby Digital and Dolby TrueHD as they are, and no other format.
private val REPORTING = TvSound(
    passedThrough = setOf("ac3", "truehd"),
    plays = emptySet(),
    reported = setOf(SoundFormat.DOLBY_DIGITAL, SoundFormat.DOLBY_TRUEHD),
)

// Settings' Sound section: Automatic follows the TV, and Choose them myself lists each format as a switch where the TV
// reports it, or a way into the TV's own sound settings where it doesn't. What is chosen is kept, and tells the film.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class SoundSettingsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val players = mutableListOf<FakePlayer>()
    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext
    private val soundBefore = ServerPlaying.tvSound
    private val storedBefore = KeptSettings.storeContext
    private var tvReports = REPORTING
    private var reopened: ActivityScenario<MainActivity>? = null

    // Choices are kept in step with the screen. Set here, before the rule opens Octave and its settings.
    init {
        KeptSettings.storeContext = Dispatchers.Main
    }

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        Players.linkContext = Dispatchers.Main
        ServerPlaying.tvSound = { tvReports }
        compose.openWithRemote(compose.activityRule.scenario)
        compose.setTheEvening()
    }

    @After
    fun restore() {
        reopened?.close()
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        ServerPlaying.tvSound = soundBefore
        KeptSettings.storeContext = storedBefore
        restoreTheClock()
    }

    // Automatic is in use until changed, follows the TV, and shows nothing below the two choices.
    @Test
    fun automaticFollowsTheTvAndShowsNothingBelowTheTwoChoices() {
        openSound()
        assertEquals("Sound, Automatic", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)

        assertEquals("Automatic, Follows this TV’s sound settings", compose.focusedName())
        compose.onNode(isFocused()).assertIsSelected()
        compose.onNode(hasContentDescription("Choose them myself")).assertIsNotSelected()
        assertFalse(compose.hasWords(SEND_AS_IT_IS))
        compose.saveDeviceShot("tv-Settings-Sound-Automatic.png")
    }

    // Choose them myself lists the five formats in order: a switch, on, where the TV reports the format, and a row into
    // the TV's sound settings where it doesn't.
    @Test
    fun chooseThemMyselfListsEachFormatFromWhatTheTvReports() {
        chooseThemMyself()

        compose.onNode(hasContentDescription("Sound, Chosen by you")).assertExists()
        val rows = (1..5).map {
            compose.press(KEYCODE_DPAD_DOWN)
            compose.focusedName()
        }
        assertEquals(
            listOf(
                "Dolby Digital, On",
                "Dolby Digital Plus, with Atmos, $OFF_IN_TV",
                "Dolby TrueHD, with Atmos, On",
                "DTS, $OFF_IN_TV",
                "DTS-HD MA, $OFF_IN_TV",
            ),
            rows,
        )
    }

    // A switch turned off says so beneath its name and is kept. Back to Automatic shows nothing below again; the
    // switches come back when Choose them myself does.
    @Test
    fun aSwitchTurnedOffIsKeptWhileAutomaticFollowsTheTv() {
        chooseThemMyself()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Dolby TrueHD, with Atmos, On", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Dolby TrueHD, with Atmos, Off, $TURNED_OFF", compose.focusedName())
        compose.waitUntil(TIMEOUT) { keptFile().contains(SoundFormat.DOLBY_TRUEHD.name) }

        repeat(4) { compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasContentDescription("Sound, Automatic")).assertExists()
        assertFalse(compose.hasWords(SEND_AS_IT_IS))

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.hasWords(SEND_AS_IT_IS) }
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Dolby TrueHD, with Atmos, Off, $TURNED_OFF", compose.focusedName())
    }

    // Under Automatic the film decodes only what Octave always decoded.
    @Test
    fun underAutomaticTheFilmDecodesWhatItAlwaysDid() {
        playTheFilm()
        assertEquals(DECODED_UNLESS_CHOSEN, players.last().media?.notSentAsIs)
        assertFalse(players.last().media?.onlyReported == true)
    }

    // The film decodes the format the viewer turned off, and only that one.
    @Test
    fun theFilmDecodesTheFormatTheViewerTurnedOff() {
        chooseThemMyself()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        // To the sections, to the menu on Settings, then Home.
        repeat(3) { compose.press(KEYCODE_BACK) }
        compose.press(KEYCODE_DPAD_RIGHT)
        playTheFilm()

        assertEquals(setOf(SoundFormat.DOLBY_TRUEHD), players.last().media?.notSentAsIs)
        assertTrue("only what the TV reports is sent", players.last().media?.onlyReported == true)
    }

    // A TV that reports four of the five formats: DTS-HD MA turned off says so beneath its name, and the one it doesn't
    // report, between the switches, is a row into the TV's sound settings.
    @Test
    fun switchesAndRowsIntoTheTvSettingsStandTogether() {
        ServerPlaying.tvSound = {
            val reported = SoundFormat.entries.toSet() - SoundFormat.DOLBY_TRUEHD
            TvSound(passedThrough = emptySet(), plays = emptySet(), reported = reported)
        }
        chooseThemMyself()
        compose.saveDeviceShot("tv-Settings-Sound-Choose.png")
        repeat(5) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("DTS-HD MA, On", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("DTS-HD MA, Off, $TURNED_OFF", compose.focusedName())
        compose.assertFocusedInsideTheSafeArea("the last format")
        compose.assertRingAroundControl()
        compose.saveDeviceShot("tv-Settings-Sound.png")

        repeat(2) { compose.press(KEYCODE_DPAD_UP) }
        assertEquals("Dolby TrueHD, with Atmos, $OFF_IN_TV", compose.focusedName())
    }

    // A format the TV doesn't report has no switch: Select opens the TV's settings.
    @Test
    fun aFormatTheTvDoesNotReportOpensTheTvSettings() {
        chooseThemMyself()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Dolby Digital Plus, with Atmos, $OFF_IN_TV", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)

        assertEquals(Settings.ACTION_SETTINGS, shadowOf(compose.activity).nextStartedActivity.action)
    }

    // The TV's sound output changes while Octave is paused behind the TV's own sound settings: on coming back, the row
    // that was a way into those settings is a switch, and focus stays on it.
    @Test
    fun aFormatTheTvStartsReportingBecomesASwitchWithFocusKept() {
        chooseThemMyself()
        repeat(2) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Dolby Digital Plus, with Atmos, $OFF_IN_TV", compose.focusedName())

        tvReports = REPORTING.copy(reported = REPORTING.reported + SoundFormat.DOLBY_DIGITAL_PLUS)
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Dolby Digital Plus, with Atmos, On" }
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Dolby TrueHD, with Atmos, On", compose.focusedName())
    }

    // The same, the other way: a switch that goes away becomes a way into the TV's settings, focus kept.
    @Test
    fun aFormatTheTvStopsReportingBecomesAWayIntoItsSettingsWithFocusKept() {
        chooseThemMyself()
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Dolby Digital, On", compose.focusedName())

        tvReports = REPORTING.copy(reported = REPORTING.reported - SoundFormat.DOLBY_DIGITAL)
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        compose.waitUntil(TIMEOUT) { compose.focusedNameOrNull() == "Dolby Digital, $OFF_IN_TV" }
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Dolby Digital Plus, with Atmos, $OFF_IN_TV", compose.focusedName())
    }

    // The formats' rows go when what is kept changes to Automatic from outside the screen, under focus on one of them:
    // focus lands on the choice that is left in reach, and keys act from it.
    @Test
    fun focusStaysInReachWhenAutomaticTakesTheFormatRowUnderIt() {
        chooseThemMyself()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Dolby TrueHD, with Atmos, On", compose.focusedName())

        CoroutineScope(Dispatchers.Main).launch { KeptSettings.of(app).chooseSound(false) }
        compose.waitUntil(TIMEOUT) { !compose.hasWords(SEND_AS_IT_IS) }

        assertTrue(compose.focusedName().startsWith("Choose them myself"))
        compose.press(KEYCODE_DPAD_UP)
        assertTrue(compose.focusedName().startsWith("Automatic"))
    }

    // Back up the formats from any depth, Up from the first of them lands on Choose them myself, past the line between
    // them, with that row already in view the moment it takes focus.
    @Test
    fun upFromTheFirstFormatLandsOnARowInView() = upFromTheFirstFormatFromEachDepth()

    // The same where every format is a taller row into the TV's settings, as on a TV that reports none of them.
    @Test
    fun upFromTheFirstFormatLandsOnARowInViewWhereTheTvReportsNoFormat() {
        tvReports = TvSound(passedThrough = emptySet(), plays = emptySet(), reported = emptySet())
        upFromTheFirstFormatFromEachDepth()
    }

    // What was chosen, and the format turned off, are there when Octave opens again.
    @Test
    fun whatIsChosenAndTurnedOffIsThereWhenOctaveOpensAgain() {
        chooseThemMyself()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { keptFile().contains(SoundFormat.DOLBY_TRUEHD.name) }

        compose.activityRule.scenario.close()
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val again = ActivityScenario.launch(MainActivity::class.java).also { reopened = it }
        compose.waitUntil(TIMEOUT) { opened(again) }
        compose.waitForIdle()
        again.press(KEYCODE_DPAD_LEFT)
        repeat(3) { again.press(KEYCODE_DPAD_DOWN) }
        again.press(KEYCODE_DPAD_CENTER)
        again.press(KEYCODE_DPAD_DOWN)
        compose.onNode(hasContentDescription("Sound, Chosen by you")).assertExists()

        again.press(KEYCODE_DPAD_RIGHT)
        compose.waitUntil(TIMEOUT) { compose.hasWords(SEND_AS_IT_IS) }
        repeat(3) { again.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Dolby TrueHD, with Atmos, Off, $TURNED_OFF", compose.focusedName())
    }

    private fun ActivityScenario<MainActivity>.press(key: Int) {
        compose.waitForIdle()
        onActivity { activity ->
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
            activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        }
        compose.waitForIdle()
    }

    private fun upFromTheFirstFormatFromEachDepth() {
        chooseThemMyself()
        (2..5).forEach { depth ->
            val where = "back up from $depth formats down"
            repeat(depth) { compose.press(KEYCODE_DPAD_DOWN) }
            repeat(depth - 1) { compose.press(KEYCODE_DPAD_UP) }
            assertTrue(where, compose.focusedName().startsWith("Dolby Digital,"))

            compose.mainClock.autoAdvance = false
            compose.runOnUiThread {
                compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KEYCODE_DPAD_UP))
                compose.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KEYCODE_DPAD_UP))
            }

            assertTrue(where, compose.focusedName().startsWith("Choose them myself"))
            try {
                compose.onNode(isFocused()).assertIsDisplayed()
            } catch (hidden: AssertionError) {
                throw AssertionError("$where: ${hidden.message}", hidden)
            }
            compose.mainClock.autoAdvance = true
        }
    }

    private fun keptFile(): String =
        app.filesDir.resolve("datastore/playback.preferences_pb").takeIf { it.exists() }?.readText(Charsets.ISO_8859_1).orEmpty()

    private fun openSound() {
        compose.openSettings()
        compose.press(KEYCODE_DPAD_DOWN)
    }

    // On Choose them myself, once the TV's formats are listed.
    private fun chooseThemMyself() {
        openSound()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.hasWords(SEND_AS_IT_IS) }
    }

    private fun playTheFilm() {
        compose.openNineWintersNorth()
        compose.press(KEYCODE_DPAD_CENTER)
    }
}
