package dev.octave.tv

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.unit.Density
import dev.octave.tv.home.ContinueCardActions
import dev.octave.tv.home.HOLD_SELECT_MS
import dev.octave.tv.home.HomeScreen
import dev.octave.tv.home.HomeState
import dev.octave.tv.library.Loaded
import dev.octave.tv.sample.SampleHomeData
import dev.octave.tv.sample.SampleRow
import dev.octave.tv.ui.theme.OctaveTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import dev.octave.design.R as SharedR

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P, application = TestOctaveApp::class)
class ContinueCardMenuLargeTextTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun largeTextContinueRowHasHoldMenuAndCustomActions() {
        val cwRow = SampleRow(SharedR.string.heading_continue_watching, wide = true, cards = SampleHomeData.continuing.take(2))
        val home = HomeState.of(listOf(cwRow), lead = null).apply {
            topRow = 0
            hasFocus = true
        }
        val actions = ContinueCardActions(
            onMarkWatched = { Loaded.Ready(Unit) },
            onRemove = { Loaded.Ready(Unit) },
        )

        rule.setContent {
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.5f)) {
                OctaveTheme(higherContrast = false, reducedMotion = true) {
                    HomeScreen(home = home, onOpen = { _, _, _ -> }, onPlay = {}, continueActions = actions)
                }
            }
        }
        rule.waitForIdle()

        val customActions = rule.onNode(isFocused()).fetchSemanticsNode().config[SemanticsActions.CustomActions]
        assertEquals(
            listOf("Details", "Mark episode 4 as watched", "Remove from Continue watching"),
            customActions.map { it.label },
        )

        rule.onNode(isFocused()).performKeyInput {
            keyDown(Key.DirectionCenter)
            advanceEventTime(HOLD_SELECT_MS + 100L)
        }
        rule.mainClock.advanceTimeBy(HOLD_SELECT_MS + 100L)
        rule.waitForIdle()
        rule.onNode(hasText("Remove from Continue watching")).assertIsDisplayed()
        rule.onNode(hasText("Details")).assertIsDisplayed()
        rule.onRoot().performKeyInput { keyUp(Key.DirectionCenter) }
        rule.waitForIdle()
        rule.onNode(hasText("Details")).assertIsDisplayed()
    }
}
