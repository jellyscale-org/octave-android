package dev.octave.tv.home

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import dev.octave.tv.sample.SampleCard
import dev.octave.tv.sample.SampleKind
import dev.octave.tv.sample.SampleRow
import dev.octave.design.R as SharedR

// Fixed positions and sizes on the 1920 by 1080 canvas.
internal const val CW_BUTTONS_FOOT = 622
internal const val CW_HEADING_TOP = 660
internal const val CW_CARDS_TOP = 732
internal const val CW_CARD_WIDTH = 352
internal const val CW_CARD_HEIGHT = 198
internal const val CW_CARD_GAP = 28
internal const val CW_NEXT_HEADING_TOP = 968
internal const val CW_NEXT_POSTERS_TOP = 1024

internal const val POSTER_HEADING_TOP = 508
internal const val POSTER_CARDS_TOP = 586
internal const val POSTER_CARD_WIDTH = 240
internal const val POSTER_CARD_HEIGHT = 360
internal const val POSTER_CARD_GAP = 24
internal const val POSTER_NEXT_HEADING_TOP = 990

internal const val HOME_TITLE_WIDTH = 860

// The buttons above Continue watching or the lead, left to right.
internal enum class LeadButton { Play, StartOver, Details }

// Which fixed shade geometry applies to the currently shown row or lead.
internal enum class HomeZone { Continue, Poster }

// Identifies a card within a row even when Continue watching holds the same show twice (episode and special).
internal data class CardKey(
    val id: String,
    val episodeId: String?,
    val season: Int?,
    val number: Int?,
) {
    fun encode(): String = listOf(id, episodeId.orEmpty(), season?.toString().orEmpty(), number?.toString().orEmpty())
        .joinToString("\u001f")

    companion object {
        fun decode(encoded: String): CardKey? {
            if (encoded.isEmpty()) return null
            val parts = encoded.split('\u001f')
            if (parts.size != 4) return null
            return CardKey(
                id = parts[0],
                episodeId = parts[1].ifEmpty { null },
                season = parts[2].toIntOrNull(),
                number = parts[3].toIntOrNull(),
            )
        }
    }
}

internal fun SampleCard.cardKey(): CardKey {
    val episode = firstEpisode
    val kindEpisode = (kind as? SampleKind.Episode)?.episode
    return CardKey(
        id = id,
        episodeId = episode?.id,
        season = episode?.season ?: kindEpisode?.season,
        number = episode?.number ?: kindEpisode?.number,
    )
}

internal fun hasStartOver(card: SampleCard?): Boolean = card?.progress?.started == true

// One row's horizontal scroll and focused card, kept across row switches and recompositions.
// FocusRequesters are keyed by CardKey so a refresh that reorders or removes cards keeps focus attached to the right
// card instead of shifting it to a different title by list index.
internal class RowState(
    val row: SampleRow,
    place: Int = 0,
    scrolled: Int = 0,
    scrolledBy: Int = 0,
    existingScroll: LazyListState? = null,
    existingRequesters: Map<CardKey, FocusRequester> = emptyMap(),
) {
    var place by mutableIntStateOf(if (row.cards.isEmpty()) 0 else place.coerceIn(0, row.cards.lastIndex))
    val scroll = existingScroll ?: LazyListState(scrolled, scrolledBy)
    val requesters: MutableMap<CardKey, FocusRequester> = row.cards.associateTo(mutableMapOf()) { card ->
        val key = card.cardKey()
        key to (existingRequesters[key] ?: FocusRequester())
    }

    val focusedCard: SampleCard? get() = row.cards.getOrNull(place)

    fun requesterFor(key: CardKey): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    fun focusPlace(): Boolean {
        val card = focusedCard ?: return false
        return requesterFor(card.cardKey()).requestFocus(FocusDirection.Enter)
    }

    fun indexOfKey(key: CardKey): Int = row.cards.indexOfFirst { it.cardKey() == key }
}

// Where focus sits on Home: the buttons above Continue watching or the lead, Try again in the failed Continue
// watching slot, or a row index in `rows`.
internal const val ON_LEAD = -1
internal const val ON_TRY_AGAIN = -2

// Home's state: all rows kept whole (Continue watching keeps its first card and shows even with one title), an
// optional fallback lead for when Continue watching is empty or failed, the card whose title/buttons stand above the
// first slot, and the card whose picture/ground are settled behind the screen.
internal class HomeState(
    lead: SampleCard?,
    rows: List<SampleRow>,
    continueFailed: Boolean = false,
    topRow: Int = openingRow(lead, rows),
    leadButton: LeadButton = LeadButton.Play,
    headCard: SampleCard? = initialHeadCard(lead, rows),
    settledCard: SampleCard? = initialSettledCard(topRow, headCard, rows),
    // Set when a row switch asks the newly shown row to take focus after layout.
    val rowStates: MutableList<RowState> = mutableStateListOf<RowState>().also { list ->
        list.addAll(rows.map { RowState(it) })
    },
) {
    var lead by mutableStateOf(lead)
        private set

    var continueFailed by mutableStateOf(continueFailed)
        private set

    // Bumped each time a Continue watching retry fails again, so screen readers re-announce the error message.
    var continueFailureCount by mutableIntStateOf(0)
        private set

    // The rows currently shown on Home: optional Continue watching (wide = true) first, then poster rows.
    val rows: List<RowState> get() = rowStates

    // Where focus sits: ON_LEAD, ON_TRY_AGAIN, or an index into `rows`.
    var topRow by mutableIntStateOf(clampTopRow(topRow, rowStates, continueFailed, headCard))

    // Which button above Continue watching / the lead last had focus.
    var leadButton by mutableStateOf(leadButton)

    // The card shown above the first slot (Continue watching's focused card, or the fallback lead). Kept steady on
    // retry arrival while focus is elsewhere so Play never swaps into Resume under the viewer's press.
    var headCard by mutableStateOf(headCard)

    // The card whose picture, ground, and shade are currently settled on screen (or restored directly on frame 1).
    var settledCard by mutableStateOf(settledCard)

    // Counts vertical moves between Home's slots, so the screen glides smoothly to the new slot.
    var rowMoves by mutableIntStateOf(0)
        private set

    // Pending focus request to run once a row or button target is composed (e.g., after retry or row glide).
    var pendingFocus by mutableIntStateOf(0)
        private set

    val play = FocusRequester()
    val startOver = FocusRequester()
    val details = FocusRequester()
    val tryAgain = FocusRequester()

    // Whether the first row in `rows` is Continue watching.
    val hasContinueRow: Boolean get() = rowStates.firstOrNull()?.row?.wide == true

    // Whether Home's slot 0 shows a lead (either empty Continue watching or failed Continue watching) instead of CW.
    val hasLeadButtons: Boolean get() = headCard != null

    // The card whose title and facts are shown on screen right now (changes immediately with focus).
    val activeCard: SampleCard?
        get() = when {
            topRow >= 0 -> rowStates.getOrNull(topRow)?.focusedCard ?: headCard
            else -> headCard
        }

    // The active visual slot index: 0 for CW / Empty lead / Failed CW, or `topRow` when focused on a poster row.
    val activeSlot: Int
        get() = when {
            topRow < 0 -> 0
            hasContinueRow && topRow == 0 -> 0
            else -> topRow
        }

    // Whether the currently active visual slot is the Continue watching / lead zone or a poster row zone.
    // Empty CW and Failed CW use the Continue zone while focus is on Play/Details or Try again, and switch to the
    // Poster zone as soon as focus moves down into Recently added.
    val activeZone: HomeZone
        get() = if (topRow < 0 || (hasContinueRow && topRow == 0)) {
            HomeZone.Continue
        } else {
            HomeZone.Poster
        }

    // The row shown immediately peeking beneath the active slot, if any.
    val peekingRowIndex: Int?
        get() = when {
            activeZone == HomeZone.Continue && !hasContinueRow && continueFailed -> rowStates.indices.firstOrNull()
            activeZone == HomeZone.Continue && !hasContinueRow -> null // Empty CW shows Recently added whole at y 660..732+360.
            else -> (activeSlot + 1).takeIf { it <= rowStates.lastIndex }
        }

    // Which card sits in Continue watching's row when CW exists.
    val continueRow: RowState? get() = rowStates.firstOrNull()?.takeIf { it.row.wide }

    // Set by the screen as composed.
    var reducedMotion = false

    // Whether Home currently draws a wide picture behind the closed side menu.
    var showsPicture by mutableStateOf(false)

    // Whether Home currently owns focus, so background refreshes never pull focus off the side menu or Settings.
    var hasFocus = false

    // True right after returning from playback, allowing a post-play Continue watching refresh arriving on the lead
    // to swap Resume to the newly newest title. Cleared as soon as the viewer moves on Home so Resume never swaps
    // under the viewer's press.
    private var refreshMayReplaceHead = false

    fun noteReturnedFromPlay() {
        refreshMayReplaceHead = true
    }

    // Updates which button has focus on the lead/CW bar.
    fun focusLeadButton(button: LeadButton) {
        if (button != leadButton) refreshMayReplaceHead = false
        leadButton = button
        showRow(ON_LEAD)
    }

    fun showRow(index: Int) {
        val target = when {
            index == ON_TRY_AGAIN && !continueFailed -> ON_LEAD
            index >= 0 && index > rowStates.lastIndex -> rowStates.lastIndex.coerceAtLeast(ON_LEAD)
            else -> index
        }
        if (target == topRow) return
        topRow = target
        rowMoves++
    }

    // Called when focus moves inside a row. On Continue watching, updates `headCard` immediately so the title and
    // buttons above always belong to the focused card.
    fun cardFocused(rowIndex: Int, cardIndex: Int) {
        val row = rowStates.getOrNull(rowIndex) ?: return
        val clamped = cardIndex.coerceIn(0, row.row.cards.lastIndex.coerceAtLeast(0))
        if (clamped != row.place || rowIndex != topRow) refreshMayReplaceHead = false
        row.place = clamped
        if (row.row.wide) {
            row.row.cards.getOrNull(clamped)?.let { headCard = it }
        }
        showRow(rowIndex)
    }

    // Moves focus down from the buttons above slot 0: to Try again if CW failed, else the first row's saved card.
    fun focusDownFromLead(): Boolean {
        refreshMayReplaceHead = false
        if (continueFailed) {
            topRow = ON_TRY_AGAIN
            if (!tryAgain.requestFocus()) pendingFocus++
            return true
        }
        val first = rowStates.firstOrNull() ?: return false
        topRow = 0
        rowMoves++
        if (first.row.wide) {
            first.focusedCard?.let { headCard = it }
        }
        if (!first.focusPlace()) pendingFocus++
        return true
    }

    // Moves focus down from Try again to the first poster row (Recently added).
    fun focusDownFromTryAgain(): Boolean {
        refreshMayReplaceHead = false
        val first = rowStates.firstOrNull() ?: return false
        topRow = 0
        rowMoves++
        if (!first.focusPlace()) pendingFocus++
        return true
    }

    // Moves focus down from a row to the next row, if one exists.
    fun focusDownFromRow(rowIndex: Int): Boolean {
        refreshMayReplaceHead = false
        val nextIndex = rowIndex + 1
        val next = rowStates.getOrNull(nextIndex) ?: return false
        topRow = nextIndex
        rowMoves++
        if (!next.focusPlace()) pendingFocus++
        return true
    }

    // Moves focus up from a row: from row 0 (or CW) to Play/Resume (or Try again if CW failed); from later rows to
    // the row above.
    fun focusUpFromRow(rowIndex: Int): Boolean {
        refreshMayReplaceHead = false
        if (rowIndex > 0) {
            val prevIndex = rowIndex - 1
            val prev = rowStates.getOrNull(prevIndex) ?: return false
            topRow = prevIndex
            rowMoves++
            if (prev.row.wide) {
                prev.focusedCard?.let { headCard = it }
            }
            if (!prev.focusPlace()) pendingFocus++
            return true
        }
        if (continueFailed) {
            topRow = ON_TRY_AGAIN
            if (!tryAgain.requestFocus()) pendingFocus++
            return true
        }
        if (headCard == null) return false
        leadButton = LeadButton.Play
        topRow = ON_LEAD
        rowMoves++
        if (!play.requestFocus()) pendingFocus++
        return true
    }

    // Moves focus up from Try again to Play.
    fun focusUpFromTryAgain(): Boolean {
        refreshMayReplaceHead = false
        if (headCard == null) return false
        leadButton = LeadButton.Play
        topRow = ON_LEAD
        if (!play.requestFocus()) pendingFocus++
        return true
    }

    // Opening, or coming back from a title page, player, rail or rebuilt screen: restores the exact row, card and
    // button left by the viewer. Returns false if a row's card is not yet composed and needs a scroll first.
    fun focusTopRow(): Boolean {
        if (topRow == ON_TRY_AGAIN) {
            if (continueFailed && tryAgain.requestFocus()) return true
            topRow = ON_LEAD
        }
        if (topRow == ON_LEAD && headCard != null) {
            val target = when (leadButton) {
                LeadButton.StartOver -> if (hasStartOver(headCard)) startOver else play
                LeadButton.Details -> details
                LeadButton.Play -> play
            }
            if (target === startOver && startOver.requestFocus()) return true
            if (target === details && details.requestFocus()) return true
            return play.requestFocus()
        }
        val row = rowStates.getOrNull(topRow) ?: rowStates.firstOrNull() ?: return true
        if (row.focusPlace()) return true
        row.scroll.jumpToRest(row.place)
        return row.focusPlace()
    }

    // Applies updated rows/lead/continueFailed state without discarding focus or scroll state. Handles the four
    // Continue watching retry rules explicitly.
    fun update(
        newRows: List<SampleRow>,
        newLead: SampleCard?,
        newContinueFailed: Boolean,
        tryAgainHadFocus: Boolean = (topRow == ON_TRY_AGAIN),
        retryAttempted: Boolean = false,
        answeredByRetry: Boolean = true,
    ) {
        val wasFailed = continueFailed
        val oldHadCw = hasContinueRow
        val newHasCw = newRows.firstOrNull()?.wide == true
        lead = newLead
        continueFailed = newContinueFailed

        if (wasFailed && newContinueFailed && retryAttempted) {
            continueFailureCount++
        }
        if (!wasFailed && !newContinueFailed && !retryAttempted &&
            rowStates.map { it.row } == newRows && lead == newLead
        ) {
            return
        }

        // Remember current card keys so refreshes preserve the viewer's place even when earlier cards disappear.
        val oldTopRow = topRow
        val oldHeadKey = headCard?.cardKey()
        val oldFocusedRow = rowStates.getOrNull(topRow)
        val focusedRowKey = oldFocusedRow?.let { it.row.heading to it.focusedCard?.cardKey() }
        val oldFocusedPlace = oldFocusedRow?.place ?: -1
        val oldFocusedCards = oldFocusedRow?.row?.cards?.map { it.cardKey() }
        val rebuilt = newRows.map { nextRow ->
            val old = rowStates.firstOrNull { it.row.heading == nextRow.heading && it.row.wide == nextRow.wide }
            if (old == null) {
                RowState(nextRow)
            } else {
                val oldKey = old.focusedCard?.cardKey()
                val matched = oldKey?.let { key -> nextRow.cards.indexOfFirst { it.cardKey() == key } } ?: -1
                val place = if (matched >= 0) matched else old.place.coerceIn(0, nextRow.cards.lastIndex.coerceAtLeast(0))
                val scrolled = if (matched == old.place) old.scroll.firstVisibleItemIndex else place
                val scrolledBy = if (matched == old.place) old.scroll.firstVisibleItemScrollOffset else 0
                RowState(
                    nextRow,
                    place = place,
                    scrolled = scrolled,
                    scrolledBy = scrolledBy,
                    existingScroll = if (matched == old.place) old.scroll else null,
                    existingRequesters = old.requesters,
                )
            }
        }
        rowStates.clear()
        rowStates.addAll(rebuilt)

        // Retry resolved from failed state. A post-play refresh that superseded an in-flight Try again uses the
        // normal refresh path below so the newly played title updates the lead as expected.
        if (wasFailed && !newContinueFailed && answeredByRetry) {
            refreshMayReplaceHead = false
            if (newHasCw) {
                if (tryAgainHadFocus) {
                    topRow = 0
                    rowStates[0].place = 0
                    headCard = rowStates[0].row.cards.firstOrNull()
                    pendingFocus++
                    rowMoves++
                } else {
                    // Focus was elsewhere: insert CW cards, keep headCard and focus unchanged until focus enters CW.
                    if (topRow >= 0 && !oldHadCw) topRow = (topRow + 1).coerceAtMost(rowStates.lastIndex)
                }
            } else {
                // Continue watching turned out to be empty: switch to empty-CW layout.
                if (tryAgainHadFocus) {
                    topRow = ON_LEAD
                    leadButton = LeadButton.Play
                    headCard = newLead
                    pendingFocus++
                } else {
                    headCard = newLead
                }
            }
            return
        }

        // Normal refresh (e.g. after returning from playing a film).
        if (!newHasCw && oldHadCw) {
            refreshMayReplaceHead = false
            headCard = newLead
            if (oldTopRow == 0 || oldTopRow == ON_LEAD) {
                topRow = ON_LEAD
                leadButton = LeadButton.Play
                if (hasFocus) pendingFocus++
            } else if (oldTopRow > 0) {
                topRow = (oldTopRow - 1).coerceAtLeast(0)
                if (hasFocus) pendingFocus++
            }
            return
        }
        if (newHasCw && !oldHadCw) {
            if (topRow >= 0) topRow = (topRow + 1).coerceAtMost(rowStates.lastIndex)
        }
        if (newHasCw) {
            val cw = rowStates[0]
            val matchedHead = oldHeadKey?.let { cw.indexOfKey(it) } ?: -1
            if (topRow == ON_LEAD && !wasFailed && (refreshMayReplaceHead || matchedHead < 0)) {
                // Only replace the head with the newest Continue watching title when returning from playback without
                // moving first, or when the previous head card disappeared. Once the viewer has moved, keep the card
                // they selected so Resume never changes under their press.
                cw.place = 0
                headCard = cw.row.cards.firstOrNull()
            } else {
                headCard = if (matchedHead >= 0) cw.row.cards[matchedHead] else cw.focusedCard
            }
            refreshMayReplaceHead = false
        } else if (newLead != null) {
            headCard = newLead
            refreshMayReplaceHead = false
        }
        if (focusedRowKey != null) {
            val (heading, key) = focusedRowKey
            val rowIndex = rowStates.indexOfFirst { it.row.heading == heading }
            if (rowIndex >= 0) {
                topRow = rowIndex
                key?.let {
                    val idx = rowStates[rowIndex].indexOfKey(it)
                    if (idx >= 0) rowStates[rowIndex].place = idx
                }
            }
        }
        topRow = clampTopRow(topRow, rowStates, continueFailed, headCard)
        // Ensure focus never drops when a refresh removes Start over, removes the focused card, or reorders its row.
        if (topRow == ON_LEAD && leadButton == LeadButton.StartOver && !hasStartOver(headCard)) {
            leadButton = LeadButton.Play
            if (hasFocus) pendingFocus++
        } else if (topRow == ON_LEAD && oldTopRow != ON_LEAD) {
            if (hasFocus) pendingFocus++
        } else if (topRow >= 0 && hasFocus) {
            val activeRow = rowStates.getOrNull(topRow)
            val newCards = activeRow?.row?.cards?.map { it.cardKey() }
            if (activeRow != null && (
                    activeRow.place != oldFocusedPlace ||
                        newCards != oldFocusedCards ||
                        topRow != oldTopRow
                    )
            ) {
                pendingFocus++
            }
        }
        // If settled card disappeared, fall back to active card.
        settledCard = settledCard ?: activeCard
    }

    companion object {
        fun of(
            shown: List<SampleRow>,
            lead: SampleCard? = null,
            continueFailed: Boolean = false,
            onRows: Boolean = false,
        ): HomeState {
            val fallbackLead = lead ?: if (shown.firstOrNull()?.wide == true) null else shown.firstOrNull()?.cards?.firstOrNull()
            val head = if (shown.firstOrNull()?.wide == true) shown.first().cards.firstOrNull() else fallbackLead
            val startRow = if (onRows && shown.isNotEmpty()) 0 else openingRow(fallbackLead, shown)
            return HomeState(
                lead = fallbackLead,
                rows = shown,
                continueFailed = continueFailed,
                topRow = startRow,
                headCard = head,
                settledCard = if (startRow >= 0) shown.getOrNull(startRow)?.cards?.firstOrNull() else head,
            )
        }

        // Persists topRow, lead button, headCard/settledCard keys, and each row's place/key/scroll across
        // navigation, side menu, and process/activity recreation.
        fun saver(shown: List<SampleRow>, lead: SampleCard?, continueFailed: Boolean): Saver<HomeState, Any> = listSaver(
            save = { home ->
                val savedRows = home.rows.flatMap { row ->
                    listOf(
                        row.row.heading,
                        row.place,
                        row.focusedCard?.cardKey()?.encode().orEmpty(),
                        row.scroll.firstVisibleItemIndex,
                        row.scroll.firstVisibleItemScrollOffset,
                    )
                }
                listOf(
                    home.topRow,
                    home.leadButton.ordinal,
                    home.headCard?.cardKey()?.encode().orEmpty(),
                    home.settledCard?.cardKey()?.encode().orEmpty(),
                    home.continueFailed,
                    home.rows.size,
                ) + savedRows
            },
            restore = { saved ->
                val topRow = saved[0] as Int
                val button = LeadButton.entries.getOrElse(saved[1] as Int) { LeadButton.Play }
                val headKey = CardKey.decode(saved[2] as String)
                val settledKey = CardKey.decode(saved[3] as String)
                val rowCount = saved[5] as Int
                val chunks = saved.drop(6).chunked(5).take(rowCount)
                val savedByHeading = chunks.associateBy { it[0] as Int }
                val rowStates = shown.map { row ->
                    val entry = savedByHeading[row.heading]
                    if (entry == null) {
                        RowState(row)
                    } else {
                        val savedPlace = entry[1] as Int
                        val savedKey = CardKey.decode(entry[2] as String)
                        val matched = savedKey?.let { key -> row.cards.indexOfFirst { it.cardKey() == key } } ?: -1
                        val place = if (matched >= 0) matched else savedPlace.coerceIn(0, row.cards.lastIndex.coerceAtLeast(0))
                        val scrolled = if (matched == savedPlace || savedKey == null) entry[3] as Int else place
                        val scrolledBy = if (matched == savedPlace || savedKey == null) entry[4] as Int else 0
                        RowState(row, place, scrolled, scrolledBy)
                    }
                }.toMutableList()

                val fallbackLead = lead ?: if (shown.firstOrNull()?.wide == true) null else shown.firstOrNull()?.cards?.firstOrNull()
                fun findIn(key: CardKey?): SampleCard? {
                    if (key == null) return null
                    fallbackLead?.takeIf { it.cardKey() == key }?.let { return it }
                    shown.forEach { row -> row.cards.firstOrNull { it.cardKey() == key }?.let { return it } }
                    return null
                }
                val head = findIn(headKey) ?: initialHeadCard(fallbackLead, shown)
                val settled = findIn(settledKey) ?: initialSettledCard(topRow, head, shown)
                HomeState(
                    lead = fallbackLead,
                    rows = shown,
                    continueFailed = continueFailed,
                    topRow = topRow,
                    leadButton = button,
                    headCard = head,
                    settledCard = settled,
                    rowStates = rowStates,
                )
            },
        )
    }
}

private fun openingRow(lead: SampleCard?, rows: List<SampleRow>): Int = when {
    rows.firstOrNull()?.wide == true -> ON_LEAD
    lead != null -> ON_LEAD
    else -> 0
}

private fun initialHeadCard(lead: SampleCard?, rows: List<SampleRow>): SampleCard? =
    if (rows.firstOrNull()?.wide == true) rows.first().cards.firstOrNull() else lead

private fun initialSettledCard(topRow: Int, headCard: SampleCard?, rows: List<SampleRow>): SampleCard? =
    if (topRow >= 0) rows.getOrNull(topRow)?.cards?.firstOrNull() ?: headCard else headCard

private fun clampTopRow(topRow: Int, rows: List<RowState>, continueFailed: Boolean, headCard: SampleCard?): Int = when {
    topRow == ON_TRY_AGAIN && continueFailed -> ON_TRY_AGAIN
    topRow == ON_LEAD && headCard != null -> ON_LEAD
    topRow >= 0 && rows.isNotEmpty() -> topRow.coerceIn(0, rows.lastIndex)
    headCard != null -> ON_LEAD
    rows.isNotEmpty() -> 0
    else -> ON_LEAD
}

internal val HOME_CONTINUE_HEADING = SharedR.string.heading_continue_watching
