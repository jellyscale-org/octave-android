package dev.octave.tv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.octave.tv.R
import dev.octave.tv.grid.Icon
import dev.octave.tv.drawPlaceholder
import dev.octave.tv.placeholderTone
import dev.octave.tv.rememberPatienceElapsed
import dev.octave.tv.settings.limitName
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.TightText
import dev.octave.tv.ui.theme.capHeightCanvas
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val PANEL_CORNER = 20.tvDp
private val PANEL_PADDING_TOP = 36.tvDp
private val PANEL_PADDING_X = 48.tvDp

// Foot stays at the bottom; top starts at y = 540 and grows upward as far as y = 160; what is still taller scrolls with
// Up and Down, while the Technical details row stays at the foot.
private val PANEL_MIN_HEIGHT = 540.tvDp
private val PANEL_MAX_HEIGHT = 920.tvDp

internal val HOW_RING_REACH = (Tokens.sysFocusRingOffset + Tokens.sysFocusRingWidth).tvDp
internal val HOW_ROOM_BELOW = Tokens.sysSpaceInsetY.tvDp + HOW_RING_REACH

private val HEADING_TO_SUMMARY = 8.tvDp
private val VALUE_BLOCK_WIDTH = 200.tvDp
internal const val HOW_LOADING_TAG = "how-loading"
internal val HOW_SUMMARY_TO_TABLE = 24.tvDp
internal val HOW_HEADER_BOTTOM = 6.tvDp
internal val HOW_ROW_PADDING_Y = 6.tvDp
internal val HOW_COL_GAP = 24.tvDp
internal val HOW_PART_WIDTH = 200.tvDp
internal val HOW_FILM_WIDTH = 520.tvDp
internal val HOW_WHY_TOP = 2.tvDp
private val RULE_HEIGHT = 1.tvDp
private val SCROLL_STEP = 160.tvDp
private val RULE_GAP = 16.tvDp
internal val FOOT_ROW_PADDING_X = 24.tvDp
private val DETAILS_ROW_HEIGHT = Tokens.sysSizeControl.tvDp
private val CARET_SIZE = 32.tvDp

private val DETAILS_RULE_COLOR = Color(0xFF2E2E2E)

private const val PANEL_HEADING_SIZE = 40
private val PANEL_HEADING =
    OctaveType.heading.copy(fontSize = (PANEL_HEADING_SIZE / 2f).sp, fontWeight = FontWeight.SemiBold)
internal val HOW_TABLE_VALUE = OctaveType.body.copy(lineHeight = 1.25.em)
internal val HOW_VALUE_DIFFERS = HOW_TABLE_VALUE.copy(fontWeight = FontWeight.SemiBold)
internal val HOW_TABLE_META = OctaveType.meta.copy(lineHeight = 1.25.em)
internal val HOW_TABLE_LABEL = OctaveType.label.copy(lineHeight = 1.2.em)

// How it plays is open: shown, and the film can play.
internal val PlayerControls.infoOpen: Boolean get() = shown == Shown.Info && !failed

// The film beside this TV: rising from the bottom with no scrim, growing upward from y 540 to y 160 as needed, then
// scrolling. Both the default summary view and the opt-in Technical details drill-in stay
// composed so focus moves between them and back to the bar's button in a single step, with no focus gap.
@Composable
internal fun BoxScope.HowItPlaysOverlay(controls: PlayerControls) {
    val open = controls.infoOpen
    // The Picture limit menu opens over the summary, which stays drawn.
    val summaryOpen = open && controls.infoLevel != InfoLevel.Technical
    val technicalOpen = open && controls.infoLevel == InfoLevel.Technical

    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val words = remember(context, locale) { ResourceTechnicalWords(context, locale) }
    val input = rememberHowItPlaysInput(controls, locale, words.how)
    val summaryView = remember(input, words) { howItPlays(input, words.how) }
    val technicalView = remember(input, words) { technicalDetails(input, words) }

    val panelTitle = sharedWords(SharedR.string.heading_how_it_plays)
    val technicalTitle = stringResource(R.string.how_technical_details)
    val scrollStep = with(LocalDensity.current) { SCROLL_STEP.toPx() }
    SideEffect { controls.infoScrollStep = scrollStep }

    Box(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .heightIn(max = PANEL_MAX_HEIGHT)
            .padding(horizontal = Tokens.sysSpaceInsetX.tvDp)
            .onGloballyPositioned {
                val screen = it.findRootCoordinates().size.height
                if (screen > 0) controls.infoCovers = (screen - it.boundsInRoot().top) / screen
            }
            .drawWithContent { if (open) drawContent() }
            .background(OctaveColors.sheetFill, RoundedCornerShape(topStart = PANEL_CORNER, topEnd = PANEL_CORNER))
            .padding(start = PANEL_PADDING_X, top = PANEL_PADDING_TOP, end = PANEL_PADDING_X),
    ) {
        Layout(
            content = {
                SummaryPane(
                    controls = controls,
                    visible = summaryOpen,
                    title = panelTitle,
                    technicalTitle = technicalTitle,
                    view = summaryView,
                    rowLabels = listOf(words.how.picture, words.how.range, words.how.sound, words.how.subtitles),
                )
                TechnicalPane(
                    controls = controls,
                    visible = technicalOpen,
                    title = technicalTitle,
                    view = technicalView,
                )
            },
        ) { measurables, constraints ->
            // Short content leaves the panel at its least height, with the foot where it always is.
            val least = (PANEL_MIN_HEIGHT - PANEL_PADDING_TOP).roundToPx().coerceAtMost(constraints.maxHeight)
            val placeables = measurables.map { it.measure(constraints.copy(minHeight = least)) }
            val active = if (controls.infoLevel == InfoLevel.Technical) 1 else 0
            layout(constraints.maxWidth, placeables[active].height) {
                placeables.forEach { it.place(0, 0) }
            }
        }
    }
}

@Composable
private fun SummaryPane(
    controls: PlayerControls,
    visible: Boolean,
    title: String,
    technicalTitle: String,
    view: HowItPlaysView,
    rowLabels: List<String>,
) {
    val colors = OctaveColors
    val filmHeader = stringResource(R.string.how_the_film)
    val tvHeader = stringResource(R.string.how_on_this_tv)
    val hiddenContent = if (visible) Modifier else Modifier.clearAndSetSemantics {}

    Column(
        Modifier
            .fillMaxWidth()
            .drawWithContent { if (visible) drawContent() }
            .then(if (visible) Modifier.semantics { paneTitle = title; dialog() } else Modifier),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .scrollEdgeFade(controls.infoScroll)
                .infoScrolled(controls.infoScroll)
                .then(hiddenContent),
        ) {
            PanelHeading(title)
            view.summary?.let {
                Spacer(Modifier.height(HEADING_TO_SUMMARY))
                TightText(it, HOW_TABLE_META, color = colors.textSecondary)
            }
            if (view.pending) {
                // The summary's line is kept free, so the table doesn't move when the facts arrive.
                Spacer(Modifier.height(HEADING_TO_SUMMARY))
                Spacer(Modifier.height(with(LocalDensity.current) { summaryLineHeight().toDp() }))
                Spacer(Modifier.height(HOW_SUMMARY_TO_TABLE))
                PendingTable(rowLabels, filmHeader, tvHeader)
            }
            view.notes.forEachIndexed { index, note ->
                val gap = if (view.summary == null && index == 0) HEADING_TO_SUMMARY else HOW_WHY_TOP
                TightText(note, HOW_TABLE_META, Modifier.padding(top = gap), color = colors.textSecondary)
            }
            if (view.rows.isNotEmpty()) {
                Spacer(Modifier.height(HOW_SUMMARY_TO_TABLE))
                InfoTable(view.rows.map { it.part }) { columns ->
                    InfoTableHeader(columns, filmHeader, tvHeader)
                    view.rows.forEach { row ->
                        InfoHairline()
                        SummaryTableRow(columns, row)
                    }
                }
            }
        }
        // The foot: kept at the bottom of the panel however little is above it.
        Column {
            Spacer(Modifier.height(RULE_GAP))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(RULE_HEIGHT)
                    .background(DETAILS_RULE_COLOR),
            )
            Spacer(Modifier.height(RULE_GAP))
            PictureLimitRow(controls, visible)
            Spacer(Modifier.height(HOW_RING_REACH))
            TechnicalDetailsRow(controls, technicalTitle, visible)
            Spacer(Modifier.height(HOW_ROOM_BELOW))
        }
    }
}

// The room the summary's one line takes.
private fun Density.summaryLineHeight() = HOW_TABLE_META.fontSize.toPx() * HOW_TABLE_META.lineHeight.value

// The table's shape while the film's tracks are on their way: the heads and labels as they will be, a block where each
// value goes. The blocks come after the app's usual patience, and never shimmer, as everywhere else.
@Composable
private fun PendingTable(labels: List<String>, filmHeader: String, tvHeader: String) {
    val loadingWords = sharedWords(SharedR.string.state_loading)
    val waited = rememberPatienceElapsed()
    InfoTable(labels) { columns ->
        Column(Modifier.semantics { contentDescription = loadingWords; testTag = HOW_LOADING_TAG }) {
            InfoTableHeader(columns, filmHeader, tvHeader)
            labels.forEach { label ->
                InfoHairline()
                InfoTableRow(columns, label) {
                    ValueBlock(waited, Modifier.width(HOW_FILM_WIDTH).alignByBaseline())
                    ValueBlock(waited, Modifier.weight(1f).alignByBaseline())
                }
            }
        }
    }
}

// A line of value words still to come: the line itself is there (so rows take the room they will), invisible, with the
// block drawn on its cap height.
@Composable
private fun ValueBlock(show: Boolean, modifier: Modifier) {
    val cap = with(LocalDensity.current) { capHeightCanvas(HOW_TABLE_VALUE).tvDp.toPx() }
    val tone = placeholderTone()
    TightText(
        "M",
        HOW_TABLE_VALUE,
        modifier.drawBehind {
            if (!show) return@drawBehind
            val width = VALUE_BLOCK_WIDTH.toPx().coerceAtMost(size.width)
            drawPlaceholder(tone, Offset(0f, (size.height - cap) / 2), Size(width, cap))
        },
        color = Color.Transparent,
    )
}

@Composable
internal fun PanelHeading(title: String, modifier: Modifier = Modifier) {
    TightText(
        title,
        PANEL_HEADING,
        modifier.semantics { heading() },
        color = OctaveColors.textDisplay,
    )
}

@Composable
private fun SummaryTableRow(columns: InfoColumns, row: HowRow) {
    val colors = OctaveColors
    InfoTableRow(columns, row.part, Modifier.semantics(mergeDescendants = true) {}) {
        TightText(
            row.film.orEmpty(),
            HOW_TABLE_VALUE,
            Modifier.width(HOW_FILM_WIDTH).alignByBaseline(),
            color = colors.textPrimary,
        )
        Column(Modifier.weight(1f).alignByBaseline()) {
            row.here?.let {
                TightText(
                    it,
                    if (row.differs) HOW_VALUE_DIFFERS else HOW_TABLE_VALUE,
                    color = colors.textPrimary,
                )
            }
            row.why?.let {
                TightText(
                    it,
                    HOW_TABLE_META,
                    Modifier.padding(top = if (row.here != null) HOW_WHY_TOP else 0.tvDp),
                    color = colors.textSecondary,
                )
            }
            row.facts.forEachIndexed { index, fact ->
                val gap = if (row.here != null || row.why != null || index > 0) HOW_WHY_TOP else 0.tvDp
                TightText(
                    fact,
                    HOW_TABLE_META,
                    Modifier.padding(top = gap),
                    color = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun PictureLimitRow(controls: PlayerControls, visible: Boolean) {
    val menu = controls.limitRow
    val words = limitName(controls.pictureLimit())
    FootRow(
        words = words,
        spoken = sharedWords(SharedR.string.settings_picture_limit) + ", " + words,
        visible = visible,
        modifier = Modifier
            .focusRequester(menu.row)
            // Focus stays on it until the menu over it is drawn.
            .focusProperties { canFocus = controls.infoOpen && controls.infoLevel != InfoLevel.Technical }
            .onGloballyPositioned { menu.bounds = it.boundsInRoot() },
        onClick = controls::openLimitMenu,
    )
}

@Composable
private fun TechnicalDetailsRow(controls: PlayerControls, label: String, visible: Boolean) {
    FootRow(
        words = label,
        spoken = label,
        visible = visible,
        modifier = Modifier
            .focusRequester(controls.infoDetailsRequester)
            .focusProperties { canFocus = controls.infoOpen && controls.infoLevel == InfoLevel.Summary },
        onClick = controls::openTechnicalDetails,
    )
}

// One quiet focusable row at the foot of How it plays: panel row ring, no lift.
@Composable
private fun FootRow(words: String, spoken: String, visible: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = DETAILS_ROW_HEIGHT)
            .onFocusChanged { focused = it.isFocused }
            .semantics {
                contentDescription = spoken
                if (!visible) hideFromAccessibility()
            }
            .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onClick)
            .focusRing(focused, colors.focusRing)
            .padding(horizontal = FOOT_ROW_PADDING_X),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FootRowFace(words, colors.textPrimary, colors.textSecondary, visible)
    }
}

// A foot row's words and the caret after them.
@Composable
internal fun RowScope.FootRowFace(words: String, color: Color, caret: Color = color, visible: Boolean = true) {
    val textModifier = if (visible) Modifier.weight(1f) else Modifier.weight(1f).clearAndSetSemantics {}
    OctaveText(words, OctaveType.body, textModifier, color = color)
    Icon(SharedR.drawable.ic_next, CARET_SIZE, caret)
}

@Composable
internal fun InfoHairline() {
    Box(
        Modifier
            .fillMaxWidth()
            .height(RULE_HEIGHT)
            .background(OctaveColors.lineSubtle),
    )
}
