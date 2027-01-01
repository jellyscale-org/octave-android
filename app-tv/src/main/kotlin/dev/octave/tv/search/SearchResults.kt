package dev.octave.tv.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.octave.tv.CaptionBlocks
import dev.octave.tv.NoChasing
import dev.octave.tv.PictureBlock
import dev.octave.tv.Placeholders
import dev.octave.tv.actionSentence
import dev.octave.tv.grid.Poster
import dev.octave.tv.grid.PosterCard
import dev.octave.tv.grid.RowScroller
import dev.octave.tv.grid.isVerticalPress
import dev.octave.tv.showsWhole
import dev.octave.tv.signin.ButtonLook
import dev.octave.tv.signin.SignInButton
import dev.octave.tv.ui.theme.PICTURE_LIFT
import dev.octave.tv.ui.theme.isReducedMotion
import dev.octave.tv.ui.theme.liftedRingReach
import dev.octave.tv.home.pictureHeight
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.LocalPictureMarks
import dev.octave.tv.sample.SampleTitle
import dev.octave.tv.settings.LocalPictureLimit
import dev.octave.tv.sharedWords
import dev.octave.tv.spokenWithPictureMark
import dev.octave.tv.title.LocalSetTitleWatched
import dev.octave.tv.title.SingleWatchedMenuOverlay
import dev.octave.tv.title.SingleWatchedMenuState
import dev.octave.tv.title.WatchedMenuItem
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// Where the results start on the 1080 canvas, three posters across beside the keyboard.
internal const val RESULTS_START = 712
private const val RESULTS_TOP = 72
private const val ACROSS = 3

// The room the list keeps at its edges for a focused poster's lifted ring.
private const val RING_ROOM = 32

private val poster = Tokens.sysSizePosterWidth
private val gutter = Tokens.sysSpaceGutter.tvDp

// A focused poster's lifted ring, which the row at the top keeps inside the safe area; the row above it is cut there.
private val ringReach = liftedRingReach(pictureHeight(poster.tvDp, wide = false), PICTURE_LIFT)

// What Search shows beside the keyboard: the hint, the results, no match, or that it couldn't search.
@Composable
internal fun SearchResults(
    search: SearchState,
    server: String?,
    tryAgain: FocusRequester,
    onOpen: (SampleTitle) -> Unit,
) {
    when (val shown = search.shown) {
        SearchShown.Hint -> InPlace {
            OctaveText(sharedWords(SharedR.string.search_hint), OctaveType.body, color = OctaveColors.textSecondary)
        }
        is SearchShown.NoMatch -> NoMatch(search, shown.query)
        is SearchShown.Searched -> Searched(search, shown.loader, server, tryAgain, onOpen)
    }
}

@Composable
private fun Searched(
    search: SearchState,
    loader: SearchLoader,
    server: String?,
    tryAgain: FocusRequester,
    onOpen: (SampleTitle) -> Unit,
) {
    when (val list = loader.shown) {
        is SearchList.Loading -> {
            if (list.earlier.isEmpty()) {
                // Where the first row's posters will stand.
                Box(Modifier.padding(start = RESULTS_START.tvDp, top = (Tokens.sysSpaceInsetY + ringReach).tvDp)) {
                    Placeholders(loading = true) { PlaceholderRow() }
                }
                return
            }
            ResultList(search, loader, list.earlier, more = false, onOpen)
        }
        is SearchList.Ready -> {
            if (list.titles.isEmpty() && list.complete) {
                NoMatch(search, loader.query)
                return
            }
            ResultList(search, loader, list.titles, more = !list.complete && !list.pageFailed, onOpen)
            Announce(sharedWords(SharedR.string.search_results_for, "query" to loader.query))
        }
        is SearchList.Problem -> Failed(search, list.problem, server, tryAgain)
    }
}

// Posters three across in the server's order, and a row of placeholders while more are coming. More are asked for
// as the last row comes into view. The list moves a whole row at a time, as the Films grid does, with the focused row
// at the top; a row cut by the safe area's foot shows its pictures only.
@Composable
private fun ResultList(
    search: SearchState,
    loader: SearchLoader,
    titles: List<SampleTitle>,
    more: Boolean,
    onOpen: (SampleTitle) -> Unit,
) {
    val rows = titles.chunked(ACROSS)
    val list = search.list
    val scope = rememberCoroutineScope()
    val scroller = remember(list) { RowScroller(list, scope) { row -> row } }
    val reducedMotion = isReducedMotion()
    val setWatched = LocalSetTitleWatched.current
    val filmMenu = remember(search) { SingleWatchedMenuState() }
    var filmMenuReturn by remember(search) { mutableStateOf<Int?>(null) }
    LaunchedEffect(filmMenu.isOpen) {
        if (filmMenu.isOpen) {
            filmMenuReturn = search.lastResult
        } else {
            val target = filmMenuReturn ?: return@LaunchedEffect
            filmMenuReturn = null
            withFrameNanos {}
            search.result(target).requestFocus()
        }
    }
    val onHoldFilm: ((WatchedMenuItem, Boolean) -> Unit)? = if (setWatched != null) {
        { item, byHold -> filmMenu.open(item, openedByHold = byHold) }
    } else {
        null
    }
    val focusedRow = (search.lastResult ?: 0) / ACROSS
    val pictureMarks = LocalPictureMarks.current
    val pictureLimit = LocalPictureLimit.current()
    if (pictureMarks != null) {
        val visitTried = remember(loader) { mutableSetOf<String>() }
        LaunchedEffect(loader, titles, pictureMarks, pictureMarks.contextVersion, pictureLimit) {
            if (pictureLimit != null) return@LaunchedEffect
            val filmIds = titles.filterIsInstance<SampleTitle.Film>().map { it.id }
            if (filmIds.isNotEmpty()) pictureMarks.request(filmIds, visitTried)
        }
    }
    LaunchedEffect(scroller, scroller.moves) { scroller.follow(focusedRow, reducedMotion, this) }
    // Results that came after Try again take focus at the first.
    LaunchedEffect(loader) {
        if (!search.takeFirstResultFocus()) return@LaunchedEffect
        withFrameNanos {}
        search.result(0).requestFocus()
    }
    LaunchedEffect(loader, list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
            .collect { row -> row?.let { loader.reach(it * ACROSS + ACROSS - 1) } }
    }
    Box(Modifier.fillMaxSize()) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides NoChasing) {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .padding(start = (RESULTS_START - RING_ROOM).tvDp, top = Tokens.sysSpaceInsetY.tvDp)
                .onPreviewKeyEvent {
                    if (it.isVerticalPress()) scroller.catchUp()
                    false
                },
            state = list,
            contentPadding = PaddingValues(
                start = RING_ROOM.tvDp,
                top = ringReach.tvDp,
                bottom = Tokens.sysSpaceInsetY.tvDp,
            ),
            verticalArrangement = Arrangement.spacedBy(gutter),
        ) {
            resultRows(search, loader, rows, scroller, onOpen, onHoldFilm)
            if (more) item { Placeholders(loading = true) { PlaceholderRow() } }
        }
    }
    if (setWatched != null) {
        SingleWatchedMenuOverlay(
            menu = filmMenu,
            onSetWatched = setWatched,
            onSucceeded = { _, _ -> },
            onClose = { filmMenu.close() },
            heldContent = { item ->
                val title = titles.firstOrNull { it.id == item.id } ?: return@SingleWatchedMenuOverlay
                Poster(title, poster.tvDp, focused = true, showTitle = { true })
            },
        )
    }
    }
}

private fun LazyListScope.resultRows(
    search: SearchState,
    loader: SearchLoader,
    rows: List<List<SampleTitle>>,
    scroller: RowScroller,
    onOpen: (SampleTitle) -> Unit,
    onHoldFilm: ((WatchedMenuItem, openedByHold: Boolean) -> Unit)? = null,
) {
    itemsIndexed(rows) { row, shown ->
        val whole by remember(search.list) { derivedStateOf { search.list.showsWhole(row) } }
        Row(horizontalArrangement = Arrangement.spacedBy(gutter)) {
            shown.forEachIndexed { column, title ->
                val index = row * ACROSS + column
                PosterCard(
                    title,
                    poster,
                    showWords = { whole || row == (search.lastResult ?: 0) / ACROSS },
                    onSelect = { onOpen(title) },
                    modifier = Modifier
                        .focusRequester(search.result(index))
                        .focusProperties { if (column == 0) left = search.keyBesideResults() }
                        .onFocusChanged {
                            if (!it.isFocused) return@onFocusChanged
                            val from = (search.lastResult ?: 0) / ACROSS
                            scroller.move(from = from, to = row, rowAtTop = search.list.firstVisibleItemIndex)
                            search.focusedResult(index)
                            if (row == rows.lastIndex) loader.retryPage()
                        },
                    meta = searchMeta(title),
                    spoken = spokenWithPictureMark(
                        searchSpoken(title),
                        if (title is SampleTitle.Film) LocalPictureMarks.current?.markOf(title.id) else null,
                    ),
                    // Search cannot tell watched state, so film posters always offer Mark as watched.
                    watchedState = false,
                    onHoldWatched = onHoldFilm,
                    metaMarkId = if (title is SampleTitle.Film) title.id else null,
                    metaKnownMaxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun PlaceholderRow() {
    Row(horizontalArrangement = Arrangement.spacedBy(gutter)) {
        repeat(ACROSS) {
            Column {
                val tall = pictureHeight(poster.tvDp, wide = false)
                PictureBlock(poster.tvDp, tall)
                CaptionBlocks(tall)
            }
        }
    }
}

// "No matches for “zzqx”", and what to try.
@Composable
private fun NoMatch(search: SearchState, query: String) {
    InPlace {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp)) {
            OctaveText(
                sharedWords(SharedR.string.search_no_matches, "query" to query),
                OctaveType.cardTitle,
                Modifier.semantics { heading() },
            )
            OctaveText(
                sharedWords(SharedR.string.search_no_matches_body),
                OctaveType.body,
                color = OctaveColors.textSecondary,
            )
        }
    }
    Announce(sharedWords(SharedR.string.search_no_matches_for, "query" to query))
}

// "Couldn't search right now." as quietly as no match: the heading, then what the server's action asks, or Try again,
// focused, where asking again may help.
@Composable
private fun Failed(search: SearchState, problem: Loaded.Problem, server: String?, tryAgain: FocusRequester) {
    val sentence = actionSentence(problem, server)
    LaunchedEffect(problem) {
        if (sentence == null) tryAgain.requestFocus() else search.back()
    }
    InPlace {
        Column(verticalArrangement = Arrangement.spacedBy(Tokens.sysSpaceS.tvDp)) {
            OctaveText(sharedWords(SharedR.string.search_failed), OctaveType.cardTitle, Modifier.semantics { heading() })
            if (sentence != null) {
                OctaveText(sentence, OctaveType.body, color = OctaveColors.textSecondary)
                return@Column
            }
            SignInButton(
                sharedWords(SharedR.string.action_try_again),
                tryAgain,
                ButtonLook.Primary,
                Modifier.padding(top = Tokens.sysSpaceM.tvDp),
                roomForLift = false,
                onClick = search::retry,
            )
        }
    }
}

// Words where the results go.
@Composable
private fun InPlace(content: @Composable () -> Unit) {
    Box(Modifier.padding(start = RESULTS_START.tvDp, top = RESULTS_TOP.tvDp, end = Tokens.sysSpaceInsetX.tvDp)) {
        content()
    }
}

// Said by a screen reader as it changes: what the search found.
@Composable
private fun Announce(words: String) {
    Box(
        Modifier
            .size(2.tvDp)
            .semantics {
                contentDescription = words
                liveRegion = LiveRegionMode.Polite
            },
    )
}
