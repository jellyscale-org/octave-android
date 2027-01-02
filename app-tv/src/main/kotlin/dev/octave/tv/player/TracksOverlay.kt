package dev.octave.tv.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.sp
import dev.octave.tv.grid.Icon
import dev.octave.tv.R
import dev.octave.tv.settings.languageWords
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.FOCUS_RING_REACH
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.capLineBelow
import dev.octave.tv.ui.theme.endsOnBaseline
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.abs
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val PANEL_CORNER = 20.tvDp
private val PANEL_PADDING_TOP = 36.tvDp
private val PANEL_PADDING_X = 48.tvDp
private val COLUMN_GAP = Tokens.sysSpaceXl.tvDp
private val ROW_PADDING_X = 24.tvDp
private val ROW_GAP = Tokens.sysSpaceXs.tvDp
private val CHECK_GAP = 16.tvDp
private const val NAME_LINES = 2

// From a list's heading's baseline to its first row: 12 under the heading's line.
private val UNDER_LIST_HEADING = 20.tvDp

// A panel's heading is 40 SemiBold, a size no type role carries; its lists' headings take the label role, 24 SemiBold.
// Track names are 28 (SemiBold when chosen), while notes beneath stay at 24 (the meta role).
private const val PANEL_HEADING_SIZE = 40
private val PANEL_HEADING =
    OctaveType.heading.copy(fontSize = (PANEL_HEADING_SIZE / 2f).sp, fontWeight = FontWeight.SemiBold)
private const val TRACK_NAME_SIZE = 28
private val TRACK_NAME = OctaveType.label.copy(fontSize = (TRACK_NAME_SIZE / 2f).sp)

// The panel rises over the lower half of the screen, which is the lower half of the picture too, as the picture is
// centered.
private const val PANEL_SHARE = 0.5f

// The focused row and its ring stay whole, and above the safe area's foot, which the panel reaches past.
private val RING_REACH = FOCUS_RING_REACH.tvDp
private val ROOM_BELOW = Tokens.sysSpaceInsetY.tvDp + RING_REACH

// Subtitles and audio is open: shown, and the film can play.
internal val PlayerControls.tracksOpen: Boolean get() = shown == Shown.Tracks && !failed

// How much of the picture, from its foot, the open panels cover, so the subtitles and the O stand above them: Subtitles and audio
// takes half; How it plays as much as it is tall.
internal fun PlayerControls.subtitlesCovered(): Float = when {
    tracksOpen -> PANEL_SHARE
    infoOpen -> infoCovers
    else -> 0f
}

// Subtitles and audio rising over the lower half of the screen between the side margins, with no scrim, so the upper
// half of the picture stays clear and the subtitles show above the panel: Subtitles at the left, Audio at the right,
// each a list with a check on the track in use. The headings stay put; each list scrolls under its heading to keep the
// focused row whole above the safe area's foot. Always composed, like the band, and drawn only while open. Where the
// title's subtitles and audio both didn't load, one message spans both columns. Under the heading, one line says that a
// kept choice is in use: `keptFor` is the film, or the show an episode belongs to.
//
// shortcut: the Size and Style columns and their sample line are not built; subtitles look as the TV's caption
// settings say. Every track is listed: "Show only my languages" waits for Settings.
@Composable
internal fun BoxScope.TracksOverlay(controls: PlayerControls, keptFor: String) {
    val open = controls.tracksOpen
    val heading = sharedWords(SharedR.string.heading_subtitles_and_audio)
    val kept = if (controls.keptInUse.any) sharedWords(SharedR.string.player_kept_for, "title" to keptFor) else null
    val spoken = listOfNotNull(heading, kept).joinToString(". ")
    val aboveLists = if (kept == null) Tokens.sysSpaceL.tvDp else Tokens.sysSpaceGutter.tvDp
    LaunchedEffect(controls.rowsReplaced) { if (controls.rowsReplaced > 0) controls.focusReplacedRow() }
    // The rows that have said "Loading" since the panel opened.
    val waited = remember(open) { mutableStateSetOf<String>() }
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .fillMaxWidth()
            .fillMaxHeight(PANEL_SHARE)
            .padding(horizontal = Tokens.sysSpaceInsetX.tvDp)
            .drawWithContent { if (open) drawContent() }
            .then(if (open) Modifier.semantics { paneTitle = spoken } else Modifier.clearAndSetSemantics {})
            .background(OctaveColors.sheetFill, RoundedCornerShape(topStart = PANEL_CORNER, topEnd = PANEL_CORNER))
            .padding(start = PANEL_PADDING_X, top = PANEL_PADDING_TOP, end = PANEL_PADDING_X),
    ) {
        OctaveText(
            heading,
            PANEL_HEADING,
            Modifier.endsOnBaseline().semantics { heading() },
            color = OctaveColors.textDisplay,
        )
        if (kept != null) {
            OctaveText(
                kept,
                OctaveType.meta,
                Modifier.capLineBelow(Tokens.sysSpaceM.tvDp, OctaveType.meta),
                color = OctaveColors.textSecondary,
            )
        }
        if (controls.tracksUnloaded) {
            NeitherLoaded(controls, aboveLists)
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP)) {
            TrackColumn(controls, TrackColumn.Subtitles, waited, sharedWords(SharedR.string.heading_subtitles), aboveLists)
            TrackColumn(controls, TrackColumn.Audio, waited, sharedWords(SharedR.string.heading_audio), aboveLists)
        }
    }
}

// Both headings, and under them the one message and Try again, across both columns.
@Composable
private fun NeitherLoaded(controls: PlayerControls, above: Dp) {
    Row(horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP)) {
        ColumnHeading(sharedWords(SharedR.string.heading_subtitles), above, Modifier.weight(1f))
        ColumnHeading(sharedWords(SharedR.string.heading_audio), above, Modifier.weight(1f))
    }
    Box(Modifier.padding(top = RING_REACH)) {
        TracksError(controls)
    }
}

@Composable
private fun ColumnHeading(heading: String, above: Dp, modifier: Modifier = Modifier) {
    OctaveText(
        heading,
        OctaveType.label,
        modifier
            .padding(bottom = UNDER_LIST_HEADING - RING_REACH)
            .capLineBelow(above, OctaveType.label)
            .semantics { heading() },
        color = OctaveColors.textSecondary,
    )
}

// A language of the profile's that the film has nothing in, said once under the column's heading.
@Composable
private fun UnmetLanguage(unmet: UnmetLanguages, column: TrackColumn) {
    val viewer = LocalConfiguration.current.locales[0]
    val words = when (column) {
        TrackColumn.Audio -> unmet.audio?.let {
            sharedWords(R.string.tracks_no_audio_in, "language" to languageWords(it, viewer), "kind" to unmet.kind)
        }
        TrackColumn.Subtitles ->
            unmet.subtitles?.let { sharedWords(R.string.tracks_no_subtitles_in, "language" to languageWords(it, viewer)) }
    } ?: return
    OctaveText(
        words,
        OctaveType.meta,
        Modifier.padding(bottom = ROW_GAP).semantics { liveRegion = LiveRegionMode.Polite },
        color = OctaveColors.textSecondary,
    )
}

// A column's heading, and under it its rows, which scroll with room above for the first row's ring and stop with a
// whole row at the top so a wrapped row's second line never shows alone under the heading.
@Composable
private fun RowScope.TrackColumn(
    controls: PlayerControls,
    column: TrackColumn,
    waited: MutableSet<String>,
    heading: String,
    above: Dp,
) {
    val commentaries = if (column == TrackColumn.Audio) {
        rememberCommentaryLabels(controls.serverAudio?.tracks.orEmpty())
    } else {
        emptyMap()
    }
    val rows = controls.rows(column)
    val subtitleNames = rememberSubtitleNames(
        server = controls.serverSubtitles?.tracks.orEmpty(),
        player = controls.state.subtitleTracks,
    )
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val abovePx = with(density) { RING_REACH.toPx() }
    val belowPx = with(density) { ROOM_BELOW.toPx() }
    val bounds = remember(scroll, abovePx, belowPx) { TrackColumnBounds(scroll, abovePx, belowPx) }
    LaunchedEffect(rows.size) { bounds.pruneTo(rows.size) }
    val tailRoom = with(density) { bounds.tailRoom.toDp() }
    Column(Modifier.weight(1f)) {
        ColumnHeading(heading, above)
        UnmetLanguage(controls.unmetLanguages, column)
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberWholeRowBringIntoView(bounds, RING_REACH, ROOM_BELOW)) {
            Column(
                Modifier
                    .onSizeChanged { bounds.updateViewport(it.height.toFloat()) }
                    .verticalScroll(scroll)
                    .padding(top = RING_REACH, bottom = ROOM_BELOW + tailRoom),
                verticalArrangement = Arrangement.spacedBy(ROW_GAP),
            ) {
                rows.forEachIndexed { index, row ->
                    TrackRowItem(controls, column, index, row, waited, commentaries, subtitleNames, bounds)
                }
            }
        }
    }
}

// Tracks each row's laid-out bounds inside the scrolling column (in content coordinates, unaffected by scroll) so
// scrolling stops with a whole row at the top and reserves enough bottom room for the last row to do the same.
private class TrackColumnBounds(
    val scroll: ScrollState,
    val above: Float,
    private val below: Float,
) {
    val rows = mutableMapOf<Int, Pair<Float, Float>>()
    private var viewportHeight = 0f
    var tailRoom by mutableFloatStateOf(0f)
        private set

    fun updateRow(index: Int, top: Float, bottom: Float) {
        rows[index] = top to bottom
        updateTailRoom()
    }

    fun pruneTo(count: Int) {
        if (rows.keys.removeAll { it >= count }) updateTailRoom()
    }

    fun updateViewport(height: Float) {
        if (viewportHeight == height) return
        viewportHeight = height
        updateTailRoom()
    }

    private fun updateTailRoom() {
        val last = rows.entries.maxByOrNull { it.key }?.value ?: return
        if (viewportHeight <= 0f) return
        val naturalMax = (last.second + below - viewportHeight).coerceAtLeast(0f)
        val needed = snappedScroll(naturalMax, focusedTop = last.first)
        val extra = (needed - naturalMax).coerceAtLeast(0f)
        if (abs(extra - tailRoom) > 1f) tailRoom = extra
    }

    // Advances `targetScroll` so a whole row sits flush at the top line, without pushing `focusedTop` above it so the
    // focused row (including the last or a very tall one) keeps its top visible.
    fun snappedScroll(targetScroll: Float, focusedTop: Float): Float {
        if (targetScroll <= 0f) return 0f
        val topLine = targetScroll + above
        val nextTop = rows.values.map { it.first }.filter { it >= topLine - 0.5f }.minOrNull()
            ?: return targetScroll
        if (nextTop <= topLine + 0.5f || nextTop > focusedTop + 0.5f) return targetScroll
        return nextTop - above
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberWholeRowBringIntoView(
    bounds: TrackColumnBounds,
    roomAbove: Dp,
    roomBelow: Dp,
): BringIntoViewSpec {
    val density = LocalDensity.current
    val above = with(density) { roomAbove.toPx() }
    val below = with(density) { roomBelow.toPx() }
    return remember(bounds, above, below) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val pastTop = offset - above
                val pastFoot = offset + size + below - containerSize
                if (pastTop < 0f) return pastTop
                val baseDistance = if (pastFoot > 0f) pastFoot.coerceAtMost(pastTop) else 0f
                val current = bounds.scroll.value.toFloat()
                return bounds.snappedScroll(current + baseDistance, current + offset) - current
            }
        }
    }
}

// A track's name at 28 (SemiBold on the one in use) and, on the one in use, the check in the text tone. Focus is the
// ring, never a fill. Every row keeps room for the check and at least two lines of name, so rows keep one pitch for
// one- and two-line names as focus or the choice moves. Longer names wrap and are never cut: the row grows to hold
// them. A note shows under the name at 24, in secondary text, and is read with it; its row grows to hold it. A
// commentary shows its speakers at 28 above its label without purpose at 24, with any note on a line under that. A
// track that can't be chosen keeps its focus, shows its name in secondary text too, and is read as disabled; Select does
// nothing on it. Once a row has said "Loading" its note's line stays, empty, until the panel closes, so that the rows
// below don't jump back.
@Composable
private fun TrackRowItem(
    controls: PlayerControls,
    column: TrackColumn,
    index: Int,
    row: TrackRow,
    waited: MutableSet<String>,
    commentaries: Map<String, AudioRowLabel>,
    subtitleNames: Map<String, String>,
    bounds: TrackColumnBounds,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = OctaveColors
    val commentary = (row as? TrackRow.ServerAudio)?.track?.id?.let(commentaries::get)
    val rowLabel = commentary ?: AudioRowLabel(trackName(row, controls.serverAudio?.tracks.orEmpty(), subtitleNames))
    val note = noteWords(row)
    val asPictures = (row as? TrackRow.ServerSubtitles)?.asPictures == true
    val pictures = if (asPictures) sharedWords(SharedR.string.tracks_shown_as_pictures) else null
    val loading = (row as? TrackRow.ServerSubtitles)?.note == SubtitleNote.Loading ||
        (row as? TrackRow.ServerAudio)?.note == AudioNote.Loading
    LaunchedEffect(loading) { if (loading) waited += row.key }
    val choosable = row.choosable
    // A row that can't be chosen is a different focus target, so one that turns so, or back, while focused takes it again.
    var targetChoosable by remember { mutableStateOf(choosable) }
    LaunchedEffect(choosable) {
        if (targetChoosable == choosable) return@LaunchedEffect
        targetChoosable = choosable
        if (controls.tracksOpen && controls.focusedOn(column, index)) controls.rowRequester(row).requestFocus()
    }
    val label = if (row.inUse) TRACK_NAME else TRACK_NAME.copy(fontWeight = FontWeight.Normal)
    val large = isLargeText()
    val twoLines = with(LocalDensity.current) { (label.fontSize * label.lineHeight.value * NAME_LINES).toDp() }
    val multiLine = commentary != null
    val hasExtraLine = multiLine || note != null || row.key in waited
    val height = Modifier.heightIn(min = if (large) controlSize() else max(controlSize(), twoLines))
    val verticalPad = if (hasExtraLine) 10.tvDp else 0.tvDp
    val check = Tokens.sysSizeIcon.tvDp
    Row(
        Modifier
            .fillMaxWidth()
            .then(height)
            .onGloballyPositioned { coordinates ->
                // positionInParent() is inside the column's top padding; add `above` for scroll coordinates.
                val top = coordinates.positionInParent().y + bounds.above
                bounds.updateRow(index, top, top + coordinates.size.height)
            }
            .drawWithContent {
                val rowTop = bounds.rows[index]?.first ?: 0f
                if (focused || rowTop >= bounds.scroll.value + bounds.above - 1f) drawContent()
            }
            .focusRequester(controls.rowRequester(row))
            .focusProperties { canFocus = controls.shown == Shown.Tracks && !controls.failed }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) controls.focusedRow(column, index)
            }
            .semantics {
                contentDescription = listOfNotNull(rowLabel.title, rowLabel.beneath, note, pictures).joinToString(" ")
                selected = row.inUse
                if (!choosable) {
                    role = Role.RadioButton
                    disabled()
                }
            }
            .then(
                if (choosable) {
                    Modifier.clickable(interactionSource = null, indication = null, role = Role.RadioButton) {
                        controls.choose(row)
                    }
                } else {
                    Modifier.focusable()
                },
            )
            .focusRing(focused, colors.focusRing)
            .padding(horizontal = ROW_PADDING_X, vertical = verticalPad),
        horizontalArrangement = Arrangement.spacedBy(CHECK_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            OctaveText(
                rowLabel.displayTitle,
                label,
                maxLines = Int.MAX_VALUE,
                color = if (choosable) colors.textPrimary else colors.textSecondary,
            )
            rowLabel.beneath?.let { OctaveText(it, OctaveType.meta, color = colors.textSecondary) }
            when {
                note != null -> OctaveText(
                    note,
                    OctaveType.meta,
                    if (loading) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                    color = colors.textSecondary,
                )
                row.key in waited -> OctaveText("", OctaveType.meta, Modifier.clearAndSetSemantics {})
            }
        }
        Box(Modifier.size(check)) {
            if (row.inUse) Icon(SharedR.drawable.ic_check, check, colors.textPrimary)
        }
    }
}

@Composable
private fun noteWords(row: TrackRow): String? = when (row) {
    is TrackRow.ServerAudio -> row.note?.let { audioNoteWords(it) }
    is TrackRow.ServerSubtitles -> row.note?.let { subtitleNoteWords(it) }
    is TrackRow.SubtitlesOff, is TrackRow.Subtitles, is TrackRow.Audio, TrackRow.TryAgain -> null
}
