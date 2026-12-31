package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.playback.Clock
import dev.octave.player.SubtitleChoice
import dev.octave.player.SubtitleTrack
import dev.octave.tv.QuietCoastSubtitles.ENGLISH
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_DEAF
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_FORCED
import dev.octave.tv.QuietCoastSubtitles.FILE_SUBTITLES
import dev.octave.tv.QuietCoastSubtitles.FRENCH
import dev.octave.tv.QuietCoastSubtitles.IN_THE_FILE
import dev.octave.tv.QuietCoastSubtitles.JAPANESE_PICTURES
import dev.octave.tv.QuietCoastSubtitles.NOT_LOADED
import dev.octave.tv.QuietCoastSubtitles.ROWS
import dev.octave.tv.QuietCoastSubtitles.SPANISH_BESIDE
import dev.octave.tv.QuietCoastSubtitles.TITLE
import dev.octave.tv.QuietCoastSubtitles.UNAVAILABLE
import dev.octave.tv.QuietCoastSubtitles.cannotShow
import dev.octave.tv.QuietCoastSubtitles.cues
import dev.octave.tv.QuietCoastSubtitles.inFile
import dev.octave.tv.QuietCoastSubtitles.notYet
import dev.octave.tv.QuietCoastSubtitles.refusal
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// Choosing subtitles for one play, from the player's Subtitles and audio, on a server whose Play takes an exact
// subtitle track. The Player library stands behind its interface; the server converts the film to a stream unless a
// test says otherwise.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class ServerSubtitlesTest {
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
    private val viewer = SubtitleViewer(compose, players, now)

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = emptyList(), subtitles = fileSubtitles).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        jellyscale.title = TITLE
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

    // Off, then every track by its language and purpose. On a stream, pictures can't show and stay listed, focusable,
    // and disabled; a text file beside the film can be chosen.
    @Test
    fun everyTrackIsListedAndOnesThatCantBeChosenSayWhy() {
        viewer.playTheFilm()
        viewer.openSubtitles()

        assertEquals("Off", compose.focusedName())
        assertEquals(listOf("Off"), viewer.checked())
        ROWS.drop(1).forEach { row ->
            compose.press(KEYCODE_DPAD_DOWN)
            assertEquals(row, compose.focusedName())
        }
        val japanese = compose.onAllNodes(hasContentDescription(ROWS[5])).fetchSemanticsNodes().single()
        assertTrue(ROWS[5], japanese.config.contains(SemanticsProperties.Disabled))
        val spanish = compose.onAllNodes(hasContentDescription(ROWS[6])).fetchSemanticsNodes().single()
        assertFalse(ROWS[6], spanish.config.contains(SemanticsProperties.Disabled))
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        viewer.sent()
        assertEquals(1, jellyscale.plays.size)
    }

    // A track marked both forced and hearing-impaired shows both purposes, ordered after forced alone.
    @Test
    fun aForcedAndDeafTrackShowsBothPurposesAfterForced() {
        val both = QuietCoastSubtitles.track("sub.en-both", "eng", forced = true, hearingImpaired = true)
        jellyscale.title = TITLE.replace(
            QuietCoastSubtitles.track(ENGLISH_FORCED, "eng", forced = true),
            "${QuietCoastSubtitles.track(ENGLISH_FORCED, "eng", forced = true)},$both",
        )
        viewer.playTheFilm()
        viewer.openSubtitles()

        val expected = listOf(
            "Off",
            "English",
            "English · Deaf & hard of hearing",
            "English · Signs & foreign",
            "English · Signs & foreign, deaf & hard of hearing",
            "French",
            "Japanese ${QuietCoastSubtitles.CANNOT_SHOW}",
            "Spanish",
        )
        expected.forEachIndexed { index, row ->
            if (index > 0) compose.press(KEYCODE_DPAD_DOWN)
            assertEquals(row, compose.focusedName())
            if (index == 4) compose.saveDeviceShot("tv-Player-Subs.png")
        }
    }

    // A text subtitle file beside the film can be picked in the player, loads as WebVTT, and shows checked.
    @Test
    fun aTextFileBesideTheFilmCanBePickedAndShowsItsText() {
        jellyscale.subtitles = { named, folder ->
            if (named.subtitleTrackId == SPANISH_BESIDE) {
                """[{"delivery":"webvtt","fileOrder":null,"link":"${folder}subtitles/selected.vtt","reason":null,"trackId":"$SPANISH_BESIDE"}]"""
            } else {
                "[]"
            }
        }
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(6)

        compose.waitUntil(TIMEOUT) { players.size == 2 }
        assertEquals(SPANISH_BESIDE, jellyscale.plays.last().subtitleTrackId)
        compose.waitUntil(TIMEOUT) { player.showsText }
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
        assertEquals("Spanish", compose.focusedName())
        assertEquals(listOf("Spanish"), viewer.checked())
    }

    // A picture subtitle file beside the film stays unpickable with "Not available yet".
    @Test
    fun aPictureFileBesideTheFilmStaysUnpickable() {
        jellyscale.title = QuietCoastSubtitles.TITLE.replace(
            QuietCoastSubtitles.track(SPANISH_BESIDE, "spa", beside = true),
            QuietCoastSubtitles.track(SPANISH_BESIDE, "spa", "hdmv_pgs_subtitle", text = false, beside = true),
        )
        viewer.playTheFilm()
        viewer.openSubtitles()
        repeat(6) { compose.press(KEYCODE_DPAD_DOWN) }

        assertEquals("Spanish ${QuietCoastSubtitles.NOT_YET}", compose.focusedName())
        val node = compose.onAllNodes(hasContentDescription("Spanish ${QuietCoastSubtitles.NOT_YET}")).fetchSemanticsNodes().single()
        assertTrue(node.config.contains(SemanticsProperties.Disabled))
        compose.press(KEYCODE_DPAD_CENTER)
        viewer.sent()
        assertEquals(1, jellyscale.plays.size)
    }

    // A sidecar text file whose WebVTT fails to load keeps the film playing with subtitles off and says it couldn't load.
    @Test
    fun aTextFileBesideTheFilmThatFailsToLoadKeepsPlaying() {
        jellyscale.subtitles = { named, folder ->
            if (named.subtitleTrackId == SPANISH_BESIDE) {
                """[{"delivery":"webvtt","fileOrder":null,"link":"${folder}subtitles/selected.vtt","reason":null,"trackId":"$SPANISH_BESIDE"}]"""
            } else {
                "[]"
            }
        }
        jellyscale.subtitleText = { answer(404, """{"action":"reload","reason":"track-not-found","service":"jellyscale"}""") }
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(6)

        compose.waitUntil(TIMEOUT) { viewer.letPass(500); compose.focusedName() == "Spanish $NOT_LOADED" }
        assertEquals(listOf("Off"), viewer.checked())
        assertTrue(player.state.playWhenReady)
    }

    // More rows than the panel holds: the list scrolls so the focused row, its note and its ring stay whole inside the
    // safe area, down past the rows that can't be chosen and back up to Off.
    @Test
    fun theFocusedRowStaysWholeInsideTheSafeAreaAsThePanelScrolls() {
        viewer.playTheFilm()
        viewer.openSubtitles()

        ROWS.drop(1).forEach { row ->
            compose.press(KEYCODE_DPAD_DOWN)
            assertEquals(row, compose.focusedName())
            compose.assertFocusedInsideTheSafeArea(row)
            compose.assertRingAroundControl()
        }
        ROWS.reversed().drop(1).forEach { row ->
            compose.press(KEYCODE_DPAD_UP)
            assertEquals(row, compose.focusedName())
            compose.assertFocusedInsideTheSafeArea(row)
            compose.assertRingAroundControl()
        }
    }

    // A track asks for a new Play from where the film is; its WebVTT loads with no credential, and the new player
    // starts with it at the same place. The panel stays open on the track, now checked, with the subtitles above it.
    @Test
    fun aTrackPlaysInANewPlaybackWithItsTextFromTheSamePlace() {
        viewer.playTheFilm()
        player.position = 600_000
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        val pick = jellyscale.plays.last()
        assertEquals(ENGLISH, pick.subtitleTrackId)
        assertEquals(600_000L, pick.json.getLong("startMs"))
        compose.waitUntil(TIMEOUT) { jellyscale.subtitleTexts.isNotEmpty() }
        val text = jellyscale.subtitleTexts.single()
        assertEquals(jellyscale.folderPath(2) + "subtitles/selected.vtt", text.path)
        assertNull(text.authorization)
        compose.waitUntil(TIMEOUT) { player.showsText }
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
        assertEquals(600_000L, player.media?.startPositionMs)
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(1)}", jellyscale.ends.single().path)
        assertEquals("English", compose.focusedName())
        assertEquals(listOf("English"), viewer.checked())
        assertEquals(players.first().subtitlesCovered, player.subtitlesCovered)
        assertTrue(player.subtitlesCovered > 0f)
    }

    // Off asks for no Play and keeps the playback; when the server later ends it, the next Play asks for no subtitles.
    @Test
    fun offKeepsThePlaybackAndNoLaterPlayAsksForSubtitles() {
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        viewer.chooseRow(0)
        viewer.sent()
        assertEquals(SubtitleChoice.Off, player.subtitleChoices.last())
        assertEquals(2, jellyscale.plays.size)
        assertEquals(2, players.size)
        assertEquals(listOf("Off"), viewer.checked())

        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 }
        assertNull(jellyscale.plays.last().subtitleTrackId)
    }

    // Whatever the reason the server refuses the pick, the film plays on with subtitles off, the check on Off and the
    // row saying so. Choosing the row again asks again.
    @Test
    fun everyRefusalKeepsTheFilmPlayingWithOffChecked() {
        val refusals = listOf(
            refusal(422, "track-unavailable", "choose-another"),
            refusal(429, "too-busy"),
            refusal(503, "unavailable"),
            refusal(500, "failed"),
            refusal(500, "some-reason-from-later", "some-action-from-later"),
        )
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        refusals.forEachIndexed { index, refused ->
            jellyscale.play = { asked -> refused.takeIf { asked.subtitleTrackId != null } }
            viewer.chooseRow(4)
            compose.waitUntil(TIMEOUT) { jellyscale.plays.size == 3 + index }
            viewer.sent()
            compose.waitForIdle()

            assertEquals("French $UNAVAILABLE", compose.focusedName())
            assertEquals(listOf("Off"), viewer.checked())
            assertEquals(SubtitleChoice.Off, player.subtitleChoices.last())
            assertEquals(2, players.size)
            assertFalse(player.released)
        }
        assertEquals(1, jellyscale.ends.size)
    }

    // The new playback's WebVTT doesn't load: the film plays on with subtitles off and the row says so. Choosing it
    // again reads it again, from the same playback.
    @Test
    fun aTextThatDoesntLoadLeavesSubtitlesOffAndCanBeTriedAgain() {
        jellyscale.subtitleText = { refusal(500, "failed") }
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { viewer.letPass(500); compose.focusedName() == "English $NOT_LOADED" }
        viewer.sent()

        assertEquals(listOf("Off"), viewer.checked())
        assertEquals(2, players.size)
        assertEquals("$PLAYBACKS/${jellyscale.playbackId(1)}", jellyscale.ends.single().path)
        val plays = jellyscale.plays.size

        jellyscale.subtitleText = null
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { viewer.letPass(500); player.showsText }
        assertEquals(plays, jellyscale.plays.size)
        assertEquals(listOf("English"), viewer.checked())
    }

    // A file that starts like WebVTT but holds no subtitle the player can show is a text that didn't load.
    @Test
    fun aTextThatIsntWebVttIsOneThatDidntLoad() {
        jellyscale.subtitleText = { answer(200, "WEBVTT\n\n<html><body>Service unavailable</body></html>\n") }
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { viewer.letPass(500); compose.focusedName() == "English $NOT_LOADED" }

        assertEquals(listOf("Off"), viewer.checked())
        assertFalse(player.showsText)
    }

    // Android rebuilding the app keeps the choice with the player: the track is asked for again and shows; Off stays off.
    @Test
    fun theChoiceStaysWithThePlayerWhenAndroidRebuildsTheApp() {
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }

        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()
        assertEquals(ENGLISH, jellyscale.plays.last().subtitleTrackId)
        assertEquals(SubtitleChoice.Text, player.media?.subtitles)
        compose.waitUntil(TIMEOUT) { player.showsText }

        // Back paused on the band's Play: Right reaches Subtitles and audio.
        compose.press(KEYCODE_DPAD_RIGHT)
        assertEquals("Subtitles and audio", compose.focusedName())
        compose.press(KEYCODE_DPAD_CENTER)
        viewer.waitForTracks()
        assertEquals(listOf("English"), viewer.checked())
        viewer.chooseRow(0)
        viewer.sent()
        compose.activityRule.scenario.recreate()
        compose.waitUntil(TIMEOUT) { players.size == 4 && player.media != null }
        compose.waitForIdle()
        assertNull(jellyscale.plays.last().subtitleTrackId)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
    }

    // The choice is for this play only: the title page's next Play asks for none, and the player picks.
    @Test
    fun aFreshPlayStartsWithNoPick() {
        viewer.playTheFilm()
        viewer.openSubtitles()
        viewer.chooseRow(1)
        compose.waitUntil(TIMEOUT) { players.size == 2 }
        compose.waitForIdle()

        // Back closes the panel, hides the band and leaves.
        repeat(3) { compose.press(KEYCODE_BACK) }
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.size == 3 && player.media != null }
        compose.waitForIdle()

        assertNull(jellyscale.plays.last().subtitleTrackId)
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
    }

    // Played as a file, a track in it switches at once in the player, with no new Play; pictures show from a file.
    @Test
    fun aTrackInTheFilePlayingSwitchesThereWithNoNewPlay() {
        jellyscale.delivery = "file"
        jellyscale.subtitles = { _, _ -> IN_THE_FILE }
        fileSubtitles = FILE_SUBTITLES
        viewer.playTheFilm()
        viewer.openSubtitles()

        repeat(5) { compose.press(KEYCODE_DPAD_DOWN) }
        assertEquals("Japanese", compose.focusedName())
        compose.press(KEYCODE_DPAD_UP)
        compose.press(KEYCODE_DPAD_CENTER)
        viewer.sent()

        assertEquals(SubtitleChoice.Track("s3"), player.subtitleChoices.last())
        assertEquals(1, jellyscale.plays.size)
        assertEquals(listOf("French"), viewer.checked())
    }

    // A server that gave a picture track as timed cues, to an app that never asked, leaves the rows as they were on a
    // stream: the picture still can't be chosen, and nothing new appears.
    @Test
    fun aPictureTrackGivenAsCuesIsListedAsBefore() {
        jellyscale.subtitles = { _, _ ->
            listOf(cues(ENGLISH), cues(JAPANESE_PICTURES), notYet(SPANISH_BESIDE)).joinToString(",", prefix = "[", postfix = "]")
        }
        viewer.playTheFilm()
        viewer.openSubtitles()

        ROWS.drop(1).forEach { row ->
            compose.press(KEYCODE_DPAD_DOWN)
            assertEquals(row, compose.focusedName())
        }
        val japanese = compose.onAllNodes(hasContentDescription(ROWS[5])).fetchSemanticsNodes().single()
        assertTrue(japanese.config.contains(SemanticsProperties.Disabled))
        assertEquals(1, jellyscale.plays.size)
    }

    // A file's order counts every subtitle track in it, so one delivered another way leaves a gap. A player that lists
    // them all has the server's track at that very place, and one that leaves out the one delivered another way has the
    // others in the same order.
    @Test
    fun aGapInTheFilesOrderStillSwitchesToTheRightTrack() {
        playTheFileWithAGap(FILE_SUBTITLES)
        chooseFrenchText()
        assertEquals(SubtitleChoice.Track("s3"), player.subtitleChoices.last())
        assertEquals(1, jellyscale.plays.size)
        assertEquals(listOf("French"), viewer.checked())
    }

    @Test
    fun aGapThePlayerLeavesOutTooStillSwitchesToTheRightTrack() {
        playTheFileWithAGap(FILE_SUBTITLES.filterNot { it.id == "s1" })
        chooseFrenchText()
        assertEquals(SubtitleChoice.Track("s3"), player.subtitleChoices.last())
        assertEquals(1, jellyscale.plays.size)
        assertEquals(listOf("French"), viewer.checked())
    }

    // With any other count the TV can't tell which of the player's tracks is the server's, and asks for a new Play
    // instead of switching to a track that might be the wrong one.
    @Test
    fun aListThatMatchesNeitherWayNeverSwitchesToAGuessedTrack() {
        playTheFileWithAGap(FILE_SUBTITLES.take(3))
        chooseFrenchText()
        assertTrue(player.subtitleChoices.none { it is SubtitleChoice.Track })
        assertEquals(FRENCH, jellyscale.plays.last().subtitleTrackId)
    }

    // The server delivers English another way and can't deliver French, whose place in the file it still gives. The
    // player lists English and leaves out French: as many as have a place, but not the same ones.
    @Test
    fun aTrackWithAPlaceThatThePlayerLeavesOutNeverShiftsTheOthers() {
        playTheFileWithout(ENGLISH, FRENCH, FILE_SUBTITLES.filterNot { it.id == "s3" })
        chooseEnglishForTheDeaf()
        assertTrue(player.subtitleChoices.none { it is SubtitleChoice.Track })
        assertEquals(ENGLISH_DEAF, jellyscale.plays.last().subtitleTrackId)
    }

    @Test
    fun aPlayerThatListsOnlyTheTracksInTheFileSwitchesToTheRightOne() {
        playTheFileWithout(ENGLISH, FRENCH, FILE_SUBTITLES.filterNot { it.id == "s0" || it.id == "s3" })
        chooseEnglishForTheDeaf()
        assertEquals(SubtitleChoice.Track("s1"), player.subtitleChoices.last())
        assertEquals(1, jellyscale.plays.size)
        assertEquals(listOf("English · Deaf & hard of hearing"), viewer.checked())
    }

    private fun chooseEnglishForTheDeaf() {
        viewer.chooseRow(2)
        viewer.sent()
    }

    // The film as a file whose second subtitle track is delivered another way; the player lists `listed`.
    private fun playTheFileWithAGap(listed: List<SubtitleTrack>) = playTheFile(
        listOf(inFile(ENGLISH, 0), cues(ENGLISH_DEAF), inFile(ENGLISH_FORCED, 2), inFile(FRENCH, 3), inFile(JAPANESE_PICTURES, 4)),
        listed,
    )

    // The film as a file whose track `beside` is delivered another way, and whose track `unavailable` isn't at all.
    private fun playTheFileWithout(beside: String, unavailable: String, listed: List<SubtitleTrack>) {
        val inOrder = listOf(ENGLISH, ENGLISH_DEAF, ENGLISH_FORCED, FRENCH, JAPANESE_PICTURES)
        val delivered = inOrder.mapIndexed { order, id ->
            when (id) {
                beside -> cues(id)
                unavailable -> cannotShow(id, order)
                else -> inFile(id, order)
            }
        }
        playTheFile(delivered, listed)
    }

    private fun playTheFile(subtitles: List<String>, listed: List<SubtitleTrack>) {
        jellyscale.delivery = "file"
        jellyscale.subtitles = { _, _ -> subtitles.joinToString(",", prefix = "[", postfix = "]") }
        fileSubtitles = listed
        viewer.playTheFilm()
        viewer.openSubtitles()
    }

    private fun chooseFrenchText() {
        viewer.chooseRow(4)
        viewer.sent()
    }
}
