package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_CENTER
import androidx.compose.ui.test.hasText
import dev.octave.player.SubtitleChoice
import dev.octave.tv.QuietCoastSubtitles.ENGLISH
import dev.octave.tv.QuietCoastSubtitles.ENGLISH_FORCED
import dev.octave.tv.QuietCoastSubtitles.JAPANESE_PICTURES
import dev.octave.tv.QuietCoastSubtitles.notYet
import dev.octave.tv.QuietCoastSubtitles.offered
import dev.octave.tv.QuietCoastSubtitles.track
import dev.octave.tv.SignsFilm.ENGLISH_SIGNS
import dev.octave.tv.SignsFilm.WITH_FRENCH_SIGNS
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val NO_GERMAN_SUBTITLES = "No German subtitles this TV can show."
private const val SECOND_SIGNS = "sub.en-forced-second"

// Signs and foreign words show by themselves in the language of the sound playing, however the server sends the film.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = ServerPlaybackApp::class)
class SignsSubtitlesTest : SignsViewing() {
    private fun text(id: String, folder: String) =
        """{"delivery":"webvtt","fileOrder":null,"link":"${folder}subtitles/selected.vtt","reason":null,"trackId":"$id"}"""

    // The server names English where a Play asks for subtitles in that language, and sends the text a Play picks or
    // the one it names.
    private fun namesEnglishWhereAskedFor() {
        val named = { asked: Sent -> ENGLISH.takeIf { asked.subtitleLanguage == "eng" } }
        jellyscale.namesSubtitles = named
        jellyscale.subtitles = { asked, folder -> SignsFilm.onAStream(asked.subtitleTrackId ?: named(asked), folder) }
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

    // A file's text that comes beside it has a link only once a Play names it, as on a stream.
    @Test
    fun textSignsThatComeBesideAFileShowAfterAPlayThatNamesThem() {
        jellyscale.delivery = "file"

        viewer.playTheFilm()
        waitForText()

        viewer.openSubtitles()
        assertEquals(listOf(ENGLISH_SIGNS), viewer.checked())
        assertEquals(listOf(null, ENGLISH_FORCED), jellyscale.plays.map { it.subtitleTrackId })
        assertEquals(1, jellyscale.ends.size)
    }

    @Test
    fun aTrackTheFileFlagsAsDefaultStaysOffWithLanguagesSetToOff() {
        playAFile()
        val english = track(ENGLISH, "eng")
        val flagged = english.replace("\"default\":false", "\"default\":true")
        jellyscale.title = QuietCoastSubtitles.TITLE_WITHOUT_SIGNS.replace(english, flagged)
        check(flagged in jellyscale.title.orEmpty())
        jellyscale.keep()

        viewer.playTheFilm()

        viewer.openSubtitles()
        assertEquals(listOf("Off"), viewer.checked())
        assertEquals(SubtitleChoice.Off, player.media?.subtitles)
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
}
