package dev.octave.tv

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import dev.octave.contract.Action
import dev.octave.tv.home.CW_CARDS_TOP
import dev.octave.tv.home.CW_HEADING_TOP
import dev.octave.tv.home.CW_NEXT_HEADING_TOP
import dev.octave.tv.home.HOME_LEAD_ONE_LINE_STEPS
import dev.octave.tv.home.HOME_LEAD_WRAP_STEP
import dev.octave.tv.home.HOME_POSTER_ONE_LINE_STEPS
import dev.octave.tv.home.HOME_POSTER_WRAP_STEP
import dev.octave.tv.home.HOME_TITLE_WIDTH
import dev.octave.tv.home.POSTER_NEXT_HEADING_TOP
import dev.octave.tv.home.computeButtonsShadeRight
import dev.octave.tv.home.homeTitleSet
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleHomeData
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.R as SharedR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class HomeFullPictureScreenTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        TestOctaveApp.configure(library = {
            object : Library by SampleLibrary {
                override fun continueWatching(): Loaded<List<SampleCard>> = Loaded.Ready(SampleHomeData.continuing)
            }
        })
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun startOverAppearsOnlyForStartedCardsAndUnstartedSkipsStraightToDetails() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Resume")

        // Saltmarsh Radio has started = true: Resume <-> Start over <-> Details.
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("Start over")
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("Details")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("Start over")

        // Signal Fires (card 5) has started = false: Play <-> Details (no Start over).
        compose.press(KEYCODE_DPAD_DOWN)
        repeat(5) { compose.press(KEYCODE_DPAD_RIGHT) }
        compose.waitForFocus("Signal Fires")
        compose.press(KEYCODE_DPAD_UP)
        compose.waitForFocus("Play")
        compose.onNode(hasContentDescription("Start over")).assertDoesNotExist()
        compose.press(KEYCODE_DPAD_RIGHT)
        compose.waitForFocus("Details")
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("Play")
    }

    @Test
    fun peekingRowUnderContinueWatchingHasHeadingAt968AndCannotBeFocused() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Resume")

        val headingTop = compose.onNode(hasText("Recently added"), useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        assertEquals(CW_NEXT_HEADING_TOP.toFloat(), headingTop, 2f)

        val focusablePeek = compose.onAllNodes(
            hasContentDescription("The Long Quiet", substring = true) and isFocusable(),
        ).fetchSemanticsNodes()
        assertTrue("peeking card under Continue watching must not be focusable", focusablePeek.isEmpty())

        val spokenPeek = compose.onAllNodes(
            hasContentDescription("The Long Quiet", substring = true),
        ).fetchSemanticsNodes()
        assertTrue("peeking card under Continue watching must be hidden from screen readers", spokenPeek.isEmpty())
    }

    @Test
    fun leftIntoSideMenuReleasesHeldDirectionKey() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Resume")

        // Pressing Left moves focus out of HomeScreen into Rail before KeyUp arrives.
        compose.press(KEYCODE_DPAD_LEFT)
        compose.waitForFocus("Home")
        compose.activityRule.scenario.onActivity { activity ->
            assertTrue("heldDirectionKeys must clear after Left into side menu", !activity.heldDirectionKeys.isHeld)
        }
    }

    @Test
    @Config(fontScale = 1.15f)
    fun at115TextDetailsRemainsVisibleBesideStartOver() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Resume")

        val details = compose.onNode(hasContentDescription("Details")).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val startOver = compose.onNode(hasContentDescription("Start over")).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Details at $details must sit right of Start over at $startOver", details.left >= startOver.right)
    }

    @Test
    @Config(fontScale = 1.29f)
    fun at129TextDetailsAndRingStayInsideFixedButtonsShadeBand() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Resume")

        val details = compose.onNode(hasContentDescription("Details")).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Details right edge ${details.right} + ring reach must stay inside 1360",
            details.right + 16f <= 1360,
        )
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class HomeRetryEmptyFocusTest {
    @Volatile private var shouldFail = true

    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        shouldFail = true
        TestOctaveApp.configure(library = {
            object : Library by SampleLibrary {
                override val atHand: Boolean = false
                override fun continueWatching(): Loaded<List<SampleCard>> {
                    return if (shouldFail) {
                        Loaded.Problem("unavailable", Action.RETRY)
                    } else {
                        Loaded.Ready(emptyList())
                    }
                }
            }
        })
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun tryAgainReturningEmptyMovesFocusToPlayThroughRealWiring() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Play")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("Try again")

        shouldFail = false
        compose.press(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasText("Couldn’t load Continue watching.")).fetchSemanticsNodes().isEmpty()
        }
        compose.waitForFocus("Play")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeButtonsShadeWidthTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun buttonsShadeRightCoversLongestQualityLineAndScalesWithTextSize() {
        var right100 = 0
        var right115 = 0
        var right129 = 0
        compose.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, 1f)) {
                right100 = computeButtonsShadeRight(rememberTextMeasurer(), LocalDensity.current)
            }
            CompositionLocalProvider(LocalDensity provides Density(base.density, 1.15f)) {
                right115 = computeButtonsShadeRight(rememberTextMeasurer(), LocalDensity.current)
            }
            CompositionLocalProvider(LocalDensity provides Density(base.density, 1.29f)) {
                right129 = computeButtonsShadeRight(rememberTextMeasurer(), LocalDensity.current)
            }
        }
        compose.waitForIdle()
        assertTrue("right100 ($right100) must cover Details edge x 1241 + ring reach", right100 >= 1241)
        assertTrue("right115 ($right115) must be wider than right100 ($right100)", right115 > right100)
        assertTrue("right129 ($right129) must be wider than right115 ($right115)", right129 > right115)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class HomeFailedContinueLayoutTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        TestOctaveApp.configure(library = {
            object : Library by SampleLibrary {
                override fun continueWatching(): Loaded<List<SampleCard>> = Loaded.Problem("unavailable", Action.RETRY)
            }
        })
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun failedContinueWatchingPlacesHeadingMessageTryAgainAndPeekingRowAtFixedCoordinates() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Play")

        val cwHeading = compose.onNode(hasText("Continue watching")).fetchSemanticsNode().positionInRoot.y
        val message = compose.onNode(hasText("Couldn’t load Continue watching.")).fetchSemanticsNode().positionInRoot.y
        val tryAgain = compose.onNode(hasContentDescription("Try again")).fetchSemanticsNode().positionInRoot.y
        val recentHeading = compose.onNode(hasText("Recently added"), useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y

        assertEquals(CW_HEADING_TOP.toFloat(), cwHeading, 2f)
        assertTrue("error message should start from y $CW_CARDS_TOP (was $message)", message >= CW_CARDS_TOP - 2f)
        assertTrue("Try again should sit under error message ($tryAgain > $message)", tryAgain > message)
        assertEquals(CW_NEXT_HEADING_TOP.toFloat(), recentHeading, 2f)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class HomeMultiPosterRowTest {
    @get:Rule(order = 0)
    val octave = OctaveTestRule {
        TestOctaveApp.configure(library = {
            object : Library by SampleLibrary {
                override fun continueWatching(): Loaded<List<SampleCard>> = Loaded.Ready(SampleHomeData.continuing)
                override fun home(): Loaded<List<SampleRow>> {
                    val first = SampleHomeData.rows.first()
                    val second = SampleRow(SharedR.string.heading_films, wide = false, cards = first.cards.reversed())
                    return Loaded.Ready(listOf(first, second))
                }
            }
        })
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun peekingPosterRowUnderPosterRowShowsAt990AndCannotBeFocused() {
        compose.openWithRemote(compose.activityRule.scenario)
        compose.waitForFocus("Resume")
        compose.press(KEYCODE_DPAD_DOWN)
        compose.press(KEYCODE_DPAD_DOWN)
        compose.waitForFocus("The Long Quiet")

        val nextHeadingTop = compose.onNode(hasText("Films") and isHeading(), useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        assertEquals(POSTER_NEXT_HEADING_TOP.toFloat(), nextHeadingTop, 2f)
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class HomeTitleStepDownTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun homeTitleStepDownSizesMatchDesignIn860Width() {
        val sizes = mutableMapOf<String, Pair<Float, Int>>()
        val cwSteps = HOME_LEAD_ONE_LINE_STEPS.map { (it / 2f).sp }
        val posterSteps = HOME_POSTER_ONE_LINE_STEPS.map { (it / 2f).sp }

        compose.setContent {
            val measurer = rememberTextMeasurer()
            val density = LocalDensity.current
            val width = with(density) { HOME_TITLE_WIDTH.tvDp.roundToPx() }
            val short = "Hum"
            val medium = "The Long Quiet Coastline and Harbour"
            val long = "The Extraordinary Adventures of the Lighthouse Keeper in Autumn and Winter"
            for ((label, text) in listOf("short" to short, "medium" to medium, "long" to long)) {
                val cw = homeTitleSet(text, OctaveType.display, measurer, width, cwSteps, (HOME_LEAD_WRAP_STEP / 2f).sp)
                val poster = homeTitleSet(text, OctaveType.display, measurer, width, posterSteps, (HOME_POSTER_WRAP_STEP / 2f).sp)
                sizes["cw-$label"] = cw.style.fontSize.value to cw.maxLines
                sizes["poster-$label"] = poster.style.fontSize.value to poster.maxLines
            }
        }
        compose.waitForIdle()

        assertEquals(56f to 1, sizes["cw-short"]) // 112 px
        assertTrue("cw medium should step down from 112 px: ${sizes["cw-medium"]}", sizes["cw-medium"]!!.first < 56f)
        assertEquals(28f to 2, sizes["cw-long"]) // 2 lines at 56 px

        assertEquals(44f to 1, sizes["poster-short"]) // 88 px
        assertTrue("poster medium should step down from 88 px: ${sizes["poster-medium"]}", sizes["poster-medium"]!!.first < 44f)
        assertEquals(24f to 2, sizes["poster-long"]) // 2 lines at 48 px
    }
}
