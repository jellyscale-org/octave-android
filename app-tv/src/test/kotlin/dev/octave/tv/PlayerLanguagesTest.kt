package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.player.AudioTrack
import dev.octave.player.SubtitleChoice
import dev.octave.player.SubtitleTrack
import dev.octave.tv.QuietCoastSubtitles.ENGLISH
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_SOUND
import dev.octave.tv.QuietCoastSubtitles.FILE_SUBTITLES
import dev.octave.tv.QuietCoastSubtitles.FRENCH
import dev.octave.tv.QuietCoastSubtitles.FRENCH_SOUND
import dev.octave.tv.QuietCoastSubtitles.IN_THE_FILE
import dev.octave.tv.QuietCoastSubtitles.TITLE
import dev.octave.tv.QuietCoastSubtitles.inFile
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.TimeUnit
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
private const val HUNG_SECONDS = 30L

// The file's two sounds as the Player library lists them, English selected; and the same with one it can't read.
private val FILE_SOUNDS = listOf(audio("0", "en", selected = true, fileId = "0"), audio("1", "fr", fileId = "1"))
private val ONE_LEFT_OUT = FILE_SOUNDS.take(1)

// The profile's languages in the player: what a film plays with, what its Subtitles and audio shows, and what the
// viewer's own choice changes. The server honors a language as jellyscale does, naming the track it chose.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class PlayerLanguagesTest {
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
    private var fileSubtitles = emptyList<SubtitleTrack>()
    private var fileSounds = emptyList<AudioTrack>()
    private val viewer = SubtitleViewer(compose, players, now)

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = fileSounds, subtitles = fileSubtitles).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        jellyscale.takesSubtitlePick = true
        jellyscale.takesAudioPick = true
        jellyscale.title = TITLE.replace("\"fre\"", "\"fra\"")
        jellyscale.delivery = "hls"
        jellyscale.namesAudio = { asked -> FRENCH_SOUND.takeIf { asked.audioLanguage == "fra" } }
        jellyscale.namesSubtitles = { asked -> mapOf("eng" to ENGLISH, "fra" to FRENCH)[asked.subtitleLanguage] }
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

    // The film starts with its subtitles in the profile's language, checked in the column. They are no pick: the app
    // rebuilt by Android asks for the language again.
    @Test
    fun theFilmStartsWithSubtitlesInTheProfilesLanguage() {
        keep(subtitles = "eng")
        viewer.playTheFilm()

        assertEquals("eng", jellyscale.plays.single().subtitleLanguage)
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
        assertEquals(ONE_CUE, player.media?.subtitleText?.text)
        viewer.openSubtitles()
        assertEquals("English", compose.focusedName())
        assertEquals(listOf("English"), viewer.checked())

        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        val again = jellyscale.plays.last()
        assertNull(again.subtitleTrackId)
        assertEquals("eng", again.subtitleLanguage)
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
    }

    // Off is the viewer's own choice: nothing brings the profile's language back in this play.
    @Test
    fun offStaysOffWhenAndroidRebuildsTheApp() {
        keep(subtitles = "eng")
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(0)
        viewer.sent()
        assertEquals(SubtitleChoice.Off, player.subtitleChoices.last())

        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        assertNull(jellyscale.plays.last().subtitleLanguage)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
    }

    // The viewer's own pick wins over the profile's language, and is what a rebuilt app asks for.
    @Test
    fun aPickWinsOverTheProfilesLanguage() {
        keep(subtitles = "eng")
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(FRENCH_ROW_INDEX)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()
        assertEquals(listOf("French"), viewer.checked())

        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        assertEquals(FRENCH, jellyscale.plays.last().subtitleTrackId)
        assertNull(jellyscale.plays.last().subtitleLanguage)
    }

    // Tracks inside the file are the player's to switch to: it starts with no subtitles, then shows the ones named.
    @Test
    fun aFilePlaysTheTracksInTheProfilesLanguages() {
        playedAsAFile()
        keep(audio = "fra", subtitles = "eng")
        viewer.playTheFilm()

        assertEquals("fra", jellyscale.plays.single().audioLanguage)
        assertEquals(listOf("1"), player.audioChoices)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertEquals(listOf(SubtitleChoice.Track("s0")), player.subtitleChoices)
        viewer.openSubtitles()
        assertEquals(listOf("English"), viewer.checked())
        assertEquals(listOf("French, AAC"), checkedAudio())
    }

    // A later playback the server names no subtitles for doesn't switch to the ones of the playback before it.
    @Test
    fun aPlaybackWithoutThoseSubtitlesLeavesThePlayerToChoose() {
        playedAsAFile()
        keep(subtitles = "eng")
        viewer.playTheFilm()
        assertEquals(listOf(SubtitleChoice.Track("s0")), player.subtitleChoices)

        jellyscale.namesSubtitles = null
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        assertEquals(SubtitleChoice.Automatic, player.media?.subtitles)
        assertTrue(player.subtitleChoices.isEmpty())
    }

    // The player leaves out a sound it can't read, so the TV can't switch to the French one: it isn't said to play.
    @Test
    fun audioTheTvCantSwitchToIsNotSaidToPlay() {
        playedAsAFile()
        fileSounds = ONE_LEFT_OUT
        keep(audio = "fra")
        viewer.playTheFilm()
        viewer.openSubtitles()

        assertTrue(player.audioChoices.isEmpty())
        assertEquals(emptyList<String>(), checkedAudio())
    }

    // Languages that never come hold the film for a moment only: it plays as the server chooses.
    @Test
    fun languagesThatNeverComeStillLetTheFilmPlay() {
        keep(audio = "fra", subtitles = "eng")
        jellyscale.languagesAnswer = { answer(200, NO_LANGUAGES_SET).newBuilder().headersDelay(HUNG_SECONDS, TimeUnit.SECONDS).build() }
        viewer.playTheFilm()

        val play = jellyscale.plays.single()
        assertNull(play.audioLanguage)
        assertNull(play.subtitleLanguage)
        assertEquals(SubtitleChoice.Automatic, player.media?.subtitles)
    }

    // Languages the film has nothing in: a quiet line under each heading says so, announced as a status, and the
    // remote moves through the rows as before. A pick of the viewer's leaves the lines where they are.
    @Test
    fun aLanguageTheFilmDoesntHaveIsSaidUnderItsHeading() {
        keep(audio = "deu", subtitles = "jpn")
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
        keep(audio = "deu")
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
        jellyscale.namesAudio = null
        jellyscale.namesSubtitles = null
        keep(audio = "fra", subtitles = "eng")
        viewer.playTheFilm()
        viewer.openSubtitles()

        assertEquals("fra", jellyscale.plays.single().audioLanguage)
        assertFalse(shows("this film."))
        assertFalse(shows("this TV can show."))
    }

    // The profile keeps these: an audio language, and one its subtitles always show in.
    private fun keep(audio: String? = null, subtitles: String? = null) {
        val audioPart = audio?.let { """"audioMode":"preferred","preferredAudioLanguage":"$it"""" } ?: """"audioMode":"original""""
        val subtitlePart =
            subtitles?.let { """"subtitleMode":"always","preferredSubtitleLanguage":"$it"""" } ?: """"subtitleMode":"off""""
        jellyscale.languages["Bearer credential-1"] = "{$audioPart,$subtitlePart}"
    }

    private fun playedAsAFile() {
        jellyscale.sound = { PlayedSound("file", "[${inFile(ENGLISH_SOUND, 0)},${inFile(FRENCH_SOUND, 1)}]") }
        jellyscale.subtitles = { _, _ -> IN_THE_FILE }
        fileSounds = FILE_SOUNDS
        fileSubtitles = FILE_SUBTITLES
    }

    // The rows checked in the Audio column, right of its heading's left edge.
    private fun checkedAudio(): List<String> {
        val audioLeft = compose.onNode(hasText("Audio")).fetchSemanticsNode().boundsInRoot.left
        return compose.onAllNodes(isSelected()).fetchSemanticsNodes()
            .filter { it.boundsInRoot.right >= audioLeft }
            .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
    }

    private fun announced(words: String): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite).and(hasText(words))

    private fun shows(words: String): Boolean =
        compose.onAllNodes(hasText(words, substring = true)).fetchSemanticsNodes().isNotEmpty()

    private companion object {
        // French among the rows of Subtitles.
        const val FRENCH_ROW_INDEX = 4
    }
}
