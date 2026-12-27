package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementSubtitles
import dev.octave.playback.Clock
import dev.octave.player.SubtitleChoice
import dev.octave.player.SubtitleTrack
import dev.octave.tv.QuietCoastSubtitles.AS_PICTURES
import dev.octave.tv.QuietCoastSubtitles.ENGLISH
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_DEAF
import dev.octave.tv.QuietCoastSubtitles.FRENCH
import dev.octave.tv.QuietCoastSubtitles.FRENCH_SOUND
import dev.octave.tv.QuietCoastSubtitles.JAPANESE_PICTURES
import dev.octave.tv.QuietCoastSubtitles.NOT_LOADED
import dev.octave.tv.QuietCoastSubtitles.TITLE
import dev.octave.tv.QuietCoastSubtitles.UNAVAILABLE
import dev.octave.tv.QuietCoastSubtitles.inFile
import dev.octave.tv.QuietCoastSubtitles.notYet
import dev.octave.tv.QuietCoastSubtitles.offered
import dev.octave.tv.QuietCoastSubtitles.refusal
import dev.octave.tv.QuietCoastSubtitles.streamWithSound
import dev.octave.tv.QuietCoastSubtitles.track
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val ENGLISH_ROW = 1
private const val ENGLISH_DEAF_ROW = 2
private const val FRENCH_ROW = 4
private const val JAPANESE_ROW = 5

// What the viewer chooses in Subtitles while another sound is still on its way from a slow server: it is the last
// choice, so the playback that sound brings keeps it. French and Japanese are both pictures beside the stream here,
// and English is text, sent once it is asked for.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SlowSwitchSubtitlesTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    private val jellyscale get() = app.jellyscale
    private val players = mutableListOf<FakePlayer>()
    private val player get() = players.last()
    private val now = AtomicLong(1_000_000)
    private val madeBefore = Players.make
    private val deviceBefore = ServerPlaying.device
    private val clockBefore = ServerPlaying.clock
    private val viewer = SubtitleViewer(compose, players, now)
    private val play = CountDownLatch(1)

    @Volatile private var japaneseLeftOut = false
    @Volatile private var englishNotSent = false
    private var fileSubtitles = emptyList<SubtitleTrack>()

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = emptyList(), subtitles = fileSubtitles).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = {
            DeviceStatement(
                delivery = listOf("file", "hls"),
                subtitles = DeviceStatementSubtitles(listOf("bitmap-cues-png"), listOf("webvtt")),
            )
        }
        jellyscale.takesSubtitlePick = true
        jellyscale.takesAudioPick = true
        jellyscale.title = TITLE.replace(track(FRENCH, "fre"), track(FRENCH, "fre", "hdmv_pgs_subtitle", text = false))
        assertNotEquals(TITLE, jellyscale.title)
        jellyscale.delivery = "hls"
        // Where the pictures have a line to show.
        jellyscale.placeMs = 4_000
        jellyscale.sound = { streamWithSound(it) }
        // The French sound's version can be made to leave the Japanese pictures out.
        jellyscale.subtitles = { sent, folder ->
            val french = offered(FRENCH, folder)
            val japanese = offered(JAPANESE_PICTURES, folder).takeUnless { japaneseLeftOut && sent.audioTrackId == FRENCH_SOUND }
            // As the server does, the list names every track the version has, sent or not.
            val englishAsked = sent.subtitleTrackId == ENGLISH && !englishNotSent
            val english = if (englishAsked) text(ENGLISH, folder) else notYet(ENGLISH)
            listOfNotNull(french, japanese, english).joinToString(",", "[", "]")
        }
        app.signInToServer()
        compose.openAsTheAccount()
    }

    private fun watch() {
        viewer.playTheFilm()
        viewer.openSubtitles()
    }

    private fun text(id: String, folder: String) =
        """{"delivery":"webvtt","fileOrder":null,"link":"${folder}subtitles/selected.vtt","reason":null,"trackId":"$id"}"""

    // The film sent as its file, English inside it and Japanese as pictures beside it.
    private fun englishInTheFile() {
        jellyscale.delivery = "file"
        jellyscale.sound = null
        jellyscale.subtitles = { _, folder -> "[${inFile(ENGLISH, 0)},${offered(JAPANESE_PICTURES, folder)}]" }
        fileSubtitles = listOf(subtitleTrack("s0", "en", fileId = "2"))
    }

    @After
    fun restore() {
        play.countDown()
        Players.make = madeBefore
        ServerPlaying.device = deviceBefore
        ServerPlaying.clock = clockBefore
        app.server.close()
    }

    private fun chooseFrenchSoundSlowly() {
        jellyscale.playWaitsFor = play
        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
    }

    // Back to the Subtitles column while the Play still waits, and a row of it chosen.
    private fun chooseMeanwhile(row: Int) {
        compose.press(KEYCODE_DPAD_LEFT)
        viewer.chooseRow(row)
    }

    private fun theNewSoundPlays() {
        play.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        viewer.sent()
        // The first Play and the one for the sound: nothing chosen meanwhile asks for another.
        assertEquals(2, jellyscale.plays.size)
        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
    }

    private fun showsPicturesOf(name: String) {
        compose.waitUntil(TIMEOUT) { player.subtitlePictures?.cues?.isNotEmpty() == true }
        compose.waitForIdle()
        assertEquals(SubtitleChoice.Pictures, player.media?.subtitles)
        assertEquals(listOf("$name $AS_PICTURES"), viewer.checked())
    }

    @Test
    fun picturesChosenWhileASoundSwitchWaitsShowWithTheNewSound() {
        watch()
        chooseFrenchSoundSlowly()
        chooseMeanwhile(JAPANESE_ROW)

        theNewSoundPlays()

        showsPicturesOf("Japanese")
    }

    @Test
    fun otherPicturesChosenWhileASoundSwitchWaitsReplaceTheOnesItWasAskedWith() {
        watch()
        viewer.chooseRow(JAPANESE_ROW)
        chooseFrenchSoundSlowly()
        chooseMeanwhile(FRENCH_ROW)

        theNewSoundPlays()

        assertEquals(JAPANESE_PICTURES, jellyscale.plays.last().subtitleTrackId)
        showsPicturesOf("French")
    }

    @Test
    fun offChosenWhileASoundSwitchWaitsStaysOffWithTheNewSound() {
        watch()
        viewer.chooseRow(JAPANESE_ROW)
        chooseFrenchSoundSlowly()
        chooseMeanwhile(0)

        theNewSoundPlays()

        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertEquals(listOf("Off"), viewer.checked())
    }

    @Test
    fun picturesTheNewSoundDoesNotBringAreSaidNotToHaveLoaded() {
        watch()
        japaneseLeftOut = true
        chooseFrenchSoundSlowly()
        chooseMeanwhile(JAPANESE_ROW)

        theNewSoundPlays()

        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        compose.onNode(hasContentDescription("Japanese $NOT_LOADED", substring = true)).assertExists()
        assertEquals(listOf(null, null), jellyscale.plays.map { it.subtitleTrackId })
    }

    @Test
    fun aTrackInTheFileChosenWhileASoundSwitchWaitsShowsWithTheNewSound() {
        englishInTheFile()
        watch()
        viewer.chooseRow(JAPANESE_ROW)
        chooseFrenchSoundSlowly()
        chooseMeanwhile(ENGLISH_ROW)

        theNewSoundPlays()

        assertEquals(SubtitleChoice.Track("s0"), player.subtitleChoices.lastOrNull())
        assertEquals(listOf("English"), viewer.checked())
    }

    // The French sound comes converted, so English is no longer in the file and is sent as text once asked for. The one
    // for the deaf and hard of hearing is beside the film either way, and is text once asked for.
    private fun englishInTheFileUntilTheSoundIsConverted() {
        englishInTheFile()
        jellyscale.sound = { PlayedSound(if (it.audioTrackId == FRENCH_SOUND) "hls" else "file", "[]") }
        jellyscale.subtitles = { sent, folder ->
            val english = when {
                sent.audioTrackId != FRENCH_SOUND -> inFile(ENGLISH, 0)
                sent.subtitleTrackId == ENGLISH -> text(ENGLISH, folder)
                else -> notYet(ENGLISH)
            }
            val asksDeaf = sent.subtitleTrackId == ENGLISH_DEAF
            val deaf = if (asksDeaf) text(ENGLISH_DEAF, folder) else notYet(ENGLISH_DEAF)
            "[$english,$deaf,${offered(JAPANESE_PICTURES, folder)}]"
        }
    }

    private fun showsEnglishTextWithTheNewSound() {
        play.countDown()
        compose.waitUntil(TIMEOUT) { players.size > 1 && player.media?.subtitles == SubtitleChoice.Text }
        compose.waitForIdle()

        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertEquals(listOf("English"), viewer.checked())
    }

    @Test
    fun aTrackInTheFileChosenWhileTheSoundIsBeingConvertedIsAskedForAgain() {
        englishInTheFileUntilTheSoundIsConverted()
        watch()
        viewer.chooseRow(JAPANESE_ROW)
        chooseFrenchSoundSlowly()
        chooseMeanwhile(ENGLISH_ROW)

        showsEnglishTextWithTheNewSound()
    }

    @Test
    fun theFirstTrackChosenWhileTheSoundIsBeingConvertedIsAskedForAgain() {
        englishInTheFileUntilTheSoundIsConverted()
        watch()
        chooseFrenchSoundSlowly()
        chooseMeanwhile(ENGLISH_ROW)

        showsEnglishTextWithTheNewSound()
    }

    @Test
    fun aTrackLeftInTheFileIsAskedForOnlyOnceTheAppComesBack() {
        englishInTheFileUntilTheSoundIsConverted()
        watch()
        chooseFrenchSoundSlowly()
        chooseMeanwhile(ENGLISH_ROW)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)

        play.countDown()
        // The playback before is ended once the new one is taken.
        compose.waitUntil(TIMEOUT) { jellyscale.ends.isNotEmpty() }
        compose.waitForIdle()
        viewer.sent()
        assertEquals(2, jellyscale.plays.size)

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)

        compose.waitUntil(TIMEOUT) { jellyscale.plays.size > 2 && player.media?.subtitles == SubtitleChoice.Text }
        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
    }

    @Test
    fun aFilmEndedWhileASoundSwitchWaitsAndOctaveIsAwayIsAskedForOnceTheViewerIsBack() {
        englishInTheFileUntilTheSoundIsConverted()
        watch()
        chooseFrenchSoundSlowly()
        chooseMeanwhile(ENGLISH_ROW)
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        jellyscale.report = { refusal(410, "playback-ended", "play-again") }
        val reported = jellyscale.reports.size
        compose.waitUntil(TIMEOUT) {
            now.addAndGet(10_000)
            jellyscale.reports.size > reported
        }
        jellyscale.report = null

        play.countDown()
        compose.waitUntil(TIMEOUT) { jellyscale.ends.isNotEmpty() }
        compose.waitForIdle()
        viewer.sent()
        assertEquals(2, jellyscale.plays.size)

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(TIMEOUT) { player.media?.subtitles == SubtitleChoice.Text }
        compose.waitForIdle()
        viewer.sent()

        assertEquals(3, jellyscale.plays.size)
        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
    }

    @Test
    fun comingBackWhileThatTrackIsStillAskedForAsksNoSecondTime() {
        englishInTheFileUntilTheSoundIsConverted()
        watch()
        chooseFrenchSoundSlowly()
        chooseMeanwhile(ENGLISH_ROW)
        val again = CountDownLatch(1)
        jellyscale.playWaitsFor = again
        play.countDown()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size > 2 }

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        again.countDown()
        compose.waitUntil(TIMEOUT) { player.media?.subtitles == SubtitleChoice.Text }
        compose.waitForIdle()
        viewer.sent()

        assertEquals(3, jellyscale.plays.size)
    }

    @Test
    fun textChosenAfterTheSoundBeatsTheTrackThatWasShowingFromTheFile() {
        englishInTheFileUntilTheSoundIsConverted()
        jellyscale.leavesSubtitlesOut = { it.subtitleTrackId == ENGLISH }
        watch()
        viewer.chooseRow(ENGLISH_ROW)
        chooseFrenchSoundSlowly()
        chooseMeanwhile(ENGLISH_DEAF_ROW)

        play.countDown()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size > 2 && player.media?.subtitles == SubtitleChoice.Text }
        compose.waitForIdle()
        viewer.sent()
        compose.waitForIdle()

        assertEquals(listOf(null, ENGLISH, ENGLISH_DEAF), jellyscale.plays.map { it.subtitleTrackId })
        assertEquals(listOf("English, for deaf and hard of hearing"), viewer.checked())
    }

    @Test
    fun aTrackInTheFileChosenWhileTheNewSoundsTextLoadsShowsWithThatSound() {
        englishInTheFileUntilTheSoundIsConverted()
        watch()
        viewer.chooseRow(ENGLISH_DEAF_ROW)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media?.subtitles == SubtitleChoice.Text }
        compose.waitForIdle()
        val words = CountDownLatch(1)
        jellyscale.subtitleTextWaitsFor = words
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { jellyscale.subtitleTexts.size == 2 }

        chooseMeanwhile(ENGLISH_ROW)
        words.countDown()

        compose.waitUntil(TIMEOUT) { jellyscale.plays.size > 3 && player.media?.subtitles == SubtitleChoice.Text }
        compose.waitForIdle()
        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertEquals(listOf("English"), viewer.checked())
    }

    @Test
    fun textStillOnItsWayWhenAnotherSoundIsChosenShowsWithThatSound() {
        watch()
        jellyscale.playWaitsFor = play
        viewer.chooseRow(ENGLISH_ROW)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        viewer.chooseFrenchSound()

        play.countDown()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size > 2 && player.media?.subtitles == SubtitleChoice.Text }
        compose.waitForIdle()

        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertEquals(listOf("English"), viewer.checked())
    }

    @Test
    fun textThatDoesNotLoadStillLetsTheSoundChosenMeanwhilePlay() {
        watch()
        jellyscale.playWaitsFor = play
        // The text loads for the playback asked for it alone, and fails for the sound's.
        jellyscale.subtitleText = {
            if (jellyscale.subtitleTexts.size == 1) {
                answer(200, "WEBVTT\n\n00:00.000 --> 00:01.000\nHello\n")
            } else {
                refusal(500, "failed")
            }
        }
        viewer.chooseRow(ENGLISH_ROW)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 2 }
        viewer.chooseFrenchSound()

        play.countDown()
        // The playback asked for the text alone is ended, then the one playing as the sound's takes over.
        compose.waitUntil(TIMEOUT) { jellyscale.ends.size == 2 }
        compose.waitForIdle()

        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertEquals(listOf("Off"), viewer.checked())
    }

    @Test
    fun textChosenWhileASoundSwitchWaitsShowsWithTheNewSound() {
        watch()
        viewer.chooseRow(JAPANESE_ROW)
        chooseFrenchSoundSlowly()
        chooseMeanwhile(ENGLISH_ROW)

        play.countDown()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 && player.media?.subtitles == SubtitleChoice.Text }
        compose.waitForIdle()

        assertEquals(FRENCH_SOUND, jellyscale.plays.last().audioTrackId)
        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertEquals(listOf("English"), viewer.checked())
    }

    @Test
    fun textTheServerThenDoesNotSendIsSaidNotToBeAvailable() {
        englishNotSent = true
        watch()
        viewer.chooseRow(JAPANESE_ROW)
        chooseFrenchSoundSlowly()
        chooseMeanwhile(ENGLISH_ROW)

        play.countDown()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 && player.media != null && players.size == 2 }
        compose.waitForIdle()
        viewer.sent()
        compose.waitForIdle()

        assertEquals(listOf("Off"), viewer.checked())
        compose.onNode(hasContentDescription("English $UNAVAILABLE", substring = true)).assertExists()
    }
}
