package dev.octave.tv.title

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.pictures.DrawnPicture
import dev.octave.tv.pictures.rememberPicture
import dev.octave.tv.sample.SamplePerson
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import androidx.compose.ui.unit.Dp
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private const val PHOTO = 112
private const val CELL = 160
internal val PEOPLE_GAP = Tokens.sysSpaceGutter.tvDp
private val ROW_GAP = 28.tvDp
private val HEADING_GAP = 16.tvDp
private val NAME_TOP = 12.tvDp
private const val INITIALS = 2

// "Cast and crew": the people given, in the server's order, as many to a row as fit, in rows of at most `perRow`.
// Nobody takes focus: there is no person page, so a photo opens nothing.
@Composable
internal fun People(
    people: List<SamplePerson>,
    perRow: Int = Int.MAX_VALUE,
    onRowPlaced: (Int, LayoutCoordinates) -> Unit = { _, _ -> },
) {
    Column(verticalArrangement = Arrangement.spacedBy(HEADING_GAP)) {
        val castAndCrew = stringResource(SharedR.string.heading_cast_and_crew)
        OctaveText(castAndCrew, OctaveType.label, Modifier.drawnOnlyWhole().semantics { heading() })
        BoxWithConstraints {
            PeopleRows(people.chunked(peopleAcross(maxWidth).coerceAtMost(perRow)), onRowPlaced)
        }
    }
}

// How many people's cells fit across `room`: at least one.
@Composable
internal fun peopleAcross(room: Dp): Int = ((room + PEOPLE_GAP) / (scaled(CELL) + PEOPLE_GAP)).toInt().coerceAtLeast(1)

@Composable
private fun PeopleRows(rows: List<List<SamplePerson>>, onRowPlaced: (Int, LayoutCoordinates) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(ROW_GAP)) {
        rows.forEachIndexed { index, row ->
            Row(
                Modifier
                    .drawnOnlyWhole()
                    .onPlaced { onRowPlaced(index, it) },
                horizontalArrangement = Arrangement.spacedBy(PEOPLE_GAP),
            ) {
                row.forEach { Person(it) }
            }
        }
    }
}

// "Ingrid Hale, Maren Voss"; without a photo, "Ama Owusu, Kari, no photo".
@Composable
internal fun spokenPerson(person: SamplePerson): String {
    val roles = person.roles.joinToString(", ")
    val named = sharedWords(SharedR.string.person_role, "name" to person.name, "role" to roles)
    if (person.photo != null) return named
    return sharedWords(SharedR.string.a11y_person_no_photo, "name" to named)
}

// A round photo, or the person's initials on the placeholder tone, with the name and roles under it, each starting on
// the cell's edge, so the first face and name start on the words' edge. The photo gives way to the words at large
// text.
@Composable
internal fun Person(person: SamplePerson) {
    val roles = person.roles.joinToString(", ")
    Column(Modifier.width(scaled(CELL))) {
        if (!isLargeText()) Photo(person)
        OctaveText(
            person.name,
            OctaveType.time.copy(fontWeight = OctaveType.label.fontWeight),
            Modifier.padding(top = NAME_TOP).drawnOnlyWhole(),
            maxLines = 2,
        )
        OctaveText(roles, OctaveType.time, Modifier.drawnOnlyWhole(), color = OctaveColors.textSecondary)
    }
}

// The photo from the server, at the size it is drawn; the placeholder tone while it loads.
@Composable
private fun Photo(person: SamplePerson) {
    val size = scaled(PHOTO)
    val pixels = with(LocalDensity.current) { size.roundToPx() }
    val picture = rememberPicture(person.photo?.let { DrawnPicture(it, pixels, pixels) })
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(OctaveColors.placeholder),
        contentAlignment = Alignment.Center,
    ) {
        if (person.photo == null) {
            OctaveText(initials(person.name), OctaveType.subheading, color = OctaveColors.textSecondary)
            return@Box
        }
        picture?.let { Image(it, contentDescription = null, Modifier.size(size), contentScale = ContentScale.Crop) }
    }
}

private fun initials(name: String): String =
    name.split(' ').filter { it.isNotEmpty() }.take(INITIALS).joinToString("") { it.take(1).uppercase() }
