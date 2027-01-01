package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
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

private const val MAIN = "main-en"
private const val C1 = "comm-1"
private const val C2 = "comm-2"
private const val C3 = "comm-3"
private const val C4 = "comm-4"

private val LONG_NAMES = "Commentary by Mara Lindqvist, Joel Okafor, Priya Raman, Ben Castellane, Noor Haddad, " +
    "Will Ferris and Tessa Kowalski"

private fun commentaryTitle(vararg extraTracks: String): String {
    val tracks = listOf(
        """{"audioDescription":false,"atmos":true,"beside":false,"channels":8,"codec":"truehd","commentary":false,"default":true,"forced":false,"hearingImpaired":false,"id":"$MAIN","image":false,"kind":"audio","language":"eng","profile":"Dolby TrueHD + Dolby Atmos","text":false,"title":null}""",
        *extraTracks,
        """{"audioDescription":false,"beside":false,"channels":null,"codec":"subrip","commentary":false,"default":false,"forced":false,"hearingImpaired":false,"id":"sub-en","image":false,"kind":"subtitle","language":"eng","text":true,"title":null}""",
        """{"audioDescription":false,"beside":false,"channels":null,"codec":"subrip","commentary":false,"default":false,"forced":false,"hearingImpaired":false,"id":"sub-fr","image":false,"kind":"subtitle","language":"fra","text":true,"title":null}""",
    ).joinToString(",")
    return """{"id":"${QuietCoastSound.FILM_ID}","kind":"film","label":null,"name":"The Quiet Coast","poster":null,"ready":true,""" +
        """"versions":[{"chapters":null,"id":"$FIRST_VERSION_ID","lengthMs":5712000,""" +
        """"picture":{"codec":"hevc","hdr":"sdr","height":1080,"width":1920},"state":"ready","tracks":[$tracks]}],""" +
        """"widePicture":null,"year":1961}"""
}

private fun commJson(id: String, title: String?, language: String = "eng", codec: String = "ac3") =
    """{"audioDescription":false,"beside":false,"channels":2,"codec":"$codec","commentary":true,"default":false,"forced":false,"hearingImpaired":false,"id":"$id","image":false,"kind":"audio","language":"$language","text":false,"title":${title?.let { "\"$it\"" } ?: "null"}}"""

private val STREAM = PlayedSound(
    "hls",
    """[{"delivery":"in-stream","fileOrder":null,"reason":null,"trackId":"$MAIN"}]""",
    """{"sent":"as-it-is","codec":"truehd","channels":8,"filmCodec":"truehd","filmChannels":8}""",
)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class CommentaryTracksTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device
    private val soundBefore = ServerPlaying.tvSound

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer() }
        ServerPlaying.clock = Clock { 1_000_000 }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("hls")) }
        ServerPlaying.tvSound = {
            TvSound(passedThrough = setOf("truehd", "ac3", "dts"), plays = setOf("truehd", "ac3", "dts"))
        }
        app.jellyscale.sound = { STREAM }
        app.signInToServer()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        ServerPlaying.tvSound = soundBefore
        app.server.close()
    }

    @Test
    fun namedCommentariesShowSpeakersAboveFormatAndReadFullTitleToTalkBack() {
        app.jellyscale.title = commentaryTitle(
            commJson(C1, "Commentary by director Ana Whitlock and writer Tomas Reyes"),
            commJson(C2, LONG_NAMES),
            commJson(C3, "Commentary by production designer Oren Vale and composer Lucia Brandt"),
            commJson(C4, "Commentary by film historian Peter Hallam"),
        )
        openAudioPanelOnFirstCommentary()

        compose.onNode(hasText("Commentary by director Ana Whitlock and writer Tomas Reyes")).assertIsDisplayed()
        compose.onNode(hasContentDescription("$LONG_NAMES English stereo, Dolby Digital")).assertExists()
        assertTrue(compose.focusedName().startsWith("Commentary by director Ana Whitlock and writer Tomas Reyes"))
        val titleLayout = layoutOf("Commentary by director Ana Whitlock and writer Tomas Reyes")
        val beneathLayout = layoutOf("English stereo, Dolby Digital")
        assertEquals(14.sp, titleLayout.layoutInput.style.fontSize)
        assertEquals(12.sp, beneathLayout.layoutInput.style.fontSize)
        val longLayout = layoutOf(LONG_NAMES)
        assertTrue("expected long commentary to wrap onto multiple lines", longLayout.lineCount >= 3)
        assertFalse("long commentary overflowed vertically", longLayout.hasVisualOverflow)
        assertFalse("long commentary was ellipsized", longLayout.isLineEllipsized(longLayout.lineCount - 1))
        compose.saveDeviceShot("tv-Player-Audio-Commentary.png")
    }

    private fun layoutOf(words: String): TextLayoutResult {
        val node = compose.onAllNodes(hasText(words), useUnmergedTree = true).fetchSemanticsNodes().first()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        return layouts.single()
    }

    @Test
    fun unnamedCommentariesAreNumberedByPositionAmongAllCommentaries() {
        app.jellyscale.title = commentaryTitle(
            commJson(C1, "Commentary by director Ana Whitlock and writer Tomas Reyes"),
            commJson(C2, null),
            commJson(C3, "Audio track 3"),
            commJson(C4, "Commentary by director Ana Whitlock (in German)", language = "deu", codec = "dts"),
        )
        openAudioPanelOnFirstCommentary()

        compose.onNode(hasText("Commentary 2")).assertIsDisplayed()
        compose.onNode(hasText("Commentary 3")).assertIsDisplayed()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.onNode(hasText("German stereo, DTS")).assertIsDisplayed()
        // When the list scrolls to the last commentary, Commentary 2 stops flush at the top of the Audio list
        // (matching Off under Subtitles) instead of leaving Commentary 1's second line under the Audio heading.
        val offRow = compose.onNode(hasContentDescription("Off")).fetchSemanticsNode().boundsInRoot
        val firstRow = compose.onNode(
            hasContentDescription("Commentary by director Ana Whitlock and writer Tomas Reyes English stereo, Dolby Digital"),
        ).fetchSemanticsNode().boundsInRoot
        val secondRow = compose.onNode(
            hasContentDescription("Commentary 2 English stereo, Dolby Digital"),
        ).fetchSemanticsNode().boundsInRoot
        val secondCommentary = compose.onNode(hasText("Commentary 2"), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val audioHeadingBottom = compose.onNode(hasText("Audio") and isHeading(), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.bottom
        assertTrue(
            "expected Commentary 1 row ($firstRow) to stop above Commentary 2 ($secondRow) with no line under Audio ($audioHeadingBottom)",
            firstRow.bottom <= secondRow.top && secondCommentary.top >= audioHeadingBottom,
        )
        assertEquals(offRow.top, secondRow.top, 1f)
        compose.saveDeviceShot("tv-Player-Audio-Commentary-Unnamed.png")
    }

    private fun openAudioPanelOnFirstCommentary() {
        compose.openAsTheAccount()
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription("English 7.1, Dolby TrueHD Atmos")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
    }
}
