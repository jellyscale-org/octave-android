package dev.octave.tv

import android.app.Application
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.provider.Settings
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.library.TitleData
import dev.octave.tv.pictures.AssetPictures
import dev.octave.tv.pictures.Fetched
import dev.octave.tv.pictures.PictureSource
import dev.octave.tv.sample.SampleFacts
import dev.octave.tv.title.stage.SAFE_STRENGTH
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The sample, every wide picture black but for a white part, `bright`: at first a band above the words as the page opens,
// so words lie on it only once a season's still cards scroll the page. The wide pictures wait on `gate`; `changed` is what
// a title's page gets of the sample's.
internal class BrightAboveTheWordsApp : Application(), LibraryOwner {
    var gate = CompletableDeferred(Unit)
    var bright = Rect(0, 60, 1920, 200)
    var changed: (Loaded<TitleData>) -> Loaded<TitleData> = { it }

    override val library: Library = object : Library by SampleLibrary {
        override fun title(id: String): Loaded<TitleData> = changed(SampleLibrary.title(id))

        override fun pictures(assets: AssetManager): PictureSource = object : PictureSource {
            private val art = AssetPictures(assets)

            override val server = "bright-above-the-words"

            override suspend fun fetch(name: String): Fetched {
                if (!name.startsWith("b-")) return art.fetch(name)
                gate.await()
                return Fetched.Bytes(blackBut(bright))
            }
        }
    }
}

internal fun blackBut(bright: Rect): ByteArray {
    val bitmap = Bitmap.createBitmap(1920, 1080, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
    Canvas(bitmap).drawRect(bright, Paint().apply { color = Color.WHITE })
    return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
}

// The same title with another description.
internal fun Loaded<TitleData>.withNote(note: String?): Loaded<TitleData> = when (val title = (this as? Loaded.Ready)?.value) {
    is TitleData.Film -> Loaded.Ready(TitleData.Film(title.page.copy(note = note)))
    is TitleData.Show -> Loaded.Ready(TitleData.Show(title.page.copy(note = note)))
    null -> this
}

// The same film with other facts.
internal fun Loaded<TitleData>.withFacts(facts: SampleFacts?): Loaded<TitleData> {
    val film = (this as? Loaded.Ready)?.value as? TitleData.Film ?: return this
    return Loaded.Ready(TitleData.Film(film.page.copy(facts = facts)))
}

// The same show, its first season with no episodes yet.
internal fun Loaded<TitleData>.withNoEpisodesInTheFirstSeason(): Loaded<TitleData> {
    val show = (this as? Loaded.Ready)?.value as? TitleData.Show ?: return this
    val seasons = show.page.seasons
    val first = seasons.first().copy(episodes = emptyList())
    return Loaded.Ready(TitleData.Show(show.page.copy(seasons = listOf(first) + seasons.drop(1))))
}

// The shade over a show's picture is worked out once, for every place its words come to rest, so moving focus through
// its buttons, seasons and episodes never changes it.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = BrightAboveTheWordsApp::class)
class ShowScrimTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as BrightAboveTheWordsApp

    @Before
    fun open() = compose.openWithRemote(compose.activityRule.scenario)

    // Play, More, the tabs, a season of text tiles, a season of still cards, which scrolls the page, and back up to the
    // description's More.
    @Test
    fun focusThroughTheButtonsSeasonsAndEpisodesNeverChangesTheScrim() {
        compose.openSaltmarshRadio()
        val settled = compose.settledShades()

        val keys = listOf(
            KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP,
            KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_LEFT, KEYCODE_DPAD_UP,
            KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_UP,
        )
        val stops = keys.map { key ->
            val shades = compose.shadesAfter(key)
            compose.focusedName() to shades.distinct()
        }

        assertEquals("Episode 1: Back on Air, Watched", stops[6].first)
        assertEquals("Season 3", stops[10].first)
        assertEquals(listOf("More", READ_MORE), stops.takeLast(2).map { (stop, _) -> stop })
        assertEquals(stops.map { (stop, _) -> stop to listOf(settled) }, stops)
    }

    // Up from the tabs of a scrolled page goes straight back to its top, and the words with it. The shade shaped to them
    // follows in one ease: the picture beside the words, where no word lies, brightens a little each frame.
    @Test
    fun goingStraightBackToPlayEasesTheScrimWithTheWords() {
        compose.openSaltmarshRadio()
        compose.settledShades()
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_UP).forEach(compose::press)
        val scrolled = besideTheWords()

        val frames = compose.lightAfter(KEYCODE_DPAD_UP)

        assertTrue(compose.focusedName(), compose.focusedName().startsWith("Play episode 1"))
        val steps = (listOf(scrolled) + frames).zipWithNext { before, after -> after - before }
        assertTrue("the picture brightened from $scrolled: $frames", frames.last() > scrolled + BRIGHTER)
        assertTrue("it jumped: $frames", steps.all { it in -1..(frames.last() - scrolled) / 3 })
    }

    // Up from the cast and details goes straight back to the episode they were opened from, never by way of the page's top: the
    // picture beside the words brightens to where it settles, and never past it. With reduced motion the shade keeps up
    // with the page at once, so it would show any place the page passed through.
    @Test
    fun leavingTheCastBringsTheScrimStraightBackToTheEpisode() {
        compose.openSaltmarshRadio()
        reduceMotion()
        compose.settledShades()
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN).forEach(compose::press)
        val atTheEpisode = besideTheWords()
        compose.press(KEYCODE_DPAD_DOWN)
        val open = besideTheWords()

        val frames = compose.lightAfter(KEYCODE_DPAD_UP)

        assertEquals("Episode 1: Back on Air, Watched", compose.focusedName())
        assertTrue("$open with the cast shown, $atTheEpisode without", atTheEpisode > open + BRIGHTER)
        assertEquals("$frames", atTheEpisode, frames.last())
        val steps = (listOf(open) + frames).zipWithNext { before, after -> after - before }
        assertTrue("it went past and back: $frames", steps.all { it >= -1 })
    }

    // With reduced motion the shade is always the one for where the page stands: no frame shows one moved and the other
    // not.
    @Test
    fun withReducedMotionTheScrimMovesInTheSameFrameAsThePage() {
        compose.openSaltmarshRadio()
        compose.settledShades()
        reduceMotion()
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT).forEach(compose::press)

        // To an episode, which scrolls the page, on to the cast and details, back, up to the tabs and to Play.
        assertTheScrimKeepsUp(KEYCODE_DPAD_DOWN, ::tabsTop)
        assertTheScrimKeepsUp(KEYCODE_DPAD_DOWN, ::wordsTop)
        assertTheScrimKeepsUp(KEYCODE_DPAD_UP, ::wordsTop)
        repeat(2) { assertTheScrimKeepsUp(KEYCODE_DPAD_UP, ::tabsTop) }
    }

    private fun assertTheScrimKeepsUp(key: Int, place: () -> Number) {
        val before = place() to besideTheWords()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.pressTogether(key)
        val frames = List(SHADE_FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            place() to besideTheWords()
        }
        compose.mainClock.autoAdvance = true

        val shown = (listOf(before) + frames).distinct()
        assertEquals("after key $key: $shown", shown.distinctBy { (page, _) -> page }, shown)
    }

    private fun tabsTop(): Float = compose.card("Season 2").fetchSemanticsNode().boundsInRoot.top

    // Where the words drawn on the screen start, the page's or the cast's: the first row as light as only words are.
    private fun wordsTop(): Int {
        val screen = compose.screen()
        return (0 until screen.height).first { row -> (120..700).any { Color.red(screen.getPixel(it, row)) > WORDS } }
    }

    private fun reduceMotion() {
        compose.runOnUiThread {
            Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        }
        compose.waitForIdle()
    }

    private fun AndroidComposeTestRule<*, MainActivity>.lightAfter(key: Int): List<Int> {
        waitForIdle()
        mainClock.autoAdvance = false
        pressTogether(key)
        return List(SHADE_FRAMES) {
            mainClock.advanceTimeByFrame()
            besideTheWords()
        }
    }

    // How light, of 255, the white band is right of the words, where their scrim thins out.
    private fun besideTheWords(): Int = Color.red(compose.screen().getPixel(1200, 130))

    // The cast and details lie all along the picture: the shade is as strong at its end as at its start.
    @Test
    fun theCastKeepsThePictureShadedAllAcross() {
        compose.openSaltmarshRadio()
        compose.settledShades()
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN).forEach(compose::press)

        val shades = compose.shadesAfter(KEYCODE_DPAD_DOWN)

        assertEquals(SAFE_STRENGTH, shades.last().words!!, ROUNDING)
        val picture = compose.screen()
        val (first, last) = listOf(900, 1800).map { Color.red(picture.getPixel(it, 130)) }
        assertEquals("$first at the start, $last at the end", first, last)
    }

    // Saltmarsh Radio's second season has stills, which lift the words onto the bright band: the page opens under the
    // shade they need there. The title, off the page by then, keeps the lightest.
    @Test
    fun aShowWithStillsOpensUnderTheScrimItsWordsNeedOnceTheyRise() {
        compose.openSaltmarshRadio()

        val shades = compose.settledShades()

        assertTrue("$shades", shades.words!! > OVER_WHITE)
    }

    // Harbour Lights has no stills: its words never reach the band, and the picture keeps the lightest shade.
    @Test
    fun aShowWithoutStillsOpensUnderTheScrimItsWordsNeedWhereTheyAre() {
        compose.openShowCalled("Harbour Lights")

        assertEquals(LIGHTEST, compose.settledShades().words)
    }

    // Right of where an episode's ring comes to rest and above it, over the page's own words' right, no word or ring ever
    // stands.
    @Test
    fun aBrightPartNoWordOrRingRisesToLeavesTheLightestScrim() {
        app.bright = Rect(1000, 60, 1440, 400)
        compose.openSaltmarshRadio()

        assertEquals(LIGHTEST, compose.settledShades().words)
    }

    // The episodes run on past the words' scrim, where a stronger one would darken the rest of the picture and help none.
    @Test
    fun aBrightPartPastTheScrimLeavesTheLightestScrim() {
        app.bright = Rect(1480, 0, 1920, 1080)
        compose.openSaltmarshRadio()

        assertEquals(LIGHTEST, compose.settledShades().words)
    }

    // The tallest card, its name and description on two lines each in the largest text the picture shows with, scrolls the
    // page the furthest: a bright line just where its ring comes to rest still counts.
    @Test
    @Config(fontScale = 1.29f)
    fun aBrightPartUnderTheTallestEpisodesRingIsShaded() {
        app.changed = ::withLongWords
        app.bright = Rect(1000, 441, 1100, 444)
        compose.openSaltmarshRadio()

        val shades = compose.settledShades()

        assertTrue("$shades", shades.episodes!! > LIGHTEST)
    }

    // Over a plain white picture, there is no foot band darkening the lower right of a film page, the closed side menu
    // draws no icons, and Play's focus ring has a dark ground gap inside and a 3 px dark ground edge outside.
    @Test
    fun aFilmOverWhiteLeavesTheBottomRightUnshadedAndHasNoMenuIconsAndDarkEdgedRing() {
        app.bright = Rect(0, 0, 1920, 1080)
        compose.openNineWintersNorth()
        compose.settledShades()

        val screen = compose.screen()
        val pixel = screen.getPixel(1800, 1000)
        assertEquals(255, Color.red(pixel))
        assertEquals(255, Color.green(pixel))
        assertEquals(255, Color.blue(pixel))

        // Where the closed Search icon would sit (x 20..92, y 324..396): uniform shaded picture (within 1-level
        // gradient dithering), no icon pixels.
        val menuRow = (20 until 92).map { Color.red(screen.getPixel(it, 360)) }
        assertTrue(
            "expected no menu icon pixels, found ${menuRow.distinct()}",
            menuRow.max() - menuRow.min() <= 2,
        )

        // Check Play's lifted ring along its top center: gap inside, rose ring, dark edge outside.
        val play = compose.focusedBounds()
        val centerX = play.center.x.toInt()
        val above = (play.top.toInt() - 20..play.top.toInt()).map { screen.getPixel(centerX, it) }
        val roseIndices = above.indices.filter { isRing(above[it]) }
        assertTrue("no rose ring found above Play: ${above.map(Integer::toHexString)}", roseIndices.isNotEmpty())
        val firstRose = roseIndices.first()
        val lastRose = roseIndices.last()
        assertTrue("no dark edge outside Play's ring: ${above.map(Integer::toHexString)}", firstRose >= 3)
        val outerEdge = above[firstRose - 2]
        val innerGap = above[lastRose + 2]
        assertTrue(
            "expected dark edge outside Play's ring, got #${Integer.toHexString(outerEdge)}",
            Color.red(outerEdge) < 40 && Color.green(outerEdge) < 40 && Color.blue(outerEdge) < 40,
        )
        assertTrue(
            "expected dark gap inside Play's ring, got #${Integer.toHexString(innerGap)}",
            Color.red(innerGap) < 40 && Color.green(innerGap) < 40 && Color.blue(innerGap) < 40,
        )
    }

    // Over a plain white picture, a show scrolled up to its still cards shades every episode word and ring on the row
    // past the words' column, keeping at least 4.5:1 for primary words.
    @Test
    fun aScrolledShowOverWhiteShadesItsEpisodeWordsPastTheWordsColumn() {
        app.bright = Rect(0, 0, 1920, 1080)
        compose.openSaltmarshRadio()
        val shades = compose.settledShades()
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN).forEach(compose::press)

        assertTrue("$shades", shades.episodes!! > OVER_WHITE)
        val screen = compose.screen()
        val pixel = screen.getPixel(1600, compose.focusedBounds().bottom.toInt() + 40)
        val bgLuminance = dev.octave.tv.title.stage.luminance(dev.octave.tv.title.stage.Rgb.ofPixel(pixel))
        val textLuminance = dev.octave.tv.title.stage.luminance(dev.octave.tv.title.stage.Rgb.of(StandardColors.textPrimary))
        val ratio = (textLuminance + 0.05) / (bgLuminance + 0.05)
        assertTrue("episode word contrast on right was $ratio (pixel #${Integer.toHexString(pixel)})", ratio >= 4.5)
    }

    // Over an all-black picture, a show's shade rests at the minimum floor everywhere.
    @Test
    fun aDarkShowRestsAtTheLightestShade() {
        app.bright = Rect()
        compose.openSaltmarshRadio()

        val shades = compose.settledShades()

        assertEquals(LIGHTEST, shades.title)
        assertEquals(LIGHTEST, shades.words)
        assertEquals(LIGHTEST, shades.episodes)
    }

    // A show without stills still scrolls when an episode tile takes focus at 129% text: a bright spot just above
    // the meta line at rest must be shaded so the meta line keeps 4.5:1 once scrolled into it.
    @Test
    @Config(fontScale = 1.29f)
    fun aShowWithoutStillsAt129TextShadesABrightSpotAboveTheMetaLine() {
        val bright = Rect(120, 340, 600, 385)
        app.bright = bright
        compose.openShowCalled("Harbour Lights")
        val meta = compose.onNode(androidx.compose.ui.test.hasText("season", substring = true), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue("expected bright spot $bright just above meta $meta at rest", meta.top >= bright.bottom)
        val shades = compose.settledShades()
        assertTrue("expected words shade to cover scrolled meta line, got $shades", shades.words!! > OVER_WHITE)

        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN).forEach(compose::press)
        val scrolledMeta = compose.onNode(androidx.compose.ui.test.hasText("season", substring = true), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val measuredScroll = meta.top - scrolledMeta.top
        val allowedRise = dev.octave.tv.title.stage.tileRise(fontScale = 1.29f, stageHeight = 1080f)
        assertTrue(
            "measured scroll $measuredScroll exceeds tileRise $allowedRise",
            measuredScroll <= allowedRise,
        )
        assertTrue(
            "expected meta $scrolledMeta to scroll into bright spot $bright at 129% text",
            scrolledMeta.top < bright.bottom && scrolledMeta.bottom > bright.top,
        )
        val sampleY = ((maxOf(scrolledMeta.top, bright.top.toFloat()) + minOf(scrolledMeta.bottom, bright.bottom.toFloat())) / 2f).toInt()
        val pixel = compose.screen().getPixel(bright.left + 4, sampleY)
        val bgLuminance = dev.octave.tv.title.stage.luminance(dev.octave.tv.title.stage.Rgb.ofPixel(pixel))
        val textLuminance = dev.octave.tv.title.stage.luminance(dev.octave.tv.title.stage.Rgb.of(StandardColors.textPrimary))
        val ratio = (textLuminance + 0.05) / (bgLuminance + 0.05)
        assertTrue("meta line contrast over scrolled bright spot was $ratio (pixel #${Integer.toHexString(pixel)})", ratio >= 4.5)
    }

    // Down to an episode and on to the cast and details before the picture has come: no heavy shade block flashes
    // while waiting, and once the picture arrives and the page returns to rest, its shade is already final.
    @Test
    fun pressesBeforeThePictureComesKeepTheScrimAtItsStrongest() {
        app.gate = CompletableDeferred()
        compose.openSaltmarshRadio()
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN, KEYCODE_DPAD_DOWN).forEach { key ->
            val shades = compose.shadesAfter(key)
            assertTrue("after key $key: $shades", shades.all { it.words == null || minOf(it.title!!, it.words) > SAFE_STRENGTH - ROUNDING })
        }
        app.gate.complete(Unit)
        compose.waitForIdle()
        val up = compose.shadesAfter(KEYCODE_DPAD_UP)
        assertTrue("expected either waiting or final shade on Up: $up", up.first().words == null || up.first().words!! <= SAFE_STRENGTH + ROUNDING)

        compose.mainClock.autoAdvance = true
        assertTrue(compose.settledShades().words!! < SAFE_STRENGTH)
    }

    // The picture comes while an episode has focus and the title has scrolled off the page: it is read where the title
    // rests, so the title is shaded there once focus is back on Play.
    @Test
    fun aPictureThatComesAtAnEpisodeIsReadWhereTheTitleRests() {
        app.gate = CompletableDeferred()
        app.bright = Rect(0, 340, 900, 430)
        compose.openSaltmarshRadio()
        listOf(KEYCODE_DPAD_DOWN, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_DOWN).forEach(compose::press)
        app.gate.complete(Unit)

        val shades = compose.settledShades()

        assertEquals("Episode 1: Back on Air, Watched", compose.focusedName())
        assertTrue("$shades", shades.title!! > LIGHTEST)
    }

    private fun withLongWords(title: Loaded<TitleData>): Loaded<TitleData> {
        val page = ((title as? Loaded.Ready)?.value as? TitleData.Show)?.page ?: return title
        val seasons = page.seasons.map { season ->
            season.copy(episodes = season.episodes.map { it.copy(title = LONG_WORDS, note = LONG_WORDS) })
        }
        return Loaded.Ready(TitleData.Show(page.copy(seasons = seasons)))
    }

    private companion object {
        val LONG_WORDS = "The night the lighthouse called ".repeat(5)
        const val LIGHTEST = 0.4f
        const val BRIGHTER = 30
        const val WORDS = 200

        // Any words that need 4.5:1 over white need at least this much shade.
        const val OVER_WHITE = 0.6f
    }
}
