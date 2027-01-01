package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.tv.QuietCoastSubtitles.ENGLISH
import dev.octave.tv.QuietCoastSubtitles.FRENCH
import dev.octave.tv.QuietCoastSubtitles.FRENCH_SOUND
import dev.octave.tv.QuietCoastSubtitles.TITLE
import dev.octave.tv.QuietCoastSubtitles.track
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val NO_GERMAN_AUDIO = "No German audio for this film."
private const val NO_JAPANESE_SUBTITLES = "No Japanese subtitles this TV can show."
private const val NO_FRENCH_AUDIO = "No French audio for this film."
private const val NO_FRENCH_SUBTITLES = "No French subtitles this TV can show."

// What Subtitles and audio says of the profile's languages the film or episode has nothing in. The server chooses no
// track by a language here; each film differs from The Quiet Coast in the tracks a test names.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class PlayerUnmetLanguagesTest {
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
    private val viewer = SubtitleViewer(compose, players, now)

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer().also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        jellyscale.title = TITLE.replace("\"fre\"", "\"fra\"")
        jellyscale.delivery = "hls"
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        app.server.close()
    }

    // Languages the film has nothing in: a quiet line under each heading says so, announced as a status, and the
    // remote moves through the rows as before. A pick of the viewer's leaves the lines where they are.
    @Test
    fun aLanguageTheFilmDoesntHaveIsSaidUnderItsHeading() {
        jellyscale.keep(audio = "deu", subtitles = "jpn")
        viewer.playTheFilm()
        assertFalse(shows(NO_GERMAN_AUDIO))
        viewer.openSubtitles()

        compose.onNode(announced(NO_GERMAN_AUDIO)).assertExists()
        compose.onNode(announced(NO_JAPANESE_SUBTITLES)).assertExists()
        assertEquals("Off", compose.focusedName())
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("English, AAC", compose.focusedName())
        compose.press(KEYCODE_DPAD_DOWN)
        assertEquals("French, AAC", compose.focusedName())
        compose.assertFocusedInsideTheSafeArea("French, AAC")
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("English, AAC", compose.focusedName())

        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertTrue(shows(NO_GERMAN_AUDIO))
        assertTrue(shows(NO_JAPANESE_SUBTITLES))
    }

    @Test
    fun anEpisodeIsNotCalledAFilm() {
        jellyscale.keep(audio = "deu")
        jellyscale.title = null
        compose.openShows()
        compose.waitForCard("The Harbour")
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { shows("No German audio") }

        compose.onNode(announced("No German audio for this episode.")).assertExists()
    }

    // Languages the film has tracks in say nothing, even where the server chose others.
    @Test
    fun aLanguageTheFilmHasSaysNothing() {
        jellyscale.keep(audio = "fra", subtitles = "eng")
        viewer.playTheFilm()
        viewer.openSubtitles()

        assertEquals("fra", jellyscale.plays.single().audioLanguage)
        assertFalse(shows("this film."))
        assertFalse(shows("this TV can show."))
    }

    // People talking over the film is not the film in French.
    @Test
    fun aCommentaryIsNotAudioInTheProfilesLanguage() {
        jellyscale.title = frenchSoundMarked("commentary")
        jellyscale.keep(audio = "fra")
        viewer.playTheFilm()
        viewer.openSubtitles()

        compose.onNode(announced(NO_FRENCH_AUDIO)).assertExists()
    }

    // The server chooses neither of these by a language, but the viewer can, in the same list: the film has them.
    @Test
    fun describedAudioAndMachineReadSubtitlesCountAsTheProfilesLanguage() {
        val french = track(FRENCH, "fra")
        val machineRead = french.dropLast(1) + ""","derived":true,"derivedFrom":"sub.fr-pictures"}"""
        jellyscale.title = frenchSoundMarked("audioDescription").replace(french, machineRead)
        jellyscale.keep(audio = "fra", subtitles = "fra")
        viewer.playTheFilm()
        viewer.openSubtitles()

        assertFalse(shows(NO_FRENCH_AUDIO))
        assertFalse(shows(NO_FRENCH_SUBTITLES))
    }

    // With audio in the subtitles' own language none are wanted any more, so none are missing.
    @Test
    fun subtitlesNoLongerNeededAreNotSaidToBeMissing() {
        withoutFrenchSubtitles()
        jellyscale.keep(subtitles = "fra", subtitleMode = "when-needed")
        jellyscale.subtitleWishes = { asked ->
            if (asked.audioTrackId == FRENCH_SOUND) """{"language":"not-needed"}""" else """{"language":"no-track"}"""
        }
        viewer.playTheFilm()
        viewer.openSubtitles()
        compose.onNode(announced(NO_FRENCH_SUBTITLES)).assertExists()

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
        assertEquals("fra", jellyscale.plays.last().subtitleLanguage)
        assertEquals("when-needed", jellyscale.plays.last().subtitleMode)
        assertFalse(shows(NO_FRENCH_SUBTITLES))
    }

    // A text subtitle file beside the film counts as subtitles in that language.
    @Test
    fun aTextSubtitleFileBesideTheFilmCountsAsTheProfilesLanguage() {
        val french = track(FRENCH, "fra")
        jellyscale.title = jellyscale.title!!.replace(french, french.replace("\"beside\":false", "\"beside\":true"))
        jellyscale.keep(subtitles = "fra")
        viewer.playTheFilm()
        viewer.openSubtitles()

        assertFalse(shows(NO_FRENCH_SUBTITLES))
    }

    // Picking other subtitles doesn't give the film French ones: the line that says why stays.
    @Test
    fun pickingOtherSubtitlesKeepsTheLine() {
        withoutFrenchSubtitles()
        jellyscale.keep(subtitles = "fra", subtitleMode = "when-needed")
        jellyscale.subtitleWishes = { """{"language":"no-track"}""" }
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(ENGLISH_ROW_INDEX)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertNull(jellyscale.plays.last().subtitleLanguage)
        assertTrue(shows(NO_FRENCH_SUBTITLES))
    }

    private fun frenchSoundMarked(mark: String): String {
        val sound = track(FRENCH_SOUND, "fra", "aac", kind = "audio")
        return jellyscale.title!!.replace(sound, sound.replace("\"$mark\":false", "\"$mark\":true"))
    }

    private fun withoutFrenchSubtitles() {
        jellyscale.title = jellyscale.title!!.replace(track(FRENCH, "fra"), track(FRENCH, "ita"))
    }

    private fun announced(words: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite).and(hasText(words))

    private fun shows(words: String): Boolean =
        compose.onAllNodes(hasText(words, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private companion object {
        // English among the rows of Subtitles.
        const val ENGLISH_ROW_INDEX = 1
    }
}
