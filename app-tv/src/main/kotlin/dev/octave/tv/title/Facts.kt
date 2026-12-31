package dev.octave.tv.title

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.octave.tv.R
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.PictureState
import dev.octave.tv.pictures.rememberPictureState
import dev.octave.tv.sample.SampleFacts
import dev.octave.tv.sample.SamplePerson
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.tvDp
import java.util.Locale
import kotlin.math.roundToInt
import dev.octave.design.R as SharedR

// The quiet fills and edges the facts sit in, as shares of the text tone over the title's own ground.
private const val PERSON_FILL = 0.08f
private const val EDGE_TONE = 0.14f
private const val STRIP_LINE_TONE = 0.10f
private const val MONOGRAM_FILL = 0.12f

// Sizes in canvas pixels at the default text size.
private const val EDGE = 1
private const val PILL_GAP = 12
private const val PERSON_DISC = 48
private const val PERSON_PADDING_START = 8
private const val PERSON_PADDING_END = 24
private const val PERSON_PADDING_Y = 8
private const val PERSON_GAP = 16
private const val PORTRAIT = 140
private const val PORTRAIT_COLUMN = 180
private const val PORTRAIT_GAP = 28
private const val PORTRAIT_TO_NAME = 14
private const val PORTRAIT_INITIALS = 40
private const val HEADING_GAP = 24
private const val STRIP_COLUMN_GAP = 56
private const val STRIP_LABEL_GAP = 8

// "Cast & Crew", or "Cast" where nobody is named for directing it, then each person: a portrait over their name and
// credit where the server has a photo of anyone, else a quiet pill with their initials. Nobody takes focus: there is
// no person page.
@Composable
internal fun CastAndCrew(people: List<SamplePerson>, modifier: Modifier = Modifier) {
    val crew = people.any { it.directs || it.creates }
    val heading = if (crew) stringResource(SharedR.string.heading_cast_and_crew) else stringResource(R.string.heading_cast)
    Column(modifier) {
        OctaveText(
            heading,
            OctaveType.label.copy(fontSize = (HEADING_SIZE / 2f).sp),
            Modifier
                .padding(bottom = HEADING_GAP.tvDp)
                .semantics { heading() }
                .drawnOnlyWhole(),
        )
        if (people.any { it.photo != null }) Portraits(people) else PersonPills(people)
    }
}

@Composable
private fun PersonPills(people: List<SamplePerson>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(PERSON_GAP.tvDp),
        verticalArrangement = Arrangement.spacedBy(PERSON_GAP.tvDp),
    ) {
        people.forEach { person -> PersonPill(person) }
    }
}

// The initials in a small disc, the name, and "Director" where they directed it.
@Composable
private fun PersonPill(person: SamplePerson) {
    Row(
        Modifier
            .drawnOnlyWhole()
            .background(OctaveColors.textPrimary.copy(alpha = PERSON_FILL), CircleShape)
            .border(EDGE.tvDp, OctaveColors.textPrimary.copy(alpha = EDGE_TONE), CircleShape)
            .padding(start = PERSON_PADDING_START.tvDp, end = PERSON_PADDING_END.tvDp, top = PERSON_PADDING_Y.tvDp, bottom = PERSON_PADDING_Y.tvDp),
        horizontalArrangement = Arrangement.spacedBy(PILL_GAP.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Monogram(
            person.name,
            OctaveType.meta,
            OctaveColors.textSecondary,
            Modifier.size(PERSON_DISC.tvDp).background(OctaveColors.textPrimary.copy(alpha = MONOGRAM_FILL), CircleShape),
        )
        OctaveText(person.name, OctaveType.meta.copy(fontWeight = FontWeight.SemiBold).unhyphenated())
        when {
            person.directs -> OctaveText(stringResource(R.string.fact_director), OctaveType.meta, color = OctaveColors.textSecondary)
            person.creates -> OctaveText(stringResource(R.string.fact_creator), OctaveType.meta, color = OctaveColors.textSecondary)
        }
    }
}

// One row of the people who fit whole, in columns that grow with the text.
@Composable
private fun Portraits(people: List<SamplePerson>) {
    val column = (PORTRAIT_COLUMN * maxOf(1f, LocalDensity.current.fontScale)).roundToInt()
    val fit = (CAST_WIDTH + PORTRAIT_GAP) / (column + PORTRAIT_GAP)
    Row(horizontalArrangement = Arrangement.spacedBy(PORTRAIT_GAP.tvDp)) {
        people.take(fit).forEach { person -> Portrait(person, column) }
    }
}

// A round portrait, or the initials where there is no photo or it can't be shown, over the name and the credit.
@Composable
private fun Portrait(person: SamplePerson, width: Int) {
    Column(
        Modifier
            .width(width.tvDp)
            .drawnOnlyWhole(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PortraitPicture(person)
        OctaveText(
            person.name,
            OctaveType.meta.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center).unhyphenated(),
            Modifier.padding(top = PORTRAIT_TO_NAME.tvDp),
        )
        credit(person)?.let {
            OctaveText(it, OctaveType.meta.copy(textAlign = TextAlign.Center).unhyphenated(), color = OctaveColors.textSecondary)
        }
    }
}

@Composable
private fun PortraitPicture(person: SamplePerson) {
    val pixels = with(LocalDensity.current) { PORTRAIT.tvDp.roundToPx() }
    val state = rememberPictureState(person.photo?.let { DrawnPicture(it, pixels, pixels) })
    val round = Modifier
        .size(PORTRAIT.tvDp)
        .clip(CircleShape)
        .border(EDGE.tvDp, OctaveColors.textPrimary.copy(alpha = EDGE_TONE), CircleShape)
    when (state) {
        is PictureState.Shown -> Image(state.picture, null, round, contentScale = ContentScale.Crop)
        PictureState.Loading -> Box(round.background(OctaveColors.placeholder))
        PictureState.Missing -> Monogram(
            person.name,
            OctaveType.meta.copy(fontSize = (PORTRAIT_INITIALS / 2f).sp, fontWeight = FontWeight.SemiBold),
            OctaveColors.textPrimary,
            round.background(OctaveColors.surfaceControl),
        )
    }
}

// "Director" for whoever directed it, else their roles, such as a character's name.
@Composable
private fun credit(person: SamplePerson): String? {
    if (person.directs) return stringResource(R.string.fact_director)
    if (person.creates) return stringResource(R.string.fact_creator)
    return person.roles.joinToString(", ").takeIf { it.isNotEmpty() }
}

// Up to two initials in a disc, which a screen reader passes over: the name is beside it.
@Composable
private fun Monogram(name: String, type: TextStyle, color: Color, disc: Modifier) {
    Box(disc.clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        // The disc keeps its size at large text, so the initials do too, whole inside it; the name beside it grows.
        val size = with(LocalDensity.current) { type.fontSize.value.dp.toSp() }
        val style = type.copy(fontSize = size, lineHeight = 1.em)
        TightText(initials(name, LocalConfiguration.current.locales[0]), style, color = color)
    }
}

// The first letter of the name's first two words: "Ingrid Hale" is "IH".
internal fun initials(name: String, locale: Locale): String = name.split(' ')
    .filter { it.isNotEmpty() }
    .take(2)
    .joinToString("") { word -> String(Character.toChars(word.codePointAt(0))).uppercase(locale) }

// "Directed by" and "Studio" in muted text over their values, side by side between hairlines, each only where
// reported; nothing where neither is.
@Composable
internal fun DetailsStrip(facts: SampleFacts, modifier: Modifier = Modifier) {
    val locale = LocalConfiguration.current.locales[0]
    val columns = stripColumns(facts, locale)
    if (columns.isEmpty()) return
    Row(modifier.height(IntrinsicSize.Min)) {
        columns.forEachIndexed { index, column ->
            if (index > 0) StripLine()
            Column(
                Modifier
                    .padding(
                        start = if (index > 0) STRIP_COLUMN_GAP.tvDp else 0.tvDp,
                        end = STRIP_COLUMN_GAP.tvDp,
                    )
                    .drawnOnlyWhole(),
                verticalArrangement = Arrangement.spacedBy(STRIP_LABEL_GAP.tvDp),
            ) {
                OctaveText(column.label, OctaveType.meta, color = OctaveColors.textSecondary)
                OctaveText(column.value, OctaveType.body.copy(fontWeight = FontWeight.SemiBold).unhyphenated())
            }
        }
    }
}

// Whether the Details strip has a column to show.
internal fun hasDetails(facts: SampleFacts): Boolean =
    facts.director != null || facts.creator != null || facts.studio != null || facts.rating != null

// One column of the strip: its label over its value.
private class StripColumn(val label: String, val value: String)

// Who directed or created it, the studio, then TMDB's rating, "7.6 / 10", each only where the server gives it.
@Composable
private fun stripColumns(facts: SampleFacts, locale: Locale): List<StripColumn> {
    val score = facts.rating?.let { String.format(locale, "%.1f", it) }
    return listOfNotNull(
        facts.director?.let { StripColumn(stringResource(R.string.fact_directed_by), it) },
        facts.creator?.let { StripColumn(stringResource(R.string.fact_created_by), it) },
        facts.studio?.let { StripColumn(stringResource(R.string.fact_studio), it) },
        score?.let { StripColumn(stringResource(R.string.fact_tmdb_rating), stringResource(R.string.format_rating, it)) },
    )
}

@Composable
private fun StripLine() {
    Box(
        Modifier
            .fillMaxHeight()
            .width(EDGE.tvDp)
            // Drawn with the words beside it, only while whole.
            .drawnOnlyWhole()
            .background(OctaveColors.textPrimary.copy(alpha = STRIP_LINE_TONE)),
    )
}

// "Facts and pictures come from media.example.com, which may take them from TMDB.", once, at the foot.
@Composable
internal fun SourcesNote(from: String, modifier: Modifier = Modifier) {
    OctaveText(
        sharedWords(SharedR.string.details_sources_note, "address" to from),
        OctaveType.meta,
        modifier.drawnOnlyWhole(),
        OctaveColors.textSecondary,
    )
}

