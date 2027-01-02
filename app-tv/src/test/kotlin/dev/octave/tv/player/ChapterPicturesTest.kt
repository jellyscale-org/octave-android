package dev.octave.tv.player

import androidx.compose.runtime.snapshots.Snapshot
import dev.octave.playback.FilmChapter
import dev.octave.player.Media
import dev.octave.tv.FakePlayer
import dev.octave.tv.drawPicturesInStep
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.restorePictureDispatchers
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val ANSWER_MS = 1_000L
private const val HOUR_MS = 3_600_000L

// When the chapters' pictures are downloaded beside a film, in virtual time.
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ChapterPicturesTest {
    private val asked = mutableListOf<String>()
    private val stopped = mutableListOf<String>()
    private var answers: (String) -> Fetched = { Fetched.Bytes(ByteArray(1)) }

    private val source = PictureSource { name ->
        asked += name
        var answered = false
        try {
            delay(ANSWER_MS)
            answered = true
        } finally {
            if (!answered) stopped += name
        }
        answers(name)
    }
    private val player = FakePlayer(firstFrameLater = true)
    private val controls = PlayerControls(0, Locale.ENGLISH, "Unknown") { 10_000 }
    private val pictures = ChapterPictures(controls, source)

    @Before
    fun inStep() = drawPicturesInStep()

    @After
    fun restore() = restorePictureDispatchers()

    // A film opened with these pictures, its first frame yet to come.
    private fun film(vararg names: String?, test: suspend TestScope.() -> Unit) = runTest {
        player.load(Media("https://tv.example/film"))
        player.setListener { controls.state = it }
        controls.player = player
        controls.state = player.state
        controls.chapters = chapters(*names)
        backgroundScope.launch { pictures.download() }
        runCurrent()
        test()
    }

    private fun chapters(vararg names: String?) =
        names.mapIndexed { at, name -> FilmChapter(at * 60_000L, name = null, picture = name) }

    private fun TestScope.pass(ms: Long) {
        Snapshot.sendApplyNotifications()
        runCurrent()
        advanceTimeBy(ms)
        runCurrent()
    }

    @Test
    fun nothingIsAskedUntilTheFilmHasPlayedSteadilyThenOneAtATime() = film("a", null, "b", "a") {
        pass(HOUR_MS)
        assertEquals(emptyList<String>(), asked)

        player.showFirstFrame()
        pass(9_000)
        assertEquals(emptyList<String>(), asked)
        pass(1_500)
        assertEquals(listOf("a"), asked)
        pass(1_000)
        assertEquals(listOf("a", "b"), asked)
        pass(HOUR_MS)
        assertEquals(listOf("a", "b"), asked)
        assertEquals(setOf("a", "b"), controls.chapterStrip.downloaded)
    }

    // What the wait cut off is asked for again, and doesn't count against the picture; what came already isn't.
    @Test
    fun aWaitStopsTheDownloadUntilTheFilmIsSteadyAgain() = film("a", "b") {
        player.showFirstFrame()
        pass(11_500)
        repeat(5) {
            player.buffer(loading = true)
            pass(HOUR_MS)
            player.ready()
            pass(10_500)
        }
        assertEquals(listOf("a") + List(6) { "b" }, asked)
        assertEquals(List(5) { "b" }, stopped)
        pass(1_000)
        assertEquals(setOf("a", "b"), controls.chapterStrip.downloaded)
    }

    // Too busy and a failure are alike: neither says the chapter has no picture.
    @Test
    fun aPictureThatDoesNotComeIsAskedForAgainABoundedNumberOfTimes() = film("busy", "lost", "late") {
        answers = { name ->
            when {
                name == "busy" -> Fetched.Later
                name == "late" && asked.count { it == name } == 3 -> Fetched.Bytes(ByteArray(1))
                else -> Fetched.Missing
            }
        }
        player.showFirstFrame()
        pass(20_000)
        assertEquals(listOf("busy", "lost", "late"), asked)
        pass(HOUR_MS)
        assertEquals(mapOf("busy" to 4, "lost" to 4, "late" to 3), asked.groupingBy { it }.eachCount())
        assertEquals(setOf("late"), controls.chapterStrip.downloaded)
    }

    @Test
    fun nothingIsAskedOnceTheAppIsPutAway() = film("a", "b") {
        player.showFirstFrame()
        pass(5_000)
        controls.player = null
        pass(HOUR_MS)
        assertEquals(emptyList<String>(), asked)
    }
}
