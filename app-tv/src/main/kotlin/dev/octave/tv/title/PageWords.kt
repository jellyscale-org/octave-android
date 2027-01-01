package dev.octave.tv.title

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import dev.octave.tv.CONTENT_START
import dev.octave.tv.title.stage.WithoutMarks
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.ceil
import kotlin.math.min
import dev.octave.design.R as SharedR

private const val REST_DESCRIPTION_WIDTH = 760
private const val LARGE_DESCRIPTION_WIDTH = 1600

// The title at rest: 112, stepped down where a word is too wide for its column, in two lines at most; 3:1 over the
// picture, as large display type.
private val TITLE_STEPS = listOf(112, 96, 72)
private const val TITLE_LINES = 2
internal const val TITLE_COLUMN = 860
internal const val TITLE_RATIO = 3f
private const val META_SIZE = 26

// The gaps between the words, in canvas pixels, as the boards draw them.
private const val TITLE_TO_FACTS = 24
private const val FACTS_TO_DESCRIPTION = 16

// The title's sizes, its column and the lines its smallest size takes. From 130% it is measured against the wider column
// and keeps the large-text boards' steps, the size the larger text gives it.
private class TitleSizes(val sizes: List<TextUnit>, val column: Int, val lastLines: Int)

@Composable
private fun titleSizes(): TitleSizes {
    if (isLargeText()) return TitleSizes(stageTitleSizes(grows = true), LARGE_WORDS_WIDTH, LAST_STEP_LINES)
    return TitleSizes(stageTitleSizes(TITLE_STEPS), TITLE_COLUMN, TITLE_LINES)
}

// Sets the title at the first of `sizes` that holds it.
private class TitleSetter(
    private val title: String,
    private val measurer: TextMeasurer,
    private val density: Density,
    private val steps: TitleSizes,
) {
    private val width = with(density) { steps.column.tvDp.roundToPx() }

    fun set(sizes: List<TextUnit> = steps.sizes): StageTitleSet =
        stageTitleSet(title, OctaveType.display, measurer, width, sizes, steps.lastLines)

    // As the title is drawn: its lines at their own height, less the face's room round them.
    fun size(set: StageTitleSet): IntSize = with(density) {
        val measured = measurer.measure(title, set.style, maxLines = set.maxLines, constraints = Constraints(maxWidth = width))
        val lines = ceil(measured.lineCount * set.style.fontSize.toPx() * set.style.lineHeight.value).toInt()
        IntSize(measured.size.width, min(measured.size.height, lines))
    }
}

@Composable
private fun rememberTitleSetter(title: String): TitleSetter {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val steps = titleSizes()
    return remember(title, measurer, density, steps.column) { TitleSetter(title, measurer, density, steps) }
}

// How a page sets its title and its description.
internal class SetWords(val title: StageTitleSet, val titleSize: IntSize, val description: SetDescription) {
    val height: Int get() = titleSize.height + description.size.height
}

// How the words are set open, in the `room` over them at rest: the first step that needs no more room than there is,
// the title smaller, then the column wider; with neither, the last, and what lies under the words moves down.
private fun openWords(
    titles: TitleSetter,
    sizes: List<TextUnit>,
    lines: DescriptionSetter,
    rest: SetWords,
    widths: List<Int>,
    room: Int,
): SetWords {
    val smaller = sizes.filter { it.value < rest.title.style.fontSize.value }.map { titles.set(listOf(it)) }
    val narrow = lines.whole(widths.first())
    val steps = (listOf(rest.title) + smaller).map { SetWords(it, titles.size(it), narrow) }
    val wide = SetWords(steps.last().title, steps.last().titleSize, lines.whole(widths.last()))
    return (steps + wide).firstOrNull { it.height - rest.height <= room } ?: wide
}

// How a page whose wide picture carries the title's own lettering prints that title: `printed`, from 0 to 1, is how much
// of it shows, which is none once the picture does. `onPicture`: the picture is there or on its way, not given up on.
internal class TitleLettering(val onPicture: Boolean, val printed: () -> Float)

// The title, the meta line and the description on a title's page, the description opening in place: the title may step
// down and the column widen, to `widest` canvas pixels, to make room for it. `moved` is how far it has opened, 0 to 1.
// Over the title's own `lettering` the column is short: the description takes one line at rest.
@Composable
internal fun PageWords(
    title: String,
    meta: String?,
    rows: PageRows,
    widest: Int,
    moved: () -> Float,
    lettering: TitleLettering? = null,
) {
    val description = rows.description
    val titles = rememberTitleSetter(title)
    val atRest = remember(titles) { titles.set() }
    val note = description.note
    if (note == null) {
        PageHeading(title, meta, atRest, lettering)
        return
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val more = stringResource(SharedR.string.action_more_text)
    val less = stringResource(SharedR.string.action_less_text)
    val lines = remember(note, measurer, density, more, less) { DescriptionSetter(note, measurer, density, more, less) }
    val restWidth = if (isLargeText()) LARGE_DESCRIPTION_WIDTH else REST_DESCRIPTION_WIDTH
    val widths = with(density) { listOf(restWidth, maxOf(restWidth, widest)).map { it.tvDp.roundToPx() } }
    val most = if (lettering == null) DESCRIPTION_LINES else LETTERED_DESCRIPTION_LINES
    val rest = remember(titles, lines, widths, most) {
        SetWords(atRest, titles.size(atRest), lines.atRest(widths.first(), most))
    }
    val cut = rest.description.placeholder != null
    val sizes = if (lettering?.onPicture == true) emptyList() else titleSizes().sizes
    val linesLeft = with(density) { CONTENT_START.tvDp.roundToPx() }
    val open = remember(rest, sizes.isEmpty(), description.room) {
        if (cut) openWords(titles, sizes, lines, rest, widths, description.room) else rest
    }
    SideEffect {
        description.cut = cut
        description.sets(rest, open, linesLeft)
    }

    PageHeading(
        title,
        meta,
        titleOnTheWay(titles, rest.title, open.title, moved),
        lettering,
        Modifier.layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            description.titleGrown = placeable.height - rest.titleSize.height
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        },
    )
    DescriptionText(
        description,
        note,
        rest.description,
        open.description,
        moved,
        onWordFocused = { rows.focused(PageRow.Description) },
        Modifier.padding(top = FACTS_TO_DESCRIPTION.tvDp),
    )
}

// The title as it steps down and back while the description opens and closes.
private fun titleOnTheWay(titles: TitleSetter, rest: StageTitleSet, open: StageTitleSet, moved: () -> Float): StageTitleSet {
    if (rest.style.fontSize == open.style.fontSize) return rest
    return when (val at = moved()) {
        0f -> rest
        1f -> open
        else -> titles.set(listOf(lerp(rest.style.fontSize, open.style.fontSize, at)))
    }
}

// The title as a page at rest sets it, then the meta line, "Drama, Adventure · 2021", where it has any part.
@Composable
internal fun PageHeading(title: String, meta: String?) {
    val titles = rememberTitleSetter(title)
    PageHeading(title, meta, remember(titles) { titles.set() }, lettering = null)
}

@Composable
private fun PageHeading(
    title: String,
    meta: String?,
    set: StageTitleSet,
    lettering: TitleLettering?,
    modifier: Modifier = Modifier,
) {
    val column = titleSizes().column
    if (lettering == null) {
        StageTitle(title, modifier.drawnOnlyWhole(), set, column, TITLE_RATIO)
    } else {
        // It never lies on the picture, so the shade leaves the lettering alone.
        WithoutMarks {
            val place = if (lettering.onPicture) Modifier.takingNoRoom() else Modifier
            StageTitle(title, place.then(modifier).drawnOnlyWhole(), set, column, TITLE_RATIO, lettering.printed)
        }
    }
    if (meta == null) return
    OctaveText(
        meta,
        OctaveType.meta.copy(fontSize = (META_SIZE / 2f).sp).unhyphenated(),
        Modifier
            .padding(top = TITLE_TO_FACTS.tvDp)
            .drawnOnlyWhole(),
        OctaveColors.textPrimary,
    )
}

// Drawn above where it stands, as if it were not there: nothing moves, and nothing is shaded, for it.
private fun Modifier.takingNoRoom(): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, 0) { placeable.place(0, -placeable.height) }
}

// Room for the description while a film's page loads: two empty lines, as a TMDB synopsis nearly always fills both.
@Composable
internal fun DescriptionRoom() {
    OctaveText(
        "\n",
        DescriptionStyle,
        Modifier.padding(top = FACTS_TO_DESCRIPTION.tvDp).clearAndSetSemantics {},
        maxLines = DESCRIPTION_LINES,
    )
}

// The genres as plain words, "Drama, Adventure"; none where there are none.
internal fun genreWords(genres: List<String>?): String? = genres?.takeIf { it.isNotEmpty() }?.joinToString(", ")

// The meta line's parts, joined with their separators; none where it has no part.
@Composable
internal fun metaLine(parts: List<String>): String? = parts.reduceOrNull { first, rest -> factPair(first, rest) }

// TMDB's words, which break only between words: never hyphenated.
internal fun TextStyle.unhyphenated(): TextStyle = copy(hyphens = Hyphens.None)
