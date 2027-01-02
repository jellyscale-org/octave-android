package dev.octave.tv

import android.graphics.Bitmap
import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_INFO
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.player.DynamicRange
import dev.octave.player.PictureFacts
import dev.octave.player.SoundFacts
import dev.octave.player.SoundFormat
import dev.octave.player.SoundOutput
import dev.octave.tv.player.HOW_LOADING_TAG
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import dev.octave.tv.settings.KeptSettings
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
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

private const val INFO_FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"
private const val INFO_VERSION_ID = "7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69"
private const val INFO_AUDIO_ID = "sound.0"
private const val INFO_SUB_ID = "sub.0"
private const val INFO_PGS_ID = "sub.1"
private const val INFO_COPY_ID = "sub.2"

private val INFO_TITLE = """{"id":"$INFO_FILM_ID","kind":"film","label":null,"name":"The Quiet Coast",""" +
    """"poster":null,"ready":true,"versions":[{"chapters":null,"id":"$INFO_VERSION_ID",""" +
    """"lengthMs":5712000,"picture":{"codec":"hevc","hdr":"hdr10","height":2160,"width":3840},"state":"ready",""" +
    """"tracks":[""" +
    """{"audioDescription":false,"atmos":true,"beside":false,"channels":8,"codec":"truehd","commentary":false,""" +
    """"default":true,"forced":false,"hearingImpaired":false,"id":"$INFO_AUDIO_ID","image":false,"kind":"audio",""" +
    """"language":"eng","profile":"Dolby TrueHD + Dolby Atmos","text":false,"title":null},""" +
    """{"audioDescription":false,"beside":false,"channels":null,"codec":"subrip","commentary":false,""" +
    """"default":false,"forced":false,"hearingImpaired":false,"id":"$INFO_SUB_ID","image":false,"kind":"subtitle",""" +
    """"language":"eng","text":true,"title":null},""" +
    """{"audioDescription":false,"beside":false,"channels":null,"codec":"hdmv_pgs_subtitle","commentary":false,""" +
    """"default":false,"forced":false,"hearingImpaired":false,"id":"$INFO_PGS_ID","image":true,"kind":"subtitle",""" +
    """"language":"fra","text":false,"title":null},""" +
    """{"audioDescription":false,"beside":false,"channels":null,"codec":"webvtt","commentary":false,""" +
    """"default":false,"derived":true,"derivedFrom":"$INFO_PGS_ID","forced":false,"hearingImpaired":false,""" +
    """"id":"$INFO_COPY_ID","image":false,"kind":"subtitle","language":"fra","text":true,"title":null}""" +
    """]}],"widePicture":null,"year":1961}"""

private const val LIMIT_ROW = "Picture limit, Best for this TV"

// How it plays panel on Android TV: remote focus, Back stepping, Technical details drill-in, and each playback state.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class HowItPlaysTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val now = AtomicLong(1_000_000)
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device
    private val soundBefore = ServerPlaying.tvSound
    private val storedBefore = KeptSettings.storeContext

    init {
        KeptSettings.storeContext = Dispatchers.Main
    }

    @Before
    fun open() {
        Players.make = { _, _ -> filmPlayer() }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        ServerPlaying.tvSound = {
            TvSound(
                passedThrough = setOf("truehd"),
                plays = setOf("truehd"),
                reported = setOf(SoundFormat.DOLBY_TRUEHD),
            )
        }
        jellyscale.title = INFO_TITLE
        app.signInToServer()
        compose.openAsTheAccount()
    }

    private fun filmPlayer(tracksLater: Boolean = false) = FakePlayer(
        audio = listOf(audio("0", "en", selected = true, fileId = "1")),
        subtitles = listOf(subtitleTrack("sub-0", "en", fileId = "2")),
        tracksLater = tracksLater,
    ).also { players += it }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        ServerPlaying.tvSound = soundBefore
        KeptSettings.storeContext = storedBefore
        app.server.close()
    }

    @Test
    fun openFocusesThePictureLimitAndTechnicalDetailsDrillsInAndOutWithNoFocusLoss() {
        jellyscale.play = { playbackResponse(asItIs = true) }
        playTheFilm()
        publishFacts(
            range = DynamicRange.HDR10,
            output = SoundOutput.PASSED_THROUGH,
        )

        val bareUpper = compose.screen().upperHalf()
        openHowItPlaysFromBar()

        // Upper half stays clear, subtitles rise above the panel, focus lands on Picture limit with a visible ring.
        assertTrue("something drew over the upper half", bareUpper.contentEquals(compose.screen().upperHalf()))
        assertCaptionsClearThePanel()
        assertEquals(LIMIT_ROW, compose.focusedName())
        compose.assertFocusedInsideTheSafeArea(LIMIT_ROW)
        compose.assertRingAroundControl()
        compose.onNode(hasText("Playing as it is: nothing converted, nothing lost.")).assertIsDisplayed()
        compose.onNode(hasText("English 7.1, Dolby TrueHD Atmos")).assertExists()
        saveInfoCapture(compose.screen(), "how-as-it-is.png")

        // The panel stays open past the bar's five-second auto-hide.
        compose.mainClock.advanceTimeBy(6_000L)
        assertEquals(LIMIT_ROW, compose.focusedName())

        // The two rows share a line: Left and Right move between them, and no direction leaves the panel.
        listOf(KEYCODE_DPAD_LEFT, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN).forEach {
            compose.press(it)
            assertEquals(LIMIT_ROW, compose.focusedName())
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Technical details", compose.focusedName())
        compose.assertRingAroundControl()
        listOf(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_DOWN).forEach {
            compose.press(it)
            assertEquals("Technical details", compose.focusedName())
        }
        compose.press(KEYCODE_DPAD_LEFT)
        assertEquals(LIMIT_ROW, compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)

        // Select opens Technical details in place with no focus gap across frames; the read-only table holds focus
        // with no focus ring drawn.
        val frames = compose.focusFrameByFrame(KEYCODE_DPAD_CENTER)
        assertTrue("focus disappeared opening Technical details: $frames", frames.none { it == null })
        assertTrue(compose.focusedName().startsWith("Technical details"))
        compose.onNode(hasText("Direct file")).assertIsDisplayed()
        compose.onNode(hasText("HDR10 · Sent as it is")).assertIsDisplayed()
        compose.onNode(hasText("truehd · 8 channels · Sent as it is")).assertIsDisplayed()
        saveInfoCapture(compose.screen(), "tech-as-it-is.png")

        // First Back returns to How it plays with focus on Technical details across every frame; second closes to the
        // bar's button.
        val backFrames = compose.focusFrameByFrame(KEYCODE_BACK)
        assertTrue("focus disappeared stepping back from Technical details: $backFrames", backFrames.none { it == null })
        assertEquals("Technical details", compose.focusedName())
        compose.assertRingAroundControl()

        compose.press(KEYCODE_BACK)
        assertEquals("How it plays", compose.focusedName())
        val captionsEnd = compose.screen().height * (1f - player.subtitlesCovered)
        val title = compose.onNode(hasText("The Quiet Coast")).fetchSemanticsNode().boundsInRoot
        assertTrue("captions end at $captionsEnd, under the bar with its title at $title", captionsEnd <= title.top)
    }

    @Test
    fun tvChangesRangeAndDecodesUnsupportedSound() {
        ServerPlaying.tvSound = { TvSound(passedThrough = emptySet(), plays = setOf("truehd"), reported = emptySet()) }
        jellyscale.play = { playbackResponse(asItIs = true, shown = "sdr") }
        playTheFilm()
        publishFacts(range = DynamicRange.SDR, output = SoundOutput.DECODED)
        openHowItPlaysFromBar()

        compose.onNode(hasText("Sent as it is. This TV changes the range and sound.")).assertIsDisplayed()
        compose.onNode(hasText("This TV doesn’t support HDR.")).assertIsDisplayed()
        compose.onNode(hasText("English 7.1, Dolby TrueHD, without Atmos")).assertIsDisplayed()
        compose.onNode(hasText("This TV doesn’t support Dolby TrueHD, so Octave decodes it here.")).assertIsDisplayed()
        compose.assertFocusedInsideTheSafeArea(LIMIT_ROW)
        compose.assertRingAroundControl()
        saveInfoCapture(compose.screen(), "how-tv-changes.png")

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("Sent as it is · shown in standard range on this TV")).assertIsDisplayed()
        compose.onNode(hasText("truehd · 8 channels · Decoded on this TV")).assertIsDisplayed()
        saveInfoCapture(compose.screen(), "tech-decoded.png")
    }

    @Test
    fun viewerTurnedOffDolbyTrueHdInSettingsShowsSettingsReason() {
        turnOffDolbyTrueHd()
        jellyscale.play = { playbackResponse(asItIs = true) }
        playTheFilm()
        publishFacts(range = DynamicRange.HDR10, output = SoundOutput.DECODED)
        openHowItPlaysFromBar()

        compose.onNode(hasText("Sent as it is. This TV changes the sound.")).assertIsDisplayed()
        compose.onNode(hasText("English 7.1, Dolby TrueHD, without Atmos")).assertIsDisplayed()
        compose.onNode(hasText("You turned off Dolby TrueHD in Settings, so Octave decodes it here.")).assertIsDisplayed()
        compose.assertFocusedInsideTheSafeArea(LIMIT_ROW)
        compose.assertRingAroundControl()
        saveInfoCapture(compose.screen(), "how-turned-off-settings.png")
    }

    @Test
    fun serverConvertedHlsShowsReasonsPictureSubtitlesAndTechnicalDetails() {
        jellyscale.play = { playbackResponse(asItIs = false) }
        playTheFilm()
        publishFacts(range = DynamicRange.SDR, output = SoundOutput.DECODED, width = 1920, height = 1080)
        openHowItPlaysFromBar()

        compose.onNode(hasText("Picture and sound are converted for this TV.")).assertIsDisplayed()
        compose.onNode(hasText("This TV plays up to 1080p, so the picture is converted.")).assertIsDisplayed()
        compose.onNode(hasText("This TV doesn’t support HDR10, so the picture is converted. Converted to standard range, with colors adjusted to look right on any screen.")).assertIsDisplayed()
        compose.onNode(hasText("This TV doesn’t support Dolby TrueHD, so the sound is converted.")).assertIsDisplayed()
        compose.onNode(hasText("French subtitles are pictures, which this TV can’t show. A text copy is in the list.")).assertIsDisplayed()
        compose.assertFocusedInsideTheSafeArea(LIMIT_ROW)
        compose.assertRingAroundControl()
        saveInfoCapture(compose.screen(), "how-converted-hls.png")

        // Down keeps focus on the row; no scrolling is needed.
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals(LIMIT_ROW, compose.focusedName())

        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.onNode(hasText("HLS stream")).assertIsDisplayed()
        compose.onNode(hasText("Container repackaged")).assertIsDisplayed()
        compose.onNode(hasText("H.264 · 1920 × 1080")).assertIsDisplayed()
        compose.onNode(hasText("Standard range · re-encoded")).assertIsDisplayed()
        compose.onNode(hasText("aac · 2 channels · converted")).assertIsDisplayed()
        saveInfoCapture(compose.screen(), "tech-converted-hls.png")
    }

    @Test
    fun aFewPictureLanguagesAreNamed() {
        showsPictureSubtitlesIn("fra", "deu", "spa")

        compose.onNode(hasText("French, German and Spanish subtitles are pictures, which this TV can’t show.")).assertIsDisplayed()
    }

    @Test
    @Config(fontScale = 2f)
    fun namesThatWouldTakeMoreThanTwoLinesAreCounted() {
        // Western Frisian, Scottish Gaelic and Norwegian Bokmål.
        showsPictureSubtitlesIn("fry", "gla", "nob")

        compose.onNode(hasText("Subtitles in 3 languages are pictures, which this TV can’t show.")).assertExists()
    }

    @Test
    fun manyPictureTracksAreOneCountedNote() {
        showsPictureSubtitlesIn("ces", "dan", "deu", "ell", "fin", "fra", "ita", "nld", "nor", "pol", "spa")

        compose.onNode(hasText("Subtitles in 11 languages are pictures, which this TV can’t show.")).assertIsDisplayed()
        saveInfoCapture(compose.screen(), "how-pictures-counted.png")
    }

    private fun showsPictureSubtitlesIn(vararg languages: String) {
        val tracks = languages.joinToString("") {
            """{"audioDescription":false,"beside":false,"channels":null,"codec":"hdmv_pgs_subtitle",""" +
                """"commentary":false,"default":false,"forced":false,"hearingImpaired":false,"id":"sub.$it",""" +
                """"image":true,"kind":"subtitle","language":"$it","text":false,"title":null},"""
        }
        // In place of the French pictures and their copy.
        val from = INFO_TITLE.indexOf("""{"audioDescription":false,"beside":false,"channels":null,"codec":"hdmv""")
        jellyscale.title = INFO_TITLE.substring(0, from) + tracks.dropLast(1) + INFO_TITLE.substring(INFO_TITLE.indexOf("]}],\"widePicture"))
        jellyscale.play = { playbackResponse(asItIs = false) }
        playTheFilm()
        publishFacts(range = DynamicRange.SDR, output = SoundOutput.DECODED, width = 1920, height = 1080)
        openHowItPlaysFromBar()
    }

    @Test
    @Config(fontScale = 2f)
    fun largeTextKeepsBothRowsOnALineAndInsideTheSafeArea() {
        jellyscale.play = { playbackResponse(asItIs = false) }
        playTheFilm()
        publishFacts(range = DynamicRange.SDR, output = SoundOutput.DECODED, width = 1920, height = 1080)
        openHowItPlaysFromBar()

        assertEquals(LIMIT_ROW, compose.focusedName())
        compose.assertFocusedInsideTheSafeArea(LIMIT_ROW)
        compose.assertRingAroundControl()

        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Technical details", compose.focusedName())
        compose.assertFocusedInsideTheSafeArea("Technical details")
        compose.press(KEYCODE_DPAD_CENTER)
        assertTrue(compose.focusedName().startsWith("Technical details"))

        compose.press(KEYCODE_BACK)
        assertEquals("Technical details", compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals("How it plays", compose.focusedName())
    }

    @Test
    @Config(fontScale = 3f)
    fun whereTheRowsDontFitOnALineTheyStackAndUpAndDownMoveBetweenThemBeforeScrolling() {
        jellyscale.play = { playbackResponse(asItIs = false) }
        playTheFilm()
        publishFacts(range = DynamicRange.SDR, output = SoundOutput.DECODED, width = 1920, height = 1080)
        openHowItPlaysFromBar()

        assertEquals(LIMIT_ROW, compose.focusedName())
        compose.assertFocusedInsideTheSafeArea(LIMIT_ROW)
        compose.assertRingAroundControl()
        // Stacked, there is nothing beside the row.
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals(LIMIT_ROW, compose.focusedName())
        saveInfoCapture(compose.screen(), "how-large-text-stacked.png")

        val lastNote = hasText("French subtitles are pictures, which this TV can’t show. A text copy is in the list.")
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Technical details", compose.focusedName())
        compose.assertFocusedInsideTheSafeArea("Technical details")
        compose.onNode(lastNote).assertIsNotDisplayed()
        val presses = 30
        repeat(presses) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.onNode(lastNote).assertIsDisplayed()

        // Up goes to the row above before it scrolls, then reads back to the top.
        compose.press(KEYCODE_DPAD_UP)
        assertEquals(LIMIT_ROW, compose.focusedName())
        compose.onNode(lastNote).assertIsDisplayed()
        repeat(presses) { compose.press(KEYCODE_DPAD_UP) }
        compose.onNode(hasText("Picture and sound are converted for this TV.")).assertIsDisplayed()
        assertEquals(LIMIT_ROW, compose.focusedName())

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_BACK)
        assertEquals("Technical details", compose.focusedName())
    }

    @Test
    @Config(fontScale = 2f)
    fun contentTallerThanThePanelScrollsWithUpAndDownAndFocusStaysOnItsRow() {
        jellyscale.play = { playbackResponse(asItIs = false) }
        playTheFilm()
        publishFacts(range = DynamicRange.SDR, output = SoundOutput.DECODED, width = 1920, height = 1080)
        openHowItPlaysFromBar()

        // The panel grows with the large text, and captions keep above its top, wherever that is.
        assertCaptionsClearThePanel()
        assertTrue("captions stay over half the picture", player.subtitlesCovered > 0.5f)
        val lastNote = hasText("French subtitles are pictures, which this TV can’t show. A text copy is in the list.")
        compose.onNode(lastNote).assertIsNotDisplayed()
        saveInfoCapture(compose.screen(), "how-large-text-top.png")
        val presses = 12
        repeat(presses) { compose.press(KEYCODE_DPAD_DOWN) }
        // At the end the whole note sits above the rows, which never moved.
        compose.onNode(lastNote).assertIsDisplayed()
        val noteBottom = compose.onNode(lastNote).fetchSemanticsNode().boundsInRoot.bottom
        val rowTop = compose.onNode(hasContentDescription(LIMIT_ROW)).fetchSemanticsNode().boundsInRoot.top
        assertTrue("the last note ends at $noteBottom, below the row at $rowTop", noteBottom <= rowTop)
        assertEquals(LIMIT_ROW, compose.focusedName())
        compose.assertRingAroundControl()
        // A label never wraps: "Subtitles" is as tall as the one-word "Sound".
        assertEquals(labelBounds("Sound").height, labelBounds("Subtitles").height, 0.5f)
        saveInfoCapture(compose.screen(), "how-large-text-scrolled.png")

        repeat(presses) { compose.press(KEYCODE_DPAD_UP) }
        compose.onNode(hasText("Picture and sound are converted for this TV.")).assertIsDisplayed()
        assertEquals(LIMIT_ROW, compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)

        // The drill-in scrolls the same way, from the top of its own table.
        compose.press(KEYCODE_DPAD_CENTER)
        val lastCell = hasText("aac · 2 channels · converted")
        repeat(12) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.onNode(lastCell).assertIsDisplayed()
        saveInfoCapture(compose.screen(), "tech-large-text-scrolled.png")
        assertTrue(compose.focusedName().startsWith("Technical details"))
    }

    @Test
    @Config(fontScale = 3f)
    fun whenTheLongestLabelTakesOverAThirdOfThePanelLabelsStackAboveTheirValues() {
        jellyscale.play = { playbackResponse(asItIs = false) }
        playTheFilm()
        publishFacts(range = DynamicRange.SDR, output = SoundOutput.DECODED, width = 1920, height = 1080)
        openHowItPlaysFromBar()
        repeat(12) { compose.press(KEYCODE_DPAD_DOWN) }

        val film = labelBounds("The film")
        val sound = labelBounds("Sound")
        assertEquals("a stacked label starts where the table does", film.left, sound.left, 0.5f)
    }

    // Until the player has listed the film's own tracks nothing is said of sound or subtitles (the lists are empty
    // because nothing is known), and the panel's foot is where it is once they arrive.
    @Test
    fun untilThePlayerHasTheFilmsTracksNothingIsClaimedAndTheFootStaysAtTheBottom() {
        Players.make = { _, _ -> filmPlayer(tracksLater = true) }
        jellyscale.play = { playbackResponse(asItIs = true) }
        playTheFilm()
        publishFacts(range = DynamicRange.HDR10, output = SoundOutput.PASSED_THROUGH)
        // The title's tracks are in once Subtitles and audio lists them.
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000L) { compose.hasWords("English") }
        compose.press(KEYCODE_BACK)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("How it plays", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForIdle()

        assertEquals(LIMIT_ROW, compose.focusedName())
        // The table's shape stands in: heads and labels, with a block for each value and no summary yet.
        assertTrue(compose.showsTheLoadingTable())
        assertTrue(compose.hasWords("The film"))
        assertTrue(compose.hasWords("On this TV"))
        assertFalse(compose.hasWords("Off"))
        assertFalse(compose.hasWords("English"))
        assertFalse(compose.hasWords("Playing as it is: nothing converted, nothing lost."))
        val labels = listOf("Picture", "Range", "Sound", "Subtitles")
        val labelsAt = labels.map { labelBounds(it) }
        // Short content still fills the sheet's least height, so the foot stays at its bottom.
        assertEquals(0.5f, player.subtitlesCovered, 0.001f)
        val foot = footBottom()
        assertCaptionsClearThePanel()
        saveInfoCapture(compose.screen(), "how-tracks-pending.png")

        compose.runOnUiThread { player.tracksArrive() }
        compose.waitUntil(5_000L) { !compose.showsTheLoadingTable() }
        compose.waitForIdle()
        // The blocks become values in place: nothing moves.
        assertEquals(labelsAt, labels.map { labelBounds(it) })
        compose.onNode(hasText("Playing as it is: nothing converted, nothing lost.")).assertIsDisplayed()
        assertEquals("the foot stays at the bottom", foot, footBottom(), 0.5f)
        assertCaptionsClearThePanel()
    }

    // The title's tracks didn't come: what the film's subtitles and sound are is unknown, so neither is said, not even
    // as Off.
    @Test
    fun whenTheTitlesTracksDidntComeNoSubtitlesOrSoundAreClaimed() {
        jellyscale.play = { playbackResponse(asItIs = true) }
        playTheFilm(beforePlay = { jellyscale.titleAnswer = { answer(500, "") } })
        publishFacts(range = DynamicRange.HDR10, output = SoundOutput.PASSED_THROUGH)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000L) { compose.hasWords("Picture plays as it is.") }
        compose.waitForIdle()

        assertFalse(compose.hasWords("Off"))
        assertFalse(compose.hasWords("Subtitles"))
        assertFalse(compose.hasWords("Sound"))
        // With no word of the sound, the summary speaks only of the picture.
        assertFalse(compose.hasWords("Playing as it is: nothing converted, nothing lost."))
        compose.onNode(hasText("Picture plays as it is.")).assertIsDisplayed()
        saveInfoCapture(compose.screen(), "how-titles-tracks-failed.png")
    }

    private fun AndroidComposeTestRule<*, *>.showsTheLoadingTable() =
        onAllNodes(hasTestTag(HOW_LOADING_TAG)).fetchSemanticsNodes().isNotEmpty()

    private fun footBottom() = compose.onNode(hasText("Technical details")).fetchSemanticsNode().boundsInRoot.bottom

    // Captions end where the panel begins.
    private fun assertCaptionsClearThePanel() {
        val dialog = SemanticsMatcher.keyIsDefined(SemanticsProperties.IsDialog)
        val titled = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "How it plays")
        val panelTop = compose.onNode(dialog and titled).fetchSemanticsNode().boundsInRoot.top
        val screenHeight = compose.onRoot().fetchSemanticsNode().boundsInRoot.height
        val captionsEnd = screenHeight * (1f - player.subtitlesCovered)
        assertTrue("captions end at $captionsEnd, under the panel at $panelTop", captionsEnd <= panelTop)
    }

    private fun labelBounds(label: String) =
        compose.onAllNodes(hasText(label), useUnmergedTree = true)[0].fetchSemanticsNode().boundsInRoot

    @Test
    fun theRemotesInfoKeyOpensHowItPlaysFromAHiddenBarAndBackClosesToItsButton() {
        jellyscale.play = { playbackResponse(asItIs = true) }
        playTheFilm()
        publishFacts(range = DynamicRange.HDR10, output = SoundOutput.PASSED_THROUGH)

        compose.press(KEYCODE_INFO)
        assertEquals(LIMIT_ROW, compose.focusedName())
        compose.press(KEYCODE_INFO)
        assertEquals(LIMIT_ROW, compose.focusedName())
        compose.press(KEYCODE_BACK)
        assertEquals("How it plays", compose.focusedName())
    }

    @Test
    fun howItPlaysIsADialogWithAPaneTitleAndTechnicalDetailsToo() {
        jellyscale.play = { playbackResponse(asItIs = true) }
        playTheFilm()
        publishFacts(range = DynamicRange.HDR10, output = SoundOutput.PASSED_THROUGH)
        openHowItPlaysFromBar()

        val dialog = SemanticsMatcher.keyIsDefined(SemanticsProperties.IsDialog)
        val titled = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "How it plays")
        compose.onNode(dialog and titled).assertExists()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_CENTER)
        val technical = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Technical details")
        compose.onNode(dialog and technical).assertExists()
    }

    private fun playbackResponse(asItIs: Boolean, shown: String = "hdr10") = if (asItIs) {
        answer(
            201,
            """{"audio":[{"delivery":"in-file","fileOrder":0,"reason":null,"trackId":"$INFO_AUDIO_ID"}],""" +
                """"chosen":null,"delivery":"file","endsAfterSilenceMs":120000,"fileStartMs":0,""" +
                """"how":{"as":"as-it-is","container":{"sent":"as-it-is"},""" +
                """"picture":{"codec":"hevc","hdr":"hdr10","height":2160,"sent":"as-it-is","shown":"$shown","width":3840},""" +
                """"sound":{"sent":"as-it-is"},"why":[]},""" +
                """"id":"0b6f3c1e-2d4a-4e8b-9c7d-5a1f2e3d4c01","lengthMs":5712000,""" +
                """"link":"${jellyscale.linkPath(1, "file")}","mimeType":"video/x-matroska",""" +
                """"reportEveryMs":10000,"startMs":0,""" +
                """"subtitles":[{"delivery":"in-file","fileOrder":0,"reason":null,"trackId":"$INFO_SUB_ID"}],""" +
                """"titleId":"$INFO_FILM_ID","versionId":"$INFO_VERSION_ID"}""",
        )
    } else {
        answer(
            201,
            """{"audio":[{"delivery":"in-stream","fileOrder":null,"reason":null,"trackId":"$INFO_AUDIO_ID"}],""" +
                """"chosen":null,"delivery":"hls","endsAfterSilenceMs":120000,"fileStartMs":0,""" +
                """"how":{"as":"converted","container":{"sent":"converted"},""" +
                """"picture":{"codec":"h264","filmCodec":"hevc","filmHeight":2160,"filmWidth":3840,""" +
                """"hdr":"hdr10","height":1080,"sent":"re-encoded","shown":"sdr","width":1920},""" +
                """"sound":{"channels":2,"codec":"aac","filmChannels":8,"filmCodec":"truehd","sent":"converted"},""" +
                """"why":["picture-not-played","size-not-played","range-not-played","fewer-lines","standard-range","sound-not-played","fewer-channels"]},""" +
                """"id":"0b6f3c1e-2d4a-4e8b-9c7d-5a1f2e3d4c01","lengthMs":5712000,""" +
                """"link":"${jellyscale.linkPath(1, "hls")}","mimeType":"application/vnd.apple.mpegurl",""" +
                """"reportEveryMs":10000,"startMs":0,"subtitles":[],""" +
                """"titleId":"$INFO_FILM_ID","versionId":"$INFO_VERSION_ID"}""",
        )
    }

    private fun publishFacts(range: DynamicRange, output: SoundOutput, width: Int = 3840, height: Int = 2160) {
        compose.runOnUiThread {
            player.publish(
                player.state.copy(
                    picture = PictureFacts(
                        format = "video/hevc",
                        decoder = "c2.android.hevc.decoder",
                        hardwareDecoder = true,
                        width = width,
                        height = height,
                        pixelAspectRatio = 1f,
                        frameRate = 24f,
                        dolbyVisionProfile = null,
                        range = range,
                        displayRefreshRate = 60f,
                        frameRateMatched = false,
                    ),
                    sound = SoundFacts(
                        format = "audio/true-hd",
                        channels = 8,
                        atmos = null,
                        decoder = if (output == SoundOutput.DECODED) "ffmpeg" else null,
                        output = output,
                    ),
                ),
            )
        }
        compose.waitForIdle()
    }

    private fun playTheFilm(beforePlay: () -> Unit = {}) {
        compose.openTheLead()
        compose.waitForPagePlay()
        beforePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000L) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        val done = CountDownLatch(1)
        ServerPlaying.reports.execute { done.countDown() }
        assertTrue(done.await(5_000L, TimeUnit.MILLISECONDS))
        compose.waitForIdle()
    }

    private fun openHowItPlaysFromBar() {
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("Subtitles and audio", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("How it plays", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        // The film's tracks arrive on their own clock: the panel says nothing about the film until they have.
        compose.waitUntil(5_000L) {
            val loaded = compose.hasWords("Sound") && !compose.showsTheLoadingTable()
            // Until the tracks are in, nothing is claimed about the film.
            if (!loaded) assertFalse(compose.hasWords("Playing as it is: nothing converted, nothing lost."))
            loaded
        }
        compose.waitForIdle()
    }

    private fun turnOffDolbyTrueHd() {
        compose.openSettings()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000L) { compose.hasWords("Send as it is") }
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Dolby TrueHD, with Atmos, Off, Turned off by you: decoded on this TV", compose.focusedName())
        repeat(3) { compose.press(KEYCODE_BACK) }
        compose.press(KEYCODE_DPAD_RIGHT)
    }
}

private fun Bitmap.upperHalf(): IntArray =
    IntArray(width * (height / 2)).also { getPixels(it, 0, width, 0, 0, width, height / 2) }

private fun saveInfoCapture(screen: Bitmap, name: String) {
    val folder = File("build/outputs/how-it-plays").apply { mkdirs() }
    FileOutputStream(File(folder, name)).use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
