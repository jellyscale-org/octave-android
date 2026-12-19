package dev.octave.tv.ui.theme

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val geist = FontFamily(
    Font(SharedR.font.geist_regular, FontWeight.Normal),
    Font(SharedR.font.geist_semibold, FontWeight.SemiBold),
    Font(SharedR.font.geist_bold, FontWeight.Bold),
)

private val geistSerif = FontFamily(Font(SharedR.font.geist_serif_regular, FontWeight.Normal))

// Geist's serifed I, so I, l and 1 always differ.
private const val GEIST_FEATURES = "ss05"

// Resume's name in canvas pixels, which the design tokens do not carry.
private const val RESUME_NAME = 30
private const val KEY_LETTER = 30

// Token sizes are canvas pixels: half an sp on Android TV.
private fun role(family: FontFamily, size: Int, lineHeight: Double, weight: Int, letterSpacing: Number) = TextStyle(
    fontFamily = family,
    fontWeight = FontWeight(weight),
    fontSize = (size / 2f).sp,
    lineHeight = lineHeight.em,
    letterSpacing = (letterSpacing.toFloat() / 2).sp,
    fontFeatureSettings = if (family == geist) GEIST_FEATURES else null,
    // Words break only between words, a word too long for its line hyphenated.
    hyphens = Hyphens.Auto,
    lineBreak = LineBreak.Paragraph,
    // The words centred in each line, as on the web.
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

object OctaveType {
    // The title of a film or show on a stage, the largest it is set.
    val hero = role(
        geistSerif,
        Tokens.sysTypeHeroFontSize,
        Tokens.sysTypeHeroLineHeight,
        Tokens.sysTypeHeroFontWeight,
        Tokens.sysTypeHeroLetterSpacing,
    )

    // The title on a title's stage.
    val display = role(
        geistSerif,
        Tokens.sysTypeDisplayFontSize,
        Tokens.sysTypeDisplayLineHeight,
        Tokens.sysTypeDisplayFontWeight,
        Tokens.sysTypeDisplayLetterSpacing,
    )

    // Only the title of a film or show set large.
    val title = role(
        geistSerif,
        Tokens.sysTypeTitleFontSize,
        Tokens.sysTypeTitleLineHeight,
        Tokens.sysTypeTitleFontWeight,
        Tokens.sysTypeTitleLetterSpacing,
    )
    val heading = role(
        geist,
        Tokens.sysTypeHeadingFontSize,
        Tokens.sysTypeHeadingLineHeight,
        Tokens.sysTypeHeadingFontWeight,
        Tokens.sysTypeHeadingLetterSpacing,
    )
    val subheading = role(
        geist,
        Tokens.sysTypeSubheadingFontSize,
        Tokens.sysTypeSubheadingLineHeight,
        Tokens.sysTypeSubheadingFontWeight,
        Tokens.sysTypeSubheadingLetterSpacing,
    )
    val cardTitle = role(
        geist,
        Tokens.sysTypeCardTitleFontSize,
        Tokens.sysTypeCardTitleLineHeight,
        Tokens.sysTypeCardTitleFontWeight,
        Tokens.sysTypeCardTitleLetterSpacing,
    )
    val numeral = role(
        geist,
        Tokens.sysTypeNumeralFontSize,
        Tokens.sysTypeNumeralLineHeight,
        Tokens.sysTypeNumeralFontWeight,
        Tokens.sysTypeNumeralLetterSpacing,
    )
    val lead = role(
        geist,
        Tokens.sysTypeLeadFontSize,
        Tokens.sysTypeLeadLineHeight,
        Tokens.sysTypeLeadFontWeight,
        Tokens.sysTypeLeadLetterSpacing,
    )
    val body = role(
        geist,
        Tokens.sysTypeBodyFontSize,
        Tokens.sysTypeBodyLineHeight,
        Tokens.sysTypeBodyFontWeight,
        Tokens.sysTypeBodyLetterSpacing,
    )
    val note = role(
        geist,
        Tokens.sysTypeNoteFontSize,
        Tokens.sysTypeNoteLineHeight,
        Tokens.sysTypeNoteFontWeight,
        Tokens.sysTypeNoteLetterSpacing,
    )
    val label = role(
        geist,
        Tokens.sysTypeLabelFontSize,
        Tokens.sysTypeLabelLineHeight,
        Tokens.sysTypeLabelFontWeight,
        Tokens.sysTypeLabelLetterSpacing,
    )
    // Resume's (or Play's) name on a title's play button: the design's own role, larger than a button's words.
    val resume = label.copy(fontSize = (RESUME_NAME / 2f).sp)
    // A letter or digit on Search's keyboard: the design's own role, larger than a button's words.
    val key = label.copy(fontSize = (KEY_LETTER / 2f).sp)
    val meta = role(
        geist,
        Tokens.sysTypeMetaFontSize,
        Tokens.sysTypeMetaLineHeight,
        Tokens.sysTypeMetaFontWeight,
        Tokens.sysTypeMetaLetterSpacing,
    )

    // Times and clock times, whose digits must not shift as they change.
    val time = meta.copy(fontFeatureSettings = "$GEIST_FEATURES, tnum")
}

// A serif title role set at `size` canvas pixels, `lineHeight` to the size, its letter spacing kept in proportion,
// and broken only between words: a long title steps down to a smaller size rather than splitting a word.
fun TextStyle.atTitleSize(size: Int, lineHeight: Float): TextStyle = atTitleSize((size / 2f).sp, lineHeight)

// The same at a size given as a text unit, as one that grows in step with the device's text size.
fun TextStyle.atTitleSize(size: TextUnit, lineHeight: Float): TextStyle = copy(
    fontSize = size,
    letterSpacing = letterSpacing * (size.value / fontSize.value),
    lineHeight = lineHeight.em,
    hyphens = Hyphens.None,
)
