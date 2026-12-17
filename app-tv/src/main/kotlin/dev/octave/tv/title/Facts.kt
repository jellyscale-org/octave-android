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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import dev.octave.tv.ui.theme.tvDp
import java.util.Locale
import dev.octave.design.R as SharedR

// The quiet fills and edges the facts sit in, as shares of the text tone over the title's own ground.
private const val RATING_FILL = 0.12f
private const val CHIP_FILL = 0.09f
private const val PERSON_FILL = 0.08f
private const val EDGE_TONE = 0.14f
private const val STRIP_LINE_TONE = 0.10f
private const val MONOGRAM_FILL = 0.12f

// Sizes in canvas pixels at the default text size.
private const val EDGE = 1
private const val PILL_PADDING_X = 16
private const val PILL_PADDING_Y = 4
private const val PILL_GAP = 12
private const val CHIPS_TOP = 16
private const val PERSON_DISC = 48
private const val PERSON_PADDING_START = 8
private const val PERSON_PADDING_END = 24
private const val PERSON_PADDING_Y = 8
private const val PERSON_GAP = 16
private const val PORTRAIT = 140
private const val PORTRAIT_COLUMN = 200
private const val PORTRAIT_GAP = 32
private const val PORTRAIT_TO_NAME = 16
private const val HEADING_GAP = 24
private const val STRIP_COLUMN_GAP = 40
private const val STRIP_LABEL_GAP = 8

// "★ 8.4" then "TMDB", in a quiet round pill beside the fact line, never rose, read whole: "TMDB rating 8.4 out of 10".
@Composable
internal fun RatingPill(rating: Double, modifier: Modifier = Modifier) {
    val score = String.format(LocalConfiguration.current.locales[0], "%.1f", rating)
    val spoken = stringResource(R.string.a11y_rating, score)
    Row(
        modifier
            .clearAndSetSemantics { contentDescription = spoken }
            .background(OctaveColors.textPrimary.copy(alpha = RATING_FILL), CircleShape)
            .padding(horizontal = PILL_PADDING_X.tvDp, vertical = PILL_PADDING_Y.tvDp),
        horizontalArrangement = Arrangement.spacedBy(PILL_GAP.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OctaveText(stringResource(R.string.rating_score, score), OctaveType.meta.copy(fontWeight = FontWeight.SemiBold))
        OctaveText(stringResource(R.string.rating_source), OctaveType.meta, color = OctaveColors.textSecondary)
    }
}

// The genres as quiet round chips under the fact line; words, not controls.
@Composable
internal fun GenreChips(genres: List<String>) {
    if (genres.isEmpty()) return
    FlowRow(
        Modifier
            .padding(top = CHIPS_TOP.tvDp)
            .drawnOnlyWhole(),
        horizontalArrangement = Arrangement.spacedBy(PILL_GAP.tvDp),
        verticalArrangement = Arrangement.spacedBy(PILL_GAP.tvDp),
    ) {
        genres.forEach { genre ->
            OctaveText(
                genre,
                OctaveType.meta,
                Modifier
                    .background(OctaveColors.textPrimary.copy(alpha = CHIP_FILL), CircleShape)
                    .border(EDGE.tvDp, OctaveColors.textPrimary.copy(alpha = EDGE_TONE), CircleShape)
                    .padding(horizontal = PILL_PADDING_X.tvDp, vertical = PILL_PADDING_Y.tvDp),
            )
        }
    }
}

// "Cast & Crew", or "Cast" where nobody is named for directing it, then each person: a portrait over their name and
// credit where the server has a photo of anyone, else a quiet pill with their initials. Nobody takes focus: there is
// no person page.
@Composable
internal fun CastAndCrew(people: List<SamplePerson>, modifier: Modifier = Modifier) {
    val crew = people.any { it.directs }
    val heading = if (crew) stringResource(SharedR.string.heading_cast_and_crew) else stringResource(R.string.heading_cast)
    Column(modifier) {
        OctaveText(
            heading,
            OctaveType.label,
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
            .semantics(mergeDescendants = true) {}
            .background(OctaveColors.textPrimary.copy(alpha = PERSON_FILL), CircleShape)
            .border(EDGE.tvDp, OctaveColors.textPrimary.copy(alpha = EDGE_TONE), CircleShape)
            .padding(start = PERSON_PADDING_START.tvDp, end = PERSON_PADDING_END.tvDp, top = PERSON_PADDING_Y.tvDp, bottom = PERSON_PADDING_Y.tvDp),
        horizontalArrangement = Arrangement.spacedBy(PILL_GAP.tvDp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Monogram(person.name, PERSON_DISC)
        OctaveText(person.name, OctaveType.meta.copy(fontWeight = FontWeight.SemiBold))
        if (person.directs) {
            OctaveText(stringResource(R.string.fact_director), OctaveType.meta, color = OctaveColors.textSecondary)
        }
    }
}

@Composable
private fun Portraits(people: List<SamplePerson>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(PORTRAIT_GAP.tvDp),
        verticalArrangement = Arrangement.spacedBy(PORTRAIT_GAP.tvDp),
    ) {
        people.forEach { person -> Portrait(person) }
    }
}

// A round portrait, or the initials where there is no photo or it can't be shown, over the name and the credit.
@Composable
private fun Portrait(person: SamplePerson) {
    Column(
        Modifier
            .width(PORTRAIT_COLUMN.tvDp)
            .drawnOnlyWhole()
            .semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PortraitPicture(person)
        OctaveText(
            person.name,
            OctaveType.meta.copy(fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
            Modifier.padding(top = PORTRAIT_TO_NAME.tvDp),
        )
        credit(person)?.let {
            OctaveText(it, OctaveType.meta.copy(textAlign = TextAlign.Center), color = OctaveColors.textSecondary)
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
        PictureState.Missing -> Monogram(person.name, PORTRAIT, round)
    }
}

// "Director" for whoever directed it, else their roles, such as a character's name.
@Composable
private fun credit(person: SamplePerson): String? {
    if (person.directs) return stringResource(R.string.fact_director)
    return person.roles.joinToString(", ").takeIf { it.isNotEmpty() }
}

// Up to two initials in secondary text on a muted disc that takes the title's ground through it; never rose.
@Composable
private fun Monogram(name: String, pixels: Int, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(pixels.tvDp)
            .clearAndSetSemantics {}
            .background(OctaveColors.textPrimary.copy(alpha = MONOGRAM_FILL), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        OctaveText(initials(name, LocalConfiguration.current.locales[0]), OctaveType.meta, color = OctaveColors.textSecondary)
    }
}

// The first letter of the name's first two words: "Ingrid Hale" is "IH".
internal fun initials(name: String, locale: Locale): String = name.split(' ')
    .filter { it.isNotEmpty() }
    .take(2)
    .joinToString("") { word -> String(Character.toChars(word.codePointAt(0))).uppercase(locale) }

// "DIRECTED BY" and "STUDIO" in muted capitals over their values, side by side between hairlines, each only where
// reported; nothing where neither is.
@Composable
internal fun DetailsStrip(facts: SampleFacts, modifier: Modifier = Modifier) {
    val columns = listOfNotNull(
        facts.director?.let { stringResource(R.string.fact_directed_by) to it },
        facts.studio?.let { stringResource(R.string.fact_studio) to it },
    )
    if (columns.isEmpty()) return
    val locale = LocalConfiguration.current.locales[0]
    Row(modifier.height(IntrinsicSize.Min)) {
        columns.forEachIndexed { index, (label, value) ->
            if (index > 0) StripLine()
            Column(
                Modifier
                    .padding(
                        start = if (index > 0) STRIP_COLUMN_GAP.tvDp else 0.tvDp,
                        end = STRIP_COLUMN_GAP.tvDp,
                    )
                    .drawnOnlyWhole()
                    .semantics(mergeDescendants = true) {},
                verticalArrangement = Arrangement.spacedBy(STRIP_LABEL_GAP.tvDp),
            ) {
                OctaveText(label.uppercase(locale), OctaveType.meta, color = OctaveColors.textSecondary)
                OctaveText(value, OctaveType.body)
            }
        }
    }
}

@Composable
private fun StripLine() {
    Box(
        Modifier
            .fillMaxHeight()
            .width(EDGE.tvDp)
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

// Whether a page's facts hold anything shown under its buttons: Cast & Crew or the Details strip.
internal fun SampleFacts.showsBelow(): Boolean = people.isNotEmpty() || director != null || studio != null
