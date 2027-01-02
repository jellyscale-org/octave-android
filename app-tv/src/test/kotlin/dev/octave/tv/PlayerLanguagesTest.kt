package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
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
import dev.octave.tv.accounts.MAYA
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import mockwebserver3.MockResponse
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

private const val HUNG_MS = 30_000L

// The player's own rows: Off, the file's three English tracks, then French.
private const val FRENCH_AMONG_THE_PLAYERS = 4

// The file's two sounds as the Player library lists them, English selected; and the same with one it can't read.
private val FILE_SOUNDS = listOf(audio("0", "en", selected = true, fileId = "0"), audio("1", "fr", fileId = "1"))
private val ONE_LEFT_OUT = FILE_SOUNDS.take(1)

// The profile's languages in the player: what a film plays with, what its Subtitles and audio checks, and what the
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
        jellyscale.keep(subtitles = "eng")
        viewer.playTheFilm()

        assertEquals("eng", jellyscale.plays.single().subtitleLanguage)
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
        compose.waitUntil(TIMEOUT) { player.showsText }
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
        jellyscale.keep(subtitles = "eng")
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
        jellyscale.keep(subtitles = "eng")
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
        jellyscale.keep(audio = "fra", subtitles = "eng")
        viewer.playTheFilm()

        waitForTheNamedSubtitles()
        assertEquals("fra", jellyscale.plays.single().audioLanguage)
        assertEquals(listOf("1"), player.audioChoices)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertEquals(listOf(SubtitleChoice.Track("s0")), player.subtitleChoices)
        viewer.openSubtitles()
        assertEquals(listOf("English"), viewer.checked())
        assertEquals(listOf("French, AAC"), checkedAudio())
    }

    // The title's tracks come after the player has opened: the subtitles the answer named are switched to as they
    // arrive, with nothing pressed.
    @Test
    fun theProfilesSubtitlesShowWhereTheTitlesTracksComeAfterThePlayerOpens() {
        val tracksCome = playBeforeTheTitlesTracksCome()
        assertTrue(player.subtitleChoices.isEmpty())

        tracksCome.countDown()
        waitForTheNamedSubtitles()
        assertEquals(listOf(SubtitleChoice.Track("s0")), player.subtitleChoices)
    }

    // Subtitles and audio opened before the title's tracks come can show no more than Off. As they come, focus goes to
    // the subtitles in use, with nothing picked.
    @Test
    fun focusGoesToTheSubtitlesInUseAsTheTitlesTracksCome() {
        jellyscale.keep(subtitles = "eng")
        val tracksCome = playWithTheTitlesTracksHeldBack()
        compose.waitUntil(TIMEOUT) { player.showsText }
        openOnOff()

        tracksCome.countDown()
        viewer.waitForTracks()
        compose.waitForIdle()
        assertEquals("English", compose.focusedName())
        assertEquals(listOf("English"), viewer.checked())
        assertTrue(player.subtitleChoices.isEmpty())
    }

    // Subtitles inside the file are switched to only then, so focus goes to the ones about to show.
    @Test
    fun focusGoesToTheFilesSubtitlesSwitchedToAsTheTitlesTracksCome() {
        val tracksCome = playBeforeTheTitlesTracksCome()
        openOnOff()

        tracksCome.countDown()
        viewer.waitForTracks()
        compose.waitForIdle()
        assertEquals("English", compose.focusedName())
        assertEquals(listOf("English"), viewer.checked())
        assertEquals(listOf(SubtitleChoice.Track("s0")), player.subtitleChoices)
    }

    // A viewer who has moved is where they want to be, even back on the row it opened on.
    @Test
    fun focusStaysWhereTheViewerMovedItAsTheTitlesTracksCome() {
        val tracksCome = playBeforeTheTitlesTracksCome()
        openOnOff()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_UP)
        assertEquals("Off", compose.focusedName())

        tracksCome.countDown()
        viewer.waitForTracks()
        compose.waitForIdle()
        assertEquals("Off", compose.focusedName())
        assertEquals(listOf("English"), viewer.checked())
    }

    // Until the title's tracks come, the column lists the player's own: what the viewer chooses there stays.
    @Test
    fun subtitlesChosenBeforeTheTitlesTracksComeStay() {
        val tracksCome = playBeforeTheTitlesTracksCome()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        repeat(FRENCH_AMONG_THE_PLAYERS) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("French", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)

        tracksCome.countDown()
        viewer.waitForTracks()
        compose.waitForIdle()
        assertEquals(listOf(SubtitleChoice.Track("s3")), player.subtitleChoices)
        assertEquals(listOf("French"), viewer.checked())
    }

    // A sound chosen there stays too, over the profile's language, and is the one checked and asked for from then on.
    @Test
    fun aSoundChosenBeforeTheTitlesTracksComeStays() {
        val tracksCome = playBeforeTheTitlesTracksCome(audio = "fra")
        openTheSounds()
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("0"), player.audioChoices)

        tracksCome.countDown()
        viewer.waitForTracks()
        compose.waitForIdle()
        assertEquals(listOf("0"), player.audioChoices)
        assertEquals(listOf("English, AAC"), checkedAudio())

        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        assertEquals(ENGLISH_SOUND, jellyscale.plays.last().audioTrackId)
    }

    // Put away before the title's tracks come and brought back, a new player switches to the sound chosen.
    @Test
    fun aSoundChosenBeforeTheTitlesTracksComeIsKeptWhenOctaveIsPutAway() {
        val tracksCome = playBeforeTheTitlesTracksCome()
        openTheSounds()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals(listOf("1"), player.audioChoices)

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        tracksCome.countDown()

        compose.waitUntil(TIMEOUT) { player.audioChoices.isNotEmpty() }
        assertEquals(listOf("1"), player.audioChoices)
    }

    // One that couldn't play, before Octave was put away, isn't tried again by the new player.
    @Test
    fun aSoundThatFailedBeforeOctaveWasPutAwayIsNotTriedAgain() {
        val tracksCome = playBeforeTheTitlesTracksCome()
        openTheSounds()
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.runOnUiThread { player.soundFailed(backTo = "0") }

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        tracksCome.countDown()

        waitForTheNamedSubtitles()
        assertFalse("1" in player.audioChoices)
    }

    // With nothing chosen, the profile's language applies as the title's tracks come.
    @Test
    fun theProfilesSoundPlaysWhereTheTitlesTracksComeAfterThePlayerOpens() {
        val tracksCome = playBeforeTheTitlesTracksCome(audio = "fra")
        openTheSounds()

        tracksCome.countDown()
        compose.waitUntil(TIMEOUT) { player.audioChoices.isNotEmpty() }
        assertEquals(listOf("1"), player.audioChoices)
        assertEquals(listOf("French, AAC"), checkedAudio())
    }

    // A later playback the server names no subtitles for doesn't switch to the ones of the playback before it.
    @Test
    fun aPlaybackWithoutThoseSubtitlesStartsWithSubtitlesOff() {
        playedAsAFile()
        jellyscale.keep(subtitles = "eng")
        viewer.playTheFilm()
        waitForTheNamedSubtitles()
        assertEquals(listOf(SubtitleChoice.Track("s0")), player.subtitleChoices)

        jellyscale.namesSubtitles = null
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertTrue(player.subtitleChoices.isEmpty())
    }

    // The player leaves out a sound it can't read, so the TV can't switch to the French one: it isn't said to play.
    @Test
    fun audioTheTvCantSwitchToIsNotSaidToPlay() {
        playedAsAFile()
        fileSounds = ONE_LEFT_OUT
        jellyscale.keep(audio = "fra")
        viewer.playTheFilm()
        viewer.openSubtitles()

        assertTrue(player.audioChoices.isEmpty())
        assertEquals(emptyList<String>(), checkedAudio())
    }

    // Languages that never come hold the film for a moment only: it plays as the server chooses.
    @Test
    fun languagesThatNeverComeStillLetTheFilmPlay() {
        jellyscale.keep(audio = "fra", subtitles = "eng")
        jellyscale.languagesAnswer = { late(answer(200, NO_LANGUAGES_SET), HUNG_MS) }
        viewer.playTheFilm()

        val play = jellyscale.plays.single()
        assertNull(play.audioLanguage)
        assertNull(play.subtitleLanguage)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
    }

    // Slow languages and a slow title hold the film for one wait between them. What the film speaks isn't known by then,
    // so its subtitles show.
    @Test
    fun slowLanguagesAndASlowTitleShareOneWait() {
        jellyscale.keep(subtitles = "eng", subtitleMode = "when-needed")
        jellyscale.namesAudio = { ENGLISH_SOUND }
        val kept = jellyscale.languages.getValue(MAYA)
        jellyscale.languagesAnswer = { late(answer(200, kept), 1_000) }
        openTheFilm()
        jellyscale.titleAnswer = { late(answer(200, jellyscale.title!!), 6_000) }
        compose.press(KEYCODE_DPAD_CENTER)
        // The wait itself takes three seconds of the usual timeout.
        compose.waitUntil(2 * TIMEOUT) { players.isNotEmpty() && player.media != null }

        assertEquals("eng", jellyscale.plays.last().subtitleLanguage)
        assertEquals("when-needed", jellyscale.plays.last().subtitleMode)
        assertEquals(true, jellyscale.plays.last().showSigns)
    }

    // The next film's Play waits behind this one's calls, so leaving ends the wait for languages.
    @Test
    fun leavingWhileLanguagesAreOnTheirWayHoldsUpNothing() {
        jellyscale.languagesAnswer = { late(answer(200, NO_LANGUAGES_SET), HUNG_MS) }
        openTheFilm()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.languageAsks.isNotEmpty() }
        compose.press(KEYCODE_BACK)

        val free = CountDownLatch(1)
        ServerPlaying.reports.execute { free.countDown() }
        assertTrue(free.await(1, TimeUnit.SECONDS))
        assertTrue(jellyscale.plays.isEmpty())
    }

    // The film plays from its file, its subtitles named, with the title's tracks held back until the latch opens.
    private fun playBeforeTheTitlesTracksCome(audio: String? = null): CountDownLatch {
        playedAsAFile()
        jellyscale.keep(audio = audio, subtitles = "eng")
        return playWithTheTitlesTracksHeldBack()
    }

    private fun playWithTheTitlesTracksHeldBack(): CountDownLatch {
        val tracksCome = CountDownLatch(1)
        openTheFilm()
        jellyscale.titleAnswer = {
            tracksCome.await(TIMEOUT, TimeUnit.MILLISECONDS)
            null
        }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        return tracksCome
    }

    // Subtitles and audio opens on Off, as no subtitles are known to show yet.
    private fun openOnOff() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Off", compose.focusedName())
    }

    // Subtitles and audio opens on Subtitles; Right reaches the sound in use.
    private fun openTheSounds() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.press(KEYCODE_DPAD_RIGHT)
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("English"))
    }

    private fun openTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
    }

    // They are switched to once the title's tracks come, which are asked for beside Play.
    private fun waitForTheNamedSubtitles() = compose.waitUntil(TIMEOUT) { player.subtitleChoices.isNotEmpty() }

    private fun late(answer: MockResponse, afterMs: Long): MockResponse =
        answer.newBuilder().headersDelay(afterMs, TimeUnit.MILLISECONDS).build()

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

    private companion object {
        // French among the rows of Subtitles.
        const val FRENCH_ROW_INDEX = 4
    }
}
