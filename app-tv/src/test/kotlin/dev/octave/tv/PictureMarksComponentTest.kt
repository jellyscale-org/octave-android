package dev.octave.tv

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import dev.octave.catalog.PictureMark
import dev.octave.contract.DeviceStatement
import dev.octave.playback.PictureLimit
import dev.octave.tv.library.Library
import dev.octave.tv.library.LocalPictureMarks
import dev.octave.tv.library.PictureContext
import dev.octave.tv.library.PictureMarks
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.sample.SampleEpisodeFacts
import dev.octave.tv.settings.LocalPictureLimit
import dev.octave.tv.title.EpisodeTileFace
import dev.octave.tv.title.StillCardFace
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveTheme
import dev.octave.tv.ui.theme.OctaveType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class PictureMarksComponentTest {
    @get:Rule
    val compose = createComposeRule()

    private fun marksWith(answers: Map<String, PictureMark?>, limit: () -> PictureLimit? = { null }): PictureMarks {
        val library = object : Library by SampleLibrary {
            override suspend fun pictureContext() =
                PictureContext(DeviceStatement(delivery = listOf("file")), "eng", null)

            override fun unconvertedPictures(titleIds: List<String>, context: PictureContext) = answers
        }
        return PictureMarks(library, limit, Dispatchers.Unconfined)
    }

    @Test
    fun episodeTileShowsMarkAfterRunningTimeOnlyWhenReadyAndUnwatched() {
        val marks = marksWith(
            mapOf("ep-1" to PictureMark.FourKHdr, "ep-2" to PictureMark.FourK, "ep-3" to PictureMark.DolbyVision),
        )
        runBlocking { marks.request(listOf("ep-1", "ep-2", "ep-3"), mutableSetOf()) }

        val ready = SampleEpisodeFacts(1, "Pilot", minutes = 51, note = null, still = null, id = "ep-1", ready = true)
        val watched = SampleEpisodeFacts(2, "Two", minutes = 50, note = null, still = null, id = "ep-2", watched = true, ready = true)
        val notReady = SampleEpisodeFacts(3, "Three", minutes = 48, note = null, still = null, id = "ep-3", ready = false)

        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                CompositionLocalProvider(LocalPictureMarks provides marks, LocalPictureLimit provides { null }) {
                    Column {
                        EpisodeTileFace(ready, watched = false, focused = false)
                        EpisodeTileFace(watched, watched = true, focused = false)
                        EpisodeTileFace(notReady, watched = false, focused = false)
                    }
                }
            }
        }
        compose.onNode(hasText("51 min · 4K\u00A0HDR")).assertIsDisplayed()
        compose.onNode(hasText("Watched")).assertIsDisplayed()
        compose.onNode(hasText("Not ready yet")).assertIsDisplayed()
    }

    @Test
    fun settingPictureLimitHidesEpisodeMarksImmediatelyAndClearingItBringsThemBack() {
        var limit by mutableStateOf<PictureLimit?>(null)
        val marks = marksWith(mapOf("ep-1" to PictureMark.FourKDolbyVision)) { limit }
        runBlocking { marks.request(listOf("ep-1"), mutableSetOf()) }
        val episode = SampleEpisodeFacts(1, "Pilot", minutes = 51, note = null, still = null, id = "ep-1", ready = true)

        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                CompositionLocalProvider(LocalPictureMarks provides marks, LocalPictureLimit provides { limit }) {
                    EpisodeTileFace(episode, watched = false, focused = false)
                }
            }
        }
        compose.onNode(hasText("51 min · 4K\u00A0Dolby\u00A0Vision")).assertIsDisplayed()

        compose.runOnIdle { limit = PictureLimit.UpTo720 }
        compose.onNode(hasText("51 min")).assertIsDisplayed()
        compose.onNode(hasText("Dolby", substring = true)).assertDoesNotExist()

        compose.runOnIdle { limit = null }
        compose.onNode(hasText("51 min · 4K\u00A0Dolby\u00A0Vision")).assertIsDisplayed()
    }

    @Test
    fun lateMarkFadesInOnSameLineAndStaysOutWhenItWouldWrap() {
        val marks = marksWith(mapOf("film-1" to PictureMark.FourKDolbyVision))
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                CompositionLocalProvider(LocalPictureMarks provides marks, LocalPictureLimit provides { null }) {
                    Column {
                        MarkedMetaText(
                            markId = "film-1",
                            base = "Film · 2023",
                            style = OctaveType.meta,
                            color = OctaveColors.textPrimary,
                            maxWidthPx = 800,
                        )
                        MarkedMetaText(
                            markId = "film-1",
                            base = "Film · 2023",
                            style = OctaveType.meta,
                            color = OctaveColors.textPrimary,
                            maxWidthPx = 120,
                        )
                    }
                }
            }
        }
        // Initially no mark on either line.
        compose.onNode(hasText("Dolby", substring = true)).assertDoesNotExist()

        runBlocking { marks.request(listOf("film-1"), mutableSetOf()) }
        compose.waitForIdle()

        // Wide line displays the late mark on the same line; narrow line keeps it out so nothing wraps or moves.
        compose.onNode(hasText("Film · 2023 · 4K\u00A0Dolby\u00A0Vision")).assertIsDisplayed()
        compose.onNode(hasText("Film · 2023")).assertIsDisplayed()
    }

    @Test
    fun knownMarkOnEpisodeBreaksBeforeMarkWithoutCuttingOffAtLargeText() {
        val marks = marksWith(mapOf("ep-long" to PictureMark.FourKDolbyVision))
        runBlocking { marks.request(listOf("ep-long"), mutableSetOf()) }
        val episode = SampleEpisodeFacts(
            1,
            "Pilot",
            minutes = 95,
            note = null,
            still = null,
            id = "ep-long",
            ready = true,
        )

        compose.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(baseDensity.density, fontScale = 2.0f),
                LocalPictureMarks provides marks,
                LocalPictureLimit provides { null },
            ) {
                OctaveTheme(higherContrast = false, reducedMotion = false) {
                    StillCardFace(episode, watched = false, focused = false)
                }
            }
        }

        val fullText = "1 h 35 min · 4K\u00A0Dolby\u00A0Vision"
        val node = compose.onNode(hasText(fullText))
        node.assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        node.fetchSemanticsNode().config.forEach { (key, value) ->
            if (key.name == "GetTextLayoutResult") {
                @Suppress("UNCHECKED_CAST")
                val action = value as androidx.compose.ui.semantics.AccessibilityAction<(MutableList<TextLayoutResult>) -> Boolean>
                action.action?.invoke(layouts)
            }
        }
        val layout = layouts.firstOrNull()
        assertNotNull(layout)
        assertTrue(
            "Expected wrapped line, got ${layout!!.lineCount} (w=${layout.size.width}, lr=${layout.getLineRight(0)}, maxW=${layout.layoutInput.constraints.maxWidth})",
            layout.lineCount >= 2,
        )
        val lastLineStart = layout.getLineStart(layout.lineCount - 1)
        val lastLineEnd = layout.getLineEnd(layout.lineCount - 1)
        assertTrue(fullText.substring(lastLineStart, lastLineEnd).contains("4K\u00A0Dolby\u00A0Vision"))
        assertFalse(layout.hasVisualOverflow)
    }
}
