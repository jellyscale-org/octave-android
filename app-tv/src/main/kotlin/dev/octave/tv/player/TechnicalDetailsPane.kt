package dev.octave.tv.player

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.R
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.tvDp

// Technical details replaces the panel's content in place: read-only Original beside Delivered table. The panel holds
// focus with nothing drawn (no focus ring around a read-only table); Back returns to How it plays with focus on
// Technical details, and TalkBack reads the table.
@Composable
internal fun TechnicalPane(
    controls: PlayerControls,
    visible: Boolean,
    title: String,
    view: TechnicalDetailsView,
) {
    val originalHeader = stringResource(R.string.how_tech_original)
    val deliveredHeader = stringResource(R.string.how_tech_delivered)
    val spoken = spokenTechnical(title, originalHeader, deliveredHeader, view)
    val hiddenContent = if (visible) Modifier else Modifier.clearAndSetSemantics {}

    Column(
        Modifier
            .fillMaxWidth()
            .drawWithContent { if (visible) drawContent() }
            .focusRequester(controls.infoTechnicalRequester)
            .focusProperties { canFocus = controls.infoOpen && controls.infoLevel == InfoLevel.Technical }
            .semantics {
                contentDescription = spoken
                if (visible) {
                    paneTitle = title
                    dialog()
                } else {
                    hideFromAccessibility()
                }
            }
            .focusable()
            .padding(bottom = HOW_ROOM_BELOW),
    ) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(controls.infoTechnicalScroll).then(hiddenContent)) {
            PanelHeading(title)
            if (view.rows.isNotEmpty()) {
                Spacer(Modifier.height(HOW_SUMMARY_TO_TABLE))
                InfoTableHeader(originalHeader, deliveredHeader)
                view.rows.forEach { row ->
                    InfoHairline()
                    TechnicalTableRow(row)
                }
            }
        }
    }
}

@Composable
private fun TechnicalTableRow(row: TechnicalRow) {
    val colors = OctaveColors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = HOW_ROW_PADDING_Y),
        horizontalArrangement = Arrangement.spacedBy(HOW_COL_GAP),
    ) {
        TightText(
            row.part,
            HOW_TABLE_LABEL,
            Modifier.width(HOW_PART_WIDTH).alignByBaseline(),
            color = colors.textSecondary,
        )
        TechnicalCellColumn(row.original, differs = false, Modifier.width(HOW_FILM_WIDTH).alignByBaseline())
        TechnicalCellColumn(row.delivered, differs = row.differs, Modifier.weight(1f).alignByBaseline())
    }
}

@Composable
private fun TechnicalCellColumn(cell: TechnicalCell, differs: Boolean, modifier: Modifier) {
    val colors = OctaveColors
    Column(modifier) {
        cell.primary?.let {
            TightText(it, if (differs) HOW_VALUE_DIFFERS else HOW_TABLE_VALUE, color = colors.textPrimary)
        }
        cell.secondary?.let {
            TightText(
                it,
                HOW_TABLE_META,
                Modifier.padding(top = if (cell.primary != null) HOW_WHY_TOP else 0.tvDp),
                color = colors.textSecondary,
            )
        }
    }
}

private fun spokenTechnical(
    title: String,
    originalHeader: String,
    deliveredHeader: String,
    view: TechnicalDetailsView,
): String {
    if (view.rows.isEmpty()) return title
    val parts = view.rows.map { row ->
        val orig = listOfNotNull(row.original.primary, row.original.secondary).joinToString(", ")
        val deliv = listOfNotNull(row.delivered.primary, row.delivered.secondary).joinToString(", ")
        buildList {
            add(row.part)
            if (orig.isNotEmpty()) add("$originalHeader: $orig")
            if (deliv.isNotEmpty()) add("$deliveredHeader: $deliv")
        }.joinToString(", ")
    }
    return "$title. ${parts.joinToString(". ")}"
}
