package dev.octave.tv

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.contract.DeviceStatementSubtitles
import dev.octave.playback.Clock
import dev.octave.player.SubtitleTrack
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_FORCED
import dev.octave.tv.QuietCoastSubtitles.JAPANESE_PICTURES
import dev.octave.tv.QuietCoastSubtitles.offered
import dev.octave.tv.QuietCoastSubtitles.refusal
import dev.octave.tv.QuietCoastSubtitles.streamWithSound
import dev.octave.tv.QuietCoastSubtitles.track
import dev.octave.tv.SignsFilm.BOTH_SOUNDS_IN_THE_FILE
import dev.octave.tv.SignsFilm.WITH_FRENCH_SIGNS
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Before
import org.junit.Rule

// A film with signs from a jellyscale on this computer, watched with the remote. The Player library stands behind its
// interface; the server converts the film to a stream unless a test says otherwise.
abstract class SignsViewing {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    internal val app get() = ApplicationProvider.getApplicationContext<ServerPlaybackApp>()
    internal val jellyscale get() = app.jellyscale
    internal val players = mutableListOf<FakePlayer>()
    internal val player get() = players.last()
    internal val now = AtomicLong(1_000_000)
    private val madeBefore = Players.make
    private val clockBefore = ServerPlaying.clock
    private val deviceBefore = ServerPlaying.device
    internal var fileSubtitles = emptyList<SubtitleTrack>()
    internal var drawsPictures = false
    internal val viewer = SubtitleViewer(compose, players, now)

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
        jellyscale.namesSubtitles = { asked ->
            if (!asked.showSigns) null else if (asked.audioTrackId == QuietCoastSubtitles.FRENCH_SOUND) SignsFilm.FRENCH_FORCED else ENGLISH_FORCED
        }
        jellyscale.subtitleWishes = { asked ->
            if (asked.showSigns && asked.subtitleTrackId == null) """{"signs":"shown"}""" else null
        }
        jellyscale.subtitles = { asked, folder ->
            val named = asked.subtitleTrackId ?: jellyscale.namesSubtitles?.invoke(asked)
            SignsFilm.onAStream(named, folder)
        }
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

    internal fun playAFile() {
        fileSubtitles = SignsFilm.FILE_SUBTITLES
        jellyscale.delivery = "file"
        jellyscale.sound = { BOTH_SOUNDS_IN_THE_FILE }
        jellyscale.subtitles = { _, _ -> SignsFilm.IN_THE_FILE }
    }

    // An account that plays one stream at a time.
    internal fun oneStreamAtATime() {
        var refused = 0
        jellyscale.play = {
            val others = jellyscale.plays.size - refused - jellyscale.ends.size > 1
            if (others) refused++
            refusal(409, "account-stream-limit").takeIf { others }
        }
    }

    internal fun waitForText() = compose.waitUntil(TIMEOUT) { player.showsText }.also { compose.waitForIdle() }

    internal fun waitForFileTrack(id: String) = compose.waitUntil(TIMEOUT) {
        player.state.subtitleTracks.singleOrNull { it.selected }?.id == id
    }

    internal fun saysItCouldNotLoad() =
        compose.onAllNodes(hasText("Couldn’t load", substring = true)).fetchSemanticsNodes().isNotEmpty()

    internal fun endThePlayback() {
        val before = jellyscale.plays.size
        jellyscale.report = { answer(410, PLAYBACK_ENDED) }
        viewer.moveOn(10_000)
        compose.waitUntil(TIMEOUT) { jellyscale.plays.size > before }
        jellyscale.report = null
    }

    // Signs as timed pictures on the stream, with the Japanese pictures beside them.
    internal fun pictureSignsOnTheStream() {
        drawsPictures = true
        jellyscale.title = WITH_FRENCH_SIGNS.replace(
            track(ENGLISH_FORCED, "eng", forced = true),
            track(ENGLISH_FORCED, "eng", "hdmv_pgs_subtitle", text = false, forced = true),
        )
        jellyscale.placeMs = 4_000
        jellyscale.subtitles = { _, folder -> "[${offered(ENGLISH_FORCED, folder)},${offered(JAPANESE_PICTURES, folder)}]" }
    }
}
