package dev.octave.tv.harness

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// The focus test holds its own copy of these: it is the oracle and must not read the harness.
private val rowLengths = listOf(12, 1, 8, 3, 20, 5, 2, 9)
private const val TABS = 5

internal fun cardLabel(row: Int, column: Int) = "row $row card $column"

@Composable
internal fun HomeScreen(returnTo: String, onOpen: (String) -> Unit) {
    val rows = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val returnTarget = remember { FocusRequester() }
    val homeTab = remember { FocusRequester() }
    var inTopBar by remember { mutableStateOf(false) }

    // Each row's place and scroll are saved here, above the LazyColumn: on leaving the screen a lazy list saves only
    // the items then visible, so state kept inside a row is lost for every row out of view.
    val places = rowLengths.indices.map { rememberSaveable { mutableIntStateOf(0) } }
    val rowScrolls = rowLengths.indices.map { rememberLazyListState() }

    BackHandler(enabled = !inTopBar) {
        scope.launch {
            rows.scrollToItem(0)
            homeTab.requestFocus()
        }
    }
    LaunchedEffect(Unit) { returnTarget.requestFocus() }

    Column(Modifier.fillMaxSize()) {
        TopBar(homeTab, Modifier.onFocusChanged { inTopBar = it.hasFocus })
        LazyColumn(
            state = rows,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 200.dp),
        ) {
            items(rowLengths.size, key = { it }) { row ->
                CardRow(row, places[row], rowScrolls[row], returnTo, returnTarget, onOpen)
            }
        }
    }
}

@Composable
private fun TopBar(homeTab: FocusRequester, modifier: Modifier) {
    // Entering the bar lands on the selected tab, not on whatever is spatially nearest.
    Row(
        modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 16.dp)
            .focusProperties { onEnter = { homeTab.requestFocus() } }.focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        repeat(TABS) { tab ->
            val requester = if (tab == 0) Modifier.focusRequester(homeTab) else Modifier
            FocusBox("tab $tab", DpSize(120.dp, 48.dp), requester)
        }
    }
}

@Composable
private fun CardRow(
    row: Int,
    placeState: MutableIntState,
    scroll: LazyListState,
    returnTo: String,
    returnTarget: FocusRequester,
    onOpen: (String) -> Unit,
) {
    var place by placeState
    val placeCard = remember { FocusRequester() }
    Column {
        BasicText("Row $row", Modifier.padding(start = 48.dp), TextStyle(color = Color.White, fontSize = 18.sp))
        LazyRow(
            state = scroll,
            // Full width, so that a short row is still the one below a card far to the right.
            modifier = Modifier.fillMaxWidth().focusRestorer(placeCard),
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(rowLengths[row], key = { it }) { column ->
                val label = cardLabel(row, column)
                var modifier = Modifier.onFocusChanged { if (it.isFocused) place = column }
                if (column == place) modifier = modifier.focusRequester(placeCard)
                if (label == returnTo) modifier = modifier.focusRequester(returnTarget)
                FocusBox(label, DpSize(160.dp, 90.dp), modifier) { onOpen(label) }
            }
        }
    }
}

@Composable
internal fun DetailsScreen(card: String) {
    val firstButton = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstButton.requestFocus() }
    Row(Modifier.fillMaxSize().padding(48.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        repeat(3) { button ->
            val requester = if (button == 0) Modifier.focusRequester(firstButton) else Modifier
            FocusBox("$card button $button", DpSize(160.dp, 48.dp), requester)
        }
    }
}

@Composable
private fun FocusBox(label: String, size: DpSize, modifier: Modifier, onClick: () -> Unit = {}) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(size)
            .onFocusChanged { focused = it.isFocused }
            .border(4.dp, if (focused) Color.White else Color.DarkGray)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = TextStyle(color = Color.White, fontSize = 14.sp))
    }
}
