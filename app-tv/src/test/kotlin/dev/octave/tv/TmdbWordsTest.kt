package dev.octave.tv

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import dev.octave.tv.title.PageHeading
import dev.octave.tv.title.PageRows
import dev.octave.tv.title.PageWords
import dev.octave.tv.title.stage.PageShade
import dev.octave.tv.ui.theme.OctaveTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

// TMDB's words on a title's page break only between words, never hyphenated or split inside a word, however long the
// words are.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = TV_1080P)
class TmdbWordsTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theDescriptionBreaksOnlyBetweenWords() {
        val rows = PageRows(KeyGate(), LONG_WORDS, facts = null, PageShade(), own = { emptyList() }, focusOwn = {}, focusedIsGone = { false })
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                Column { PageWords("Glasshouse", meta = null, rows, widest = 1160, moved = { 0f }) }
            }
        }

        assertBreaksOnlyBetweenWords(layoutOf(LONG_WORDS))
    }

    @Test
    fun theMetaLinesGenresBreakOnlyBetweenWords() {
        compose.setContent {
            OctaveTheme(higherContrast = false, reducedMotion = false) {
                Column { PageHeading("Glasshouse", LONG_WORDS) }
            }
        }

        assertBreaksOnlyBetweenWords(layoutOf(LONG_WORDS))
    }

    private fun layoutOf(text: String): TextLayoutResult = compose.onNode(hasText(text)).textLayout()

    private companion object {
        const val LONG_WORDS = "Incomprehensibilities internationalization counterrevolutionaries " +
            "uncharacteristically electroencephalographic institutionalization incontrovertibility " +
            "disproportionately"
    }
}

internal fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
    val layouts = mutableListOf<TextLayoutResult>()
    fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    return layouts.single()
}

internal fun assertBreaksOnlyBetweenWords(layout: TextLayoutResult) {
    val text = layout.layoutInput.text.text
    assertTrue("the words fit one line, so nothing is tested", layout.lineCount > 1)
    (0 until layout.lineCount - 1).forEach { line ->
        val end = layout.getLineEnd(line)
        assertTrue(
            "line ${line + 1} ends inside a word: \"${text.substring(layout.getLineStart(line), end)}\"",
            text[end - 1].isWhitespace() || text[end].isWhitespace(),
        )
    }
}
