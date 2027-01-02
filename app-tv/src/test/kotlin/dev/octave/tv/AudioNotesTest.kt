package dev.octave.tv

import android.view.KeyEvent.KEYCODE_BACK
import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import dev.octave.contract.DeviceStatement
import dev.octave.player.AudioTrack
import dev.octave.player.SoundFacts
import dev.octave.player.SoundFormat
import dev.octave.player.SoundOutput
import dev.octave.playback.Clock
import dev.octave.tv.player.Players
import dev.octave.tv.player.ServerPlaying
import dev.octave.tv.player.TvSound
import dev.octave.tv.settings.KeptSettings
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.CountDownLatch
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

private const val FILM_ID = "5eb97db7-0e14-4f7e-a883-38f7173f875f"

private const val ENGLISH = "sound.0"
private const val FRENCH = "sound.1"
private const val GERMAN = "sound.2"
private const val SPANISH = "sound.3"
private const val JAPANESE = "sound.4"
private const val KOREAN = "sound.5"
private const val DUTCH = "sound.6"

private const val ORIGINAL = ", original"

// The formats this TV passes to its output as they are: each one's label shows with no note under it.
private val PASSED_THROUGH = TvSound(
    passedThrough = setOf("truehd", "dts", "ac3", "eac3", "aac", "flac"),
    plays = setOf("truehd", "dts", "dts-hd", "ac3", "eac3", "aac", "flac"),
)

// The Quiet Coast's six sounds, each a profile the contract names: English 7.1 Dolby TrueHD with Atmos, the file's own
// main track; French 5.1 DTS; German 5.1 Dolby Digital; Spanish 5.1 Dolby Digital Plus with Atmos; Japanese AAC in a
// profile the design doesn't name; Korean AAC in stereo, whose title says Atmos although its track does not.
private val LABELS_TITLE = title(
    listOf(
        sound(ENGLISH, "eng", 8, "truehd", profile = "Dolby TrueHD + Dolby Atmos", atmos = true, default = true, original = true, name = "English Atmos"),
        sound(FRENCH, "fra", 6, "dts", profile = "DTS"),
        sound(GERMAN, "deu", 6, "ac3", profile = "Dolby Digital"),
        sound(SPANISH, "spa", 6, "eac3", profile = "Dolby Digital Plus + Dolby Atmos", atmos = true),
        sound(JAPANESE, "jpn", 2, "aac", profile = "HE-AAC"),
        sound(KOREAN, "kor", 2, "aac", name = "Atmos"),
    ),
)

// The Quiet Coast's sounds, for the notes before choosing: the Dolby TrueHD above, French DTS, a German 7.1 that
// ffprobe profiles as DTS-HD MA, a Dutch 7.1 profiled as DTS-HD MA with DTS:X, Spanish AAC, and a Japanese 5.1 FLAC.
private val NOTES_TITLE = title(
    listOf(
        sound(ENGLISH, "eng", 8, "truehd", profile = "Dolby TrueHD + Dolby Atmos", atmos = true, default = true, original = true),
        sound(FRENCH, "fra", 6, "dts", profile = "DTS"),
        sound(GERMAN, "deu", 8, "dts", profile = "DTS-HD MA"),
        sound(DUTCH, "nld", 8, "dts", profile = "DTS-HD MA + DTS:X"),
        sound(SPANISH, "spa", 6, "aac", atmos = true),
        sound(JAPANESE, "jpn", 6, "flac"),
    ),
)

// What this TV does with those sounds: it passes DTS and Dolby TrueHD to its output as they are, decodes the Dolby
// formats itself, and plays the rest of what it has a decoder for; it has none for AAC.
private val NOTES_SOUND = TvSound(passedThrough = setOf("dts", "truehd"), plays = setOf("dts", "truehd", "flac"))

private fun sound(
    id: String,
    language: String,
    channels: Int,
    codec: String,
    profile: String? = null,
    atmos: Boolean = false,
    default: Boolean = false,
    original: Boolean? = null,
    name: String? = null,
): String = buildString {
    append("""{"audioDescription":false,""")
    if (atmos) append(""""atmos":true,""")
    append(""""beside":false,"channels":$channels,"codec":"$codec","commentary":false,"default":$default,""")
    append(""""forced":false,"hearingImpaired":false,"id":"$id","image":false,"kind":"audio",""")
    append(""""language":"$language",""")
    if (original != null) append(""""original":$original,""")
    if (profile != null) append(""""profile":"$profile",""")
    append(""""text":false,"title":${if (name == null) "null" else "\"$name\""}}""")
}

private fun title(tracks: List<String>): String = """{"id":"$FILM_ID","kind":"film","label":null,"name":"The Quiet Coast",""" +
    """"poster":null,"ready":true,"versions":[{"chapters":null,"id":"7d2a4f10-5c3e-4b9a-8f61-0e2d3c4b5a69",""" +
    """"lengthMs":5712000,"picture":{"codec":"hevc","hdr":"sdr","height":1080,"width":1920},"state":"ready",""" +
    """"tracks":[${tracks.joinToString(",")}]}],"widePicture":null,"year":1961}"""

private fun inFile(id: String, order: Int) = """{"delivery":"in-file","fileOrder":$order,"reason":null,"trackId":"$id"}"""

private fun inStream(id: String) = """{"delivery":"in-stream","fileOrder":null,"reason":null,"trackId":"$id"}"""

private fun unavailable(id: String) = """{"delivery":"unavailable","fileOrder":null,"reason":"not-yet","trackId":"$id"}"""

// Every sound of the title in the file, in its order.
private fun file(vararg ids: String) =
    PlayedSound("file", ids.mapIndexed { order, id -> inFile(id, order) }.joinToString(",", "[", "]"))

// The playing track as the server converts it: Dolby TrueHD 7.1 to Dolby Digital Plus 5.1.
private val ENGLISH_CONVERTED = PlayedSound(
    "hls",
    (listOf(inStream(ENGLISH)) + listOf(FRENCH, GERMAN, DUTCH, SPANISH, JAPANESE).map(::unavailable))
        .joinToString(",", "[", "]"),
    """{"sent":"converted","codec":"eac3","channels":6,"filmCodec":"truehd","filmChannels":8}""",
)

// The sound as the player reports it: passed to the sound output as it is, or decoded here.
private fun playedThrough() =
    SoundFacts(format = "audio/true-hd", channels = 8, atmos = null, decoder = null, output = SoundOutput.PASSED_THROUGH)

private fun decodedHere() =
    SoundFacts(format = "audio/true-hd", channels = 8, atmos = null, decoder = "ffmpeg", output = SoundOutput.DECODED)

// The Audio column of a server film: each track's label, with the format its profile names and its original mark, and
// the note that says how a track that won't go out as it is plays, before the viewer chooses it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class AudioNotesTest {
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

    // Choices are kept in step with the screen. Set here, before the rule opens Octave and its settings.
    init {
        KeptSettings.storeContext = Dispatchers.Main
    }

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer(audio = playerSound(6)).also { players += it } }
        ServerPlaying.clock = Clock { now.get() }
        ServerPlaying.device = { DeviceStatement(delivery = listOf("file", "hls")) }
        ServerPlaying.tvSound = { PASSED_THROUGH }
        jellyscale.title = LABELS_TITLE
        jellyscale.sound = { file(ENGLISH, FRENCH, GERMAN, SPANISH, JAPANESE, KOREAN) }
        app.signInToServer()
        compose.openAsTheAccount()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        ServerPlaying.clock = clockBefore
        ServerPlaying.device = deviceBefore
        ServerPlaying.tvSound = soundBefore
        KeptSettings.storeContext = storedBefore
        app.server.close()
    }

    // The label reads language, channels, the format its profile names, the Atmos the server reports, and whether it is
    // the title's own main track. A title that says Atmos makes no claim.
    @Test
    fun theLabelsNameTheProfileTheAtmosAndTheOriginal() {
        playTheFilm()
        openAudio()

        assertEquals(
            listOf(
                "English 7.1, Dolby TrueHD Atmos, original",
                "French 5.1, DTS",
                "German 5.1, Dolby Digital",
                "Spanish 5.1, Dolby Digital Plus Atmos",
                "Japanese, AAC",
                "Korean, AAC",
            ),
            audioRows(),
        )
        assertNull(jellyscale.plays.single().audioTrackId)
    }

    // Before choosing, only lost sound is said: the Spanish Atmos track, which the server must convert here, plays
    // without Atmos. A track passed to the output as it is, decoded here without loss, or played by the TV's own
    // decoders says nothing.
    @Test
    fun beforeChoosingOnlyLostSoundIsSaid() {
        ServerPlaying.tvSound = { NOTES_SOUND }
        jellyscale.title = NOTES_TITLE
        jellyscale.sound = { file(ENGLISH, FRENCH, GERMAN, DUTCH, SPANISH, JAPANESE) }
        Players.make = { _, _ -> FakePlayer(audio = playerSound(6)).also { players += it } }
        playTheFilm()
        openAudio()

        compose.waitUntil(TIMEOUT) { said("Plays without Atmos") }
        assertEquals(
            listOf(
                "English 7.1, Dolby TrueHD Atmos, original",
                "French 5.1, DTS",
                "German 7.1, DTS-HD MA",
                "Dutch 7.1, DTS-HD MA",
                "Spanish 5.1, AAC Atmos Plays without Atmos",
                "Japanese 5.1",
            ),
            audioRows(),
        )
    }

    // More tracks than the panel holds: the list scrolls so the focused row, its note under its name and its ring
    // stay whole inside the safe area.
    @Test
    fun eachTrackAndItsNoteStayWholeInsideTheSafeAreaAsTheListScrolls() {
        ServerPlaying.tvSound = { NOTES_SOUND }
        jellyscale.title = NOTES_TITLE
        jellyscale.sound = { file(ENGLISH, FRENCH, GERMAN, DUTCH, SPANISH, JAPANESE) }
        Players.make = { _, _ -> FakePlayer(audio = playerSound(6)).also { players += it } }
        playTheFilm()
        openAudio()
        compose.waitUntil(TIMEOUT) { said("Plays without Atmos") }

        repeat(6) { step ->
            if (step > 0) compose.press(KEYCODE_DPAD_DOWN)
            compose.assertFocusedInsideTheSafeArea(compose.focusedName())
            compose.assertRingAroundControl()
        }
        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Japanese"))
    }

    // The Dolby formats the output doesn't take are decoded here, and an Atmos track loses its height; a decoded
    // track with no Atmos loses nothing and says nothing.
    @Test
    fun aDecodedAtmosTrackSaysWithoutAtmos() {
        ServerPlaying.tvSound = { TvSound(passedThrough = emptySet(), plays = PASSED_THROUGH.plays) }
        jellyscale.title = NOTES_TITLE
        jellyscale.sound = { file(ENGLISH, FRENCH, GERMAN, DUTCH, SPANISH, JAPANESE) }
        Players.make = { _, _ -> FakePlayer(audio = playerSound(6)).also { players += it } }
        playTheFilm()
        openAudio()

        compose.waitUntil(TIMEOUT) { said("Plays without Atmos") }
        compose.saveDeviceShot("tv-Player-Audio.png")
        val rows = audioRows()
        assertEquals("English 7.1, Dolby TrueHD Atmos, original Plays without Atmos", rows[0])
        assertEquals("French 5.1, DTS", rows[1])
        assertEquals("German 7.1, DTS-HD MA", rows[2])
        val nameLayouts = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText("English 7.1, Dolby TrueHD Atmos, original"), useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(nameLayouts)
        assertEquals(14.sp, nameLayouts.single().layoutInput.style.fontSize)
        val noteLayouts = mutableListOf<TextLayoutResult>()
        compose.onAllNodes(hasText("Plays without Atmos"), useUnmergedTree = true).fetchSemanticsNodes().first()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(noteLayouts)
        assertEquals(12.sp, noteLayouts.single().layoutInput.style.fontSize)
    }

    // A surround track the TV passes to its output as it is says, once it plays, what may go wrong. Decoded here, the
    // sound leaves the TV as sound, so the line goes.
    @Test
    fun aTrackPlayedAsItIsSaysItMayNotBeHeard() {
        ServerPlaying.tvSound = { TvSound(passedThrough = setOf("truehd"), plays = PASSED_THROUGH.plays) }
        playTheFilm()
        openAudio()
        assertEquals("English 7.1, Dolby TrueHD Atmos, original", compose.focusedName())

        player.publish(player.state.copy(sound = playedThrough()))
        val heard = "English 7.1, Dolby TrueHD Atmos, original No sound? Try another track."
        compose.waitUntil(TIMEOUT) { compose.focusedName() == heard }
        compose.saveDeviceShot("tv-Player-Audio-Sent.png")

        player.publish(player.state.copy(sound = decodedHere()))
        compose.waitUntil(TIMEOUT) { compose.focusedName() == "English 7.1, Dolby TrueHD Atmos, original" }
    }

    // A format the viewer turned off in Sound is decoded here whatever the TV reports, so a Dolby TrueHD Atmos track
    // says it plays without Atmos, and not that it may not be heard.
    @Test
    fun aFormatTheViewerTurnedOffPlaysWithoutAtmosAndNeverSaysItMayNotBeHeard() {
        ServerPlaying.tvSound = { TvSound(passedThrough = setOf("truehd"), plays = PASSED_THROUGH.plays, reported = setOf(SoundFormat.DOLBY_TRUEHD)) }
        turnOffDolbyTrueHd()
        playTheFilm()
        openAudio()

        val rows = "English 7.1, Dolby TrueHD Atmos, original Plays without Atmos"
        compose.waitUntil(TIMEOUT) { compose.focusedName() == rows }
        // Decoded here, as the player now does for that format, the sound leaves the TV as sound.
        player.publish(player.state.copy(sound = decodedHere()))
        compose.waitForIdle()
        assertEquals(rows, compose.focusedName())
        assertFalse(said("No sound? Try another track."))
    }

    // A stereo, mono, audio-description or decoded-format track passed through carries no hint: only a surround
    // Dolby or DTS track the TV hands to its output as a bitstream does.
    @Test
    fun passthroughCarriesNoHintForStereoMonoAudioDescriptionOrDecodedFormats() {
        playOneTrack(sound(ENGLISH, "eng", 2, "ac3", default = true), "English, Dolby Digital")
        player.publish(player.state.copy(sound = playedThrough()))
        compose.waitForIdle()
        assertEquals("English, Dolby Digital", compose.focusedName())
        assertFalse(said("No sound? Try another track."))
    }

    @Test
    fun passthroughCarriesNoHintForMono() {
        playOneTrack(sound(ENGLISH, "eng", 1, "ac3", default = true), "English, Dolby Digital")
        player.publish(player.state.copy(sound = playedThrough()))
        compose.waitForIdle()
        assertEquals("English, Dolby Digital", compose.focusedName())
        assertFalse(said("No sound? Try another track."))
    }

    @Test
    fun passthroughCarriesNoHintForAudioDescription() {
        val described = sound(ENGLISH, "eng", 6, "ac3", default = true)
            .replace(""""audioDescription":false""", """"audioDescription":true""")
        playOneTrack(described, "English, audio description, Dolby Digital")
        player.publish(player.state.copy(sound = playedThrough()))
        compose.waitForIdle()
        assertEquals("English, audio description, Dolby Digital", compose.focusedName())
        assertFalse(said("No sound? Try another track."))
    }

    @Test
    fun passthroughCarriesNoHintForDecodedFormats() {
        playOneTrack(sound(ENGLISH, "eng", 6, "flac", default = true), "English 5.1")
        player.publish(player.state.copy(sound = playedThrough()))
        compose.waitForIdle()
        assertEquals("English 5.1", compose.focusedName())
        assertFalse(said("No sound? Try another track."))
    }

    // Converted with fewer channels, the note names what plays; the channel drop is said even where Atmos is lost too.
    @Test
    fun theConvertedNotePlaysInFewerChannels() {
        jellyscale.sound = { ENGLISH_CONVERTED }
        playTheFilm()
        openAudio()

        val expected = "English 7.1, Dolby TrueHD Atmos, original Plays in 5.1"
        compose.waitUntil(TIMEOUT) { compose.focusedName() == expected }
        assertEquals(listOf(expected), checkedAudio())
    }

    // The same conversion of a track whose Atmos the server does not report claims none, and names the channels.
    @Test
    fun theConvertedNoteClaimsNoAtmosWhereTheServerSaysNone() {
        playConverted(channels = 6, atmos = false)

        val expected = "English 7.1, Dolby TrueHD Plays in 5.1"
        compose.waitUntil(TIMEOUT) { compose.focusedName() == expected }
    }

    // Converted to stereo from 7.1, the note says stereo.
    @Test
    fun theConvertedNotePlaysInStereo() {
        playConverted(channels = 2, atmos = true)

        val expected = "English 7.1, Dolby TrueHD Atmos Plays in stereo"
        compose.waitUntil(TIMEOUT) { compose.focusedName() == expected }
    }

    // Converted with the same channels, only Atmos lost, the note says so.
    @Test
    fun theConvertedNotePlaysWithoutAtmosWhenOnlyAtmosIsLost() {
        playConverted(channels = 8, atmos = true)

        val expected = "English 7.1, Dolby TrueHD Atmos Plays without Atmos"
        compose.waitUntil(TIMEOUT) { compose.focusedName() == expected }
    }

    // The contract names a language by its ISO 639-3 code, which the locale data doesn't read as it stands: "deu" reads
    // German, "fra" French and "nld" Dutch, while the old alias "ger" still reads German. A code nothing knows shows the
    // track's own name, or Unknown language.
    @Test
    fun theLanguageIsReadFromTheContractsThreeLetterCode() {
        jellyscale.title = title(
            listOf(
                sound(ENGLISH, "deu", 6, "ac3", default = true, original = true),
                sound(FRENCH, "fra", 6, "ac3"),
                sound(GERMAN, "nld", 6, "ac3"),
                sound(SPANISH, "ger", 6, "ac3"),
                sound(JAPANESE, "qqq", 6, "ac3", name = "Commentary"),
                sound(KOREAN, "qqq", 6, "ac3"),
            ),
        )
        playTheFilm()
        openAudio()

        assertEquals(
            listOf(
                "German 5.1, Dolby Digital, original",
                "French 5.1, Dolby Digital",
                "Dutch 5.1, Dolby Digital",
                "German 5.1, Dolby Digital",
                "Commentary 5.1, Dolby Digital",
                "Unknown language 5.1, Dolby Digital",
            ),
            audioRows(),
        )
    }

    // The player says the sound output changed, as when a sound system is switched on: what this TV does with sound is
    // read again, and the notes with it.
    @Test
    fun theNotesAreReadAgainWhenTheSoundOutputChanges() {
        var sound = TvSound(passedThrough = setOf("dts", "truehd"), plays = PASSED_THROUGH.plays)
        ServerPlaying.tvSound = { sound }
        jellyscale.title = NOTES_TITLE
        jellyscale.sound = { file(ENGLISH, FRENCH, GERMAN, DUTCH, SPANISH, JAPANESE) }
        Players.make = { _, _ -> FakePlayer(audio = playerSound(6)).also { players += it } }
        playTheFilm()
        openAudio()

        // English Dolby TrueHD goes to the output as it is, so its Atmos is not lost and it has no note.
        assertEquals("English 7.1, Dolby TrueHD Atmos, original", compose.focusedName())

        sound = TvSound(passedThrough = setOf("dts"), plays = PASSED_THROUGH.plays)
        player.publish(player.state.copy(soundOutputChanges = player.state.soundOutputChanges + 1))

        compose.waitUntil(TIMEOUT) {
            compose.focusedName() == "English 7.1, Dolby TrueHD Atmos, original Plays without Atmos"
        }
    }

    // The audio tracks the player offers, numbered in the file as Media3 reports them: one per sound of the title.
    private fun playerSound(count: Int): List<AudioTrack> = (0 until count).map { index ->
        audio("$index", "en", selected = index == 0, fileId = "${index + 1}")
    }

    // One track, playing in the file, its row focused in the open Audio column.
    private fun playOneTrack(track: String, label: String) {
        jellyscale.title = title(listOf(track))
        jellyscale.sound = { file(ENGLISH) }
        Players.make = { _, _ -> FakePlayer(audio = playerSound(1)).also { players += it } }
        playTheFilm()
        openAudio()
        compose.waitUntil(TIMEOUT) { compose.focusedName() == label }
    }

    // English 7.1 Dolby TrueHD converted by the server to the given channel count, playing in a stream.
    private fun playConverted(channels: Int, atmos: Boolean) {
        jellyscale.title = title(
            listOf(sound(ENGLISH, "eng", 8, "truehd", profile = "Dolby TrueHD", atmos = atmos, default = true)),
        )
        Players.make = { _, _ -> FakePlayer(audio = playerSound(1)).also { players += it } }
        jellyscale.sound = {
            PlayedSound(
                "hls",
                "[${inStream(ENGLISH)}]",
                """{"sent":"converted","codec":"eac3","channels":$channels,"filmCodec":"truehd","filmChannels":8}""",
            )
        }
        playTheFilm()
        openAudio()
    }

    // Settings' Sound, Choose them myself, Dolby TrueHD off; Back to Home, then Right to Play.
    private fun turnOffDolbyTrueHd() {
        compose.openSettings()
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { compose.hasWords("Send as it is") }
        repeat(3) { compose.press(KEYCODE_DPAD_DOWN) }
        compose.press(KEYCODE_DPAD_CENTER)
        assertEquals("Dolby TrueHD, with Atmos, Off, Turned off by you: decoded on this TV", compose.focusedName())
        // To the sections, to the menu on Settings, then Home.
        repeat(3) { compose.press(KEYCODE_BACK) }
        compose.press(KEYCODE_DPAD_RIGHT)
    }

    private fun playTheFilm() {
        compose.openTheLead()
        compose.waitForPagePlay()
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) { players.isNotEmpty() && player.media != null }
        compose.waitForIdle()
        sent()
    }

    // Down shows the band on Subtitles and audio, Select opens it on Subtitles, Right reaches Audio. The title's tracks
    // are asked beside Play, so the column waits for them.
    private fun openAudio() {
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_CENTER)
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(
                hasContentDescription("Dolby", substring = true) or hasContentDescription("5.1", substring = true),
            ).fetchSemanticsNodes().isNotEmpty()
        }
        compose.press(KEYCODE_DPAD_RIGHT)
    }

    // What a screen reader says of each row of the Audio column, top to bottom: its label, then its note. Walking the
    // column moves focus, so a test waits on `said` before it walks.
    private fun audioRows(): List<String> {
        val rows = mutableListOf<String>()
        repeat(8) {
            rows += compose.focusedName()
            compose.press(KEYCODE_DPAD_DOWN)
        }
        return rows.distinct()
    }

    // Whether any row of the column says this, read without moving focus.
    private fun said(words: String): Boolean =
        compose.onAllNodes(hasContentDescription(words, substring = true)).fetchSemanticsNodes().isNotEmpty()

    // The rows of Audio checked as playing, by what a screen reader says of them.
    private fun checkedAudio(): List<String> = compose.onAllNodes(isSelected()).fetchSemanticsNodes()
        .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }
        .filter { it.startsWith("English") }

    // Everything handed to the reporting thread has been sent.
    private fun sent() {
        val done = CountDownLatch(1)
        ServerPlaying.reports.execute { done.countDown() }
        assertTrue(done.await(TIMEOUT, TimeUnit.MILLISECONDS))
    }
}
