package dev.octave.tv

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createComposeRule
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.KeptColours
import dev.octave.tv.pictures.LocalPictureSource
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.player.KIND_FILM
import dev.octave.tv.player.PlayRequest
import dev.octave.tv.player.PlaySource
import dev.octave.tv.player.PlayerControls
import dev.octave.tv.player.PlayerScreen
import dev.octave.tv.player.Players
import dev.octave.tv.player.TestFilm
import dev.octave.tv.sample.SampleArt
import dev.octave.tv.title.PageColor
import dev.octave.tv.title.ShownColor
import dev.octave.tv.ui.theme.DeviceOctaveTheme
import dev.octave.tv.ui.theme.TitleColour
import dev.octave.tv.ui.theme.nameColour
import kotlinx.coroutines.Dispatchers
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
import java.io.ByteArrayOutputStream
import java.util.Locale

// A picture color no screen draws, so finding it means the picture was read.
private const val WIDE_COLOR = 0xFF2F6FD0.toInt()

private const val WIDE = "b-quiet-coast.webp"
private const val FILM = "The Quiet Coast"

// A picture source that holds the title's one picture, its wide one.
private object WideOnlyPicture : PictureSource {
    override suspend fun fetch(name: String): Fetched =
        if (name == WIDE) Fetched.Bytes(png()) else Fetched.Missing

    private fun png(): ByteArray {
        val picture = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888)
        picture.eraseColor(WIDE_COLOR)
        return ByteArrayOutputStream().also { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
}

// The player's color where the sample library cannot reach it: a title whose only picture is a wide one, and one with
// no picture at all. The player is played as the app plays it, with a player that plays at once behind the interface.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class PlayerColorTest {
    @get:Rule
    val compose = createComposeRule()

    private val madeBefore = Players.make
    private val linkedBefore = Players.linkContext

    @Before
    fun open() {
        Players.make = { _, _ -> FakePlayer() }
        // The test film is read in step with the screen.
        Players.linkContext = Dispatchers.Main
        KeptColours.forgetAll()
    }

    @After
    fun restore() {
        Players.make = madeBefore
        Players.linkContext = linkedBefore
        KeptColours.forgetAll()
    }

    // The page shows a title's wide picture where it has no poster, so the player takes that picture's color.
    @Test
    fun aTitleWhoseOnlyPictureIsWideTakesThatPicturesColor() {
        showPlayer(SampleArt(wide = WIDE))

        val wide = settledColor()
        assertNotEquals("the picture was read", TitleColour.Neutral, wide)
        assertEquals(KeptColours.kept("", WIDE), wide)
    }

    // A title with no picture at all takes its name's color, as its page does.
    @Test
    fun aTitleWithNoPictureTakesItsNamesColor() {
        showPlayer(SampleArt())

        assertEquals(ShownColor(nameColour(FILM), 1f), shownColor())
    }

    private fun showPlayer(art: SampleArt) {
        val controls = PlayerControls(0L, viewer = Locale.ENGLISH, unknownLanguage = "Unknown") { 10_000L }
        val film = TestFilm("test-films/test-film.mkv", FILM_MS)
        val request = PlayRequest(FILM, KIND_FILM, PlaySource.Bundled(film), startMs = 0L, art = art)
        compose.setContent {
            DeviceOctaveTheme {
                CompositionLocalProvider(LocalPictureSource provides WideOnlyPicture) {
                    PlayerScreen(request, controls, onLeave = {})
                }
            }
        }
        compose.waitForIdle()
    }

    private fun settledColor(): TitleColour {
        // The picture is read off the main thread, so the test waits for it as the screen does.
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.mainClock.advanceTimeBy(100)
            KeptColours.kept("", WIDE) != null && shownColor()?.share == 1f
        }
        return checkNotNull(shownColor()).color
    }

    private fun shownColor(): ShownColor? = compose
        .onAllNodes(SemanticsMatcher.keyIsDefined(PageColor), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .firstOrNull()
        ?.config
        ?.getOrNull(PageColor)
}
