package dev.octave.tv.grid

import android.content.Context
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.ui.theme.OctaveType
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// The plate and the grid above the default text size, measured on their own: the note gives lines back one at a time
// while the focused row's captions fit, and at three the plate gives way rather than keeping three-quarter posters
// whose captions pass the safe area.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class GridFitTest {
    private val density = Density(density = 2f, fontScale = 1.29f)
    private val measurer = TextMeasurer(
        createFontFamilyResolver(ApplicationProvider.getApplicationContext<Context>()),
        LocaleList.current,
        density,
        LayoutDirection.Ltr,
    )
    // Words long enough that four note lines pass the picture's foot while three stay under it, so each step shows.
    private val words = PlateWords(
        summary = "39 films. Sort: Title, A to Z. Nine Winters North is one of the films in progress here.",
        title = "Nine Winters North",
        facts = "2021 · 2 h 28 min",
        note = "A surveyor sent to map an Arctic coastline loses her team, her bearings and nearly her mind over a " +
            "single impossible winter. Told in letters she never sends.",
    )
    private val captions = listOf(
        Caption("The Cartographer’s Daughter", "2016 · 2 h 11 min", OctaveType.meta, 1, hasPlace = false),
    )

    @Test
    fun theNoteGivesLinesBackAtThreeQuartersBeforeThePlateGivesWay() {
        val atEveryFoot = (1600 downTo 400 step 4).map { foot -> fit(foot)?.noteLines }

        assertEquals(listOf(5, 4, 3, null), atEveryFoot.distinct())
    }

    private fun fit(foot: Int): GridFit? = fitPlateAndGrid(
        measurer = measurer,
        density = density,
        words = words,
        captions = captions,
        captionLines = 3,
        plateMinHeight = 379,
        gapAboveGrid = 24,
        safeFoot = foot,
    )
}
