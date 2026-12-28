package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementSubtitles
import dev.octave.playback.Clock
import dev.octave.playback.PictureLimit
import dev.octave.player.SubtitleChoice
import dev.octave.player.SubtitleTrack
import dev.octave.tv.QuietCoastSubtitles.ENGLISH
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_FORCED
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_SOUND
import dev.octave.tv.QuietCoastSubtitles.FRENCH_SOUND
import dev.octave.tv.QuietCoastSubtitles.NOT_LOADED
import dev.octave.tv.QuietCoastSubtitles.SPANISH_BESIDE
import dev.octave.tv.QuietCoastSubtitles.UNAVAILABLE
import dev.octave.tv.QuietCoastSubtitles.notYet
import dev.octave.tv.QuietCoastSubtitles.offered
import dev.octave.tv.QuietCoastSubtitles.refusal
import dev.octave.tv.QuietCoastSubtitles.streamWithSound
import dev.octave.tv.QuietCoastSubtitles.track
import dev.octave.tv.SignsFilm.BOTH_SOUNDS_IN_THE_FILE
import dev.octave.tv.SignsFilm.ENGLISH_SIGNS
import dev.octave.tv.SignsFilm.FRENCH_FORCED
import dev.octave.tv.SignsFilm.FRENCH_SIGNS
import dev.octave.tv.SignsFilm.WITH_FRENCH_SIGNS
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.settings.KeptSettings
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val NO_GERMAN_SUBTITLES = "No German subtitles this TV can show."
private const val SECOND_SIGNS = "sub.en-forced-second"

// Signs and foreign words show by themselves in the language of the sound playing, however the server sends the film.
// The Player library stands behind its interface; the server converts the film to a stream unless a test says
// otherwise.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SignsSubtitlesTest {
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
    private var drawsPictures = false
    private val viewer = SubtitleViewer(compose, players, now)

    @Before
    fun open() {
        Players.make = { _, _ ->
            val audio = if (fileSubtitles.isEmpty()) emptyList() else SignsFilm.FILE_AUDIO
            FakePlayer(audio = audio, subtitles = fileSubtitles).also { players += it }
        }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = {
            val pictures = DeviceStatementSubtitles(listOf("bitmap-cues-png"), listOf("webvtt"))
            DeviceStatement(delivery = listOf("file", "hls"), subtitles = pictures.takeIf { drawsPictures })
        }
        jellyscale.title = WITH_FRENCH_SIGNS
        jellyscale.delivery = "hls"
        jellyscale.sound = ::streamWithSound
        jellyscale.subtitles = { asked, folder -> SignsFilm.onAStream(asked.subtitleTrackId, folder) }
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

    private fun playAFile() {
        fileSubtitles = SignsFilm.FILE_SUBTITLES
        jellyscale.delivery = "file"
        jellyscale.sound = { BOTH_SOUNDS_IN_THE_FILE }
        jellyscale.subtitles = { _, _ -> SignsFilm.IN_THE_FILE }
    }

    // An account that plays one stream at a time.
    private fun oneStreamAtATime() {
        var refused = 0
        jellyscale.play = {
            val others = jellyscale.plays.size - refused - jellyscale.ends.size > 1
            if (others) refused++
            refusal(409, "account-stream-limit").takeIf { others }
        }
    }

    // The server names English where a Play asks for subtitles in that language, and sends the text a Play picks or
    // the one it names.
    private fun namesEnglishWhereAskedFor() {
        val named = { asked: Sent -> ENGLISH.takeIf { asked.subtitleLanguage == "eng" } }
        jellyscale.namesSubtitles = named
        jellyscale.subtitles = { asked, folder -> SignsFilm.onAStream(asked.subtitleTrackId ?: named(asked), folder) }
    }

    private fun text(id: String, folder: String) =
        """{"delivery":"webvtt","fileOrder":null,"link":"${folder}subtitles/selected.vtt","reason":null,"trackId":"$id"}"""

    private fun waitForText() = compose.waitUntil(TIMEOUT) { player.showsText }.also { compose.waitForIdle() }

    private fun waitForFileTrack(id: String) = compose.waitUntil(TIMEOUT) {
        player.state.subtitleTracks.singleOrNull { it.selected }?.id == id
    }

    // A player brought back shows its band with focus on Play: Back puts it away first.
    private fun openSubtitlesOverTheBand() {
        compose.press(KEYCODE_BACK)
        viewer.openSubtitles()
    }

    private fun chooseOff() {
        repeat(8) { if (compose.focusedName() != "Off") compose.press(KEYCODE_DPAD_UP) }
        compose.press(KEYCODE_DPAD_CENTER)
    }

    private fun saysItCouldNotLoad() =
        compose.onAllNodes(hasText("Couldn’t load", substring = true)).fetchSemanticsNodes().isNotEmpty()

    private fun endThePlayback() {
        val before = jellyscale.plays.size
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size > before }
        jellyscale.report = null
    }

    @Test
    fun signsShowByThemselvesOnAStreamWhoseAccountPlaysOneStream() {
        oneStreamAtATime()

        viewer.playTheFilm()
        waitForText()

        assertEquals(1, players.size)
        assertEquals(listOf(null, ENGLISH_FORCED), jellyscale.plays.map { it.subtitleTrackId })
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(1)}", jellyscale.ends.single().path)
        assertEquals(jellyscale.folderPath(2) + "subtitles/selected.vtt", jellyscale.subtitleTexts.single().path)
        viewer.openSubtitles()
        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
        assertEquals(false, saysItCouldNotLoad())
    }

    @Test
    fun signsInAFileShowWithNoSecondPlay() {
        playAFile()

        viewer.playTheFilm()
        waitForFileTrack("s2")

        viewer.openSubtitles()
        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
        assertEquals(1, jellyscale.plays.size)
        assertNull(jellyscale.plays.single().subtitleTrackId)
    }

    @Test
    fun pictureSignsShowOnAStreamWithNoSecondPlay() {
        drawsPictures = true
        jellyscale.title = WITH_FRENCH_SIGNS.replace(
            track(ENGLISH_FORCED, "eng", forced = true),
            track(ENGLISH_FORCED, "eng", "hdmv_pgs_subtitle", text = false, forced = true),
        )
        jellyscale.placeMs = 4_000
        jellyscale.subtitles = { _, folder -> "[${offered(ENGLISH_FORCED, folder)}]" }

        viewer.playTheFilm()
        compose.waitUntil(TIMEOUT) { player.subtitlePictures?.cues?.isNotEmpty() == true }
        compose.waitForIdle()

        viewer.openSubtitles()
        assertEquals(listOf("$ENGLISH_SIGNS ${QuietCoastSubtitles.AS_PICTURES}"), viewer.checked())
        assertEquals(1, jellyscale.plays.size)

        endThePlayback()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.subtitlePictures?.cues?.isNotEmpty() == true }
        compose.waitForIdle()

        assertEquals(SubtitleChoice.Pictures, player.media?.subtitles)
        assertEquals(2, jellyscale.plays.size)
    }

    @Test
    fun offHidesSignsForTheRestOfThePlay() {
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()

        chooseOff()
        viewer.sent()
        assertEquals(SubtitleChoice.Off, player.subtitleChoices.last())
        endThePlayback()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        viewer.sent()

        assertNull(jellyscale.plays.last().subtitleTrackId)
        assertEquals(3, jellyscale.plays.size)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertEquals(listOf("Off"), viewer.checked())
    }

    @Test
    fun languagesSetToOffDoNotHideSigns() {
        jellyscale.keep()

        viewer.playTheFilm()
        waitForText()

        viewer.openSubtitles()
        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
    }

    @Test
    fun whenNeededSubtitlesGiveWaySoundBySoundToSigns() {
        jellyscale.keep(subtitles = "eng", subtitleMode = "when-needed")
        namesEnglishWhereAskedFor()

        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()
        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
        assertEquals(listOf(null, ENGLISH_FORCED), jellyscale.plays.map { it.subtitleTrackId })

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        compose.waitForIdle()

        assertEquals(listOf("English"), viewer.checked())
    }

    @Test
    fun theViewersSubtitlesStayWhenTheSoundChanges() {
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        compose.waitForIdle()

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.showsText }
        compose.waitForIdle()

        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertEquals(listOf("English"), viewer.checked())
    }

    @Test
    fun offChosenWhileAnotherSoundIsOnItsWayKeepsItsSignsHidden() {
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()
        val answer = CountDownLatch(1)
        jellyscale.playWaitsFor = answer
        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 }
        compose.press(KEYCODE_DPAD_LEFT)
        chooseOff()

        answer.countDown()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        viewer.sent()

        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertEquals(listOf("Off"), viewer.checked())
    }

    @Test
    fun aRefusedSoundKeepsTheSignsOfTheOnePlaying() {
        jellyscale.play = {
            refusal(422, "track-unavailable", "choose-another").takeIf { _ -> it.audioTrackId == FRENCH_SOUND }
        }
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size > 2 }
        compose.waitForIdle()
        viewer.sent()
        compose.waitForIdle()

        assertEquals(1, players.size)
        assertEquals(true, player.showsText)
        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
    }

    @Test
    fun theSignsAreThoseOfTheVersionThatPlays() {
        val first = WITH_FRENCH_SIGNS.substringAfter(""""versions":[""").substringBefore("""],"widePicture"""")
        val second = first.replace(FIRST_VERSION_ID, SECOND_VERSION_ID).replace(""""$ENGLISH_FORCED"""", """"$SECOND_SIGNS"""")
        jellyscale.title = WITH_FRENCH_SIGNS.replace(first, "$first,$second")
        jellyscale.versionOf = { SECOND_VERSION_ID }
        jellyscale.subtitles = { asked, folder ->
            val signs = if (asked.subtitleTrackId == SECOND_SIGNS) text(SECOND_SIGNS, folder) else notYet(SECOND_SIGNS)
            "[$signs]"
        }

        viewer.playTheFilm()
        waitForText()

        assertEquals(listOf(null, SECOND_SIGNS), jellyscale.plays.map { it.subtitleTrackId })
        assertEquals(SECOND_VERSION_ID, jellyscale.plays.last().json.getString("versionId"))
        viewer.openSubtitles()
        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
    }

    @Test
    fun signsComeUnderAPictureLimit() {
        runBlocking { KeptSettings.of(app).choosePictureLimit(PictureLimit.UpTo1080) }
        viewer.playTheFilm()
        waitForText()

        endThePlayback()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        viewer.sent()

        assertEquals(PictureLimit.UpTo1080.maxBitrate, jellyscale.plays.last().json.getLong("maxBitrate"))
        assertEquals(ENGLISH_FORCED, jellyscale.plays.last().subtitleTrackId)
    }

    @Test
    fun signsComeBackAfterAndroidRebuildsTheAppAndAreStillNotTheViewersPick() {
        viewer.playTheFilm()
        waitForText()

        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        compose.waitForIdle()
        viewer.sent()
        compose.waitForIdle()
        openSubtitlesOverTheBand()
        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.showsText }
        compose.waitForIdle()

        assertEquals(listOf(FRENCH_SIGNS), viewer.checked())
    }

    @Test
    fun offStaysOffAfterAndroidRebuildsTheApp() {
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()
        chooseOff()
        viewer.sent()
        val asked = jellyscale.plays.size

        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.media != null }
        compose.waitForIdle()
        viewer.sent()

        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
        assertEquals(asked + 1, jellyscale.plays.size)
        assertNull(jellyscale.plays.last().subtitleTrackId)
    }

    @Test
    fun signsComeBackWithTheViewerWhereThePlaybackEndedWhileAway() {
        viewer.playTheFilm()
        waitForText()
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        val reported = jellyscale.reports.size
        compose.waitUntil(TIMEOUT) {
            now.addAndGet(10_000)
            jellyscale.reports.size > reported
        }
        jellyscale.report = null

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        compose.waitForIdle()
        viewer.sent()
        compose.waitForIdle()
        openSubtitlesOverTheBand()

        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
        assertEquals(ENGLISH_FORCED, jellyscale.plays.last().subtitleTrackId)
    }

    @Test
    fun theSubtitlesTheLanguagesAskForComeBeforeSigns() {
        jellyscale.keep(subtitles = "eng")
        namesEnglishWhereAskedFor()

        viewer.playTheFilm()
        waitForText()

        viewer.openSubtitles()
        assertEquals(listOf("English"), viewer.checked())
        assertEquals(1, jellyscale.plays.size)
    }

    @Test
    fun signsShowWhenTheSubtitlesTheLanguagesAskForAreNotThere() {
        jellyscale.keep(subtitles = "deu")

        viewer.playTheFilm()
        waitForText()

        viewer.openSubtitles()
        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
        compose.onNode(hasText(NO_GERMAN_SUBTITLES)).assertExists()
    }

    @Test
    fun anotherSoundBringsItsOwnSigns() {
        oneStreamAtATime()
        viewer.playTheFilm()
        waitForText()
        viewer.openSubtitles()

        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        compose.waitForIdle()

        assertEquals(FRENCH_FORCED, jellyscale.plays.last().subtitleTrackId)
        assertEquals(listOf(FRENCH_SIGNS), viewer.checked())
        assertEquals(false, saysItCouldNotLoad())
    }

    @Test
    fun anotherSoundInTheFileBringsItsOwnSigns() {
        playAFile()
        viewer.playTheFilm()
        waitForFileTrack("s2")
        viewer.openSubtitles()

        viewer.chooseFrenchSound()
        waitForFileTrack("s4")
        compose.waitForIdle()

        assertEquals(listOf(FRENCH_SIGNS), viewer.checked())
        assertEquals(1, jellyscale.plays.size)
    }

    @Test
    fun aServerFilmWhoseSoundHasNoLanguageStartsWithSubtitlesOff() {
        playAFile()
        jellyscale.title = WITH_FRENCH_SIGNS.replace(
            SignsFilm.MARKED_ENGLISH_AUDIO,
            SignsFilm.MARKED_ENGLISH_AUDIO.replace(""""language":"eng"""", """"language":null"""),
        )

        viewer.playTheFilm()

        viewer.openSubtitles()
        assertEquals(listOf("Off"), viewer.checked())
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
    }

    @Test
    fun aRefusedSignsTrackLeavesTheFilmPlaying() {
        jellyscale.play = {
            refusal(422, "track-unavailable", "choose-another").takeIf { _ -> it.subtitleTrackId == ENGLISH_FORCED }
        }

        viewer.playTheFilm()
        compose.waitUntil(TIMEOUT) { saysItCouldNotLoad() }

        assertEquals(listOf(null, ENGLISH_FORCED, null), jellyscale.plays.map { it.subtitleTrackId })
        assertEquals(1, players.size)
        viewer.openSubtitles()
        assertEquals(listOf("Off"), viewer.checked())
        compose.onNode(hasText(UNAVAILABLE)).assertExists()
    }

    @Test
    fun signsThatCannotBeReadAreNotTakenForTheViewersOff() {
        jellyscale.subtitleText = { answer(500, "{}") }
        viewer.playTheFilm()
        viewer.letPass(12_000)
        compose.waitUntil(TIMEOUT) { saysItCouldNotLoad() }
        viewer.openSubtitles()
        assertEquals(listOf("Off"), viewer.checked())
        compose.onNode(hasText(NOT_LOADED)).assertExists()

        jellyscale.subtitleText = null
        viewer.chooseFrenchSound()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        compose.waitForIdle()

        assertEquals(listOf(FRENCH_SIGNS), viewer.checked())
    }

    @Test
    fun aTrackTheViewerWouldNotWantPickedForThemIsNotSigns() {
        val signs = track(ENGLISH_FORCED, "eng", forced = true)
        jellyscale.title = WITH_FRENCH_SIGNS.replace(
            signs,
            listOf(
                signs.replace(""""commentary":false""", """"commentary":true"""),
                track("sub.en-copied", "eng", forced = true).replace("{", """{"derivedFrom":"${QuietCoastSubtitles.JAPANESE_PICTURES}","""),
                track("sub.en-beside", "eng", forced = true, beside = true),
                track("sub.en-drawn", "eng", "hdmv_pgs_subtitle", text = false, forced = true),
            ).joinToString(","),
        )

        viewer.playTheFilm()

        viewer.openSubtitles()
        assertEquals(listOf("Off"), viewer.checked())
        assertEquals(1, jellyscale.plays.size)
    }

    @Test
    fun tracksThatComeLateStillShowTheSignsInAFile() {
        playAFile()
        val tracks = CountDownLatch(1)
        compose.openTheLead()
        compose.waitForPagePlay()
        jellyscale.titleAnswer = { null.also { _ -> tracks.await(10, TimeUnit.SECONDS) } }
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        assertEquals(null, player.state.subtitleTracks.singleOrNull { it.selected })

        tracks.countDown()
        waitForFileTrack("s2")

        assertEquals(1, jellyscale.plays.size)
    }

    @Test
    fun theSignsComeBackInOnePlayWhenTheStreamStartsAgain() {
        viewer.playTheFilm()
        waitForText()

        endThePlayback()
        compose.waitUntil(TIMEOUT) { players.size == 2 && player.showsText }
        viewer.sent()

        assertEquals(listOf(null, ENGLISH_FORCED, ENGLISH_FORCED), jellyscale.plays.map { it.subtitleTrackId })
    }
}
