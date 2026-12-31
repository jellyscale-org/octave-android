package dev.octave.tv.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.octave.playback.PictureLimit
import dev.octave.tv.grid.Icon
import dev.octave.tv.rememberKeptWhole
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.LIMIT_CHOICES
import dev.octave.tv.settings.MENU_HEADING
import dev.octave.tv.settings.limitName
import dev.octave.tv.settings.limitNeeds
import dev.octave.tv.sharedWords
import dev.octave.tv.title.DIM
import dev.octave.tv.title.HIDDEN_FADE
import dev.octave.tv.title.MENU_PADDING
import dev.octave.tv.title.MenuPanel
import dev.octave.tv.title.MenuRow
import dev.octave.tv.title.fadesWhereHidden
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.FOCUS_RING_REACH
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.tokenColor
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.launch
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val MENU_WIDTH = 560.tvDp
private val ROW_GAP = Tokens.sysSpaceXs.tvDp
private val HEADING_GAP = Tokens.sysSpaceM.tvDp
private val RING_REACH = FOCUS_RING_REACH.tvDp
private val CHECK_SIZE = 30.tvDp

// 48 dp: a shorter row is reported as a touch target that reaches over its neighbors.
private val CHOICE_HEIGHT = 96.tvDp

// The Picture limit row of How it plays and the menu it opens: this TV's limit, or none.
internal class LimitRow {
    val row = FocusRequester()
    val choices = LIMIT_CHOICES.map { FocusRequester() }

    // Where the row is on screen, so the menu hangs by it.
    var bounds by mutableStateOf(Rect.Zero)

    // How a choice is saved, and the film started again under it.
    var save: (Picked) -> Unit = {}

    // The choice made here, which stands ahead of the store's word for it.
    var picked by mutableStateOf<Picked?>(null)
        private set

    // A choice that starts the film again is on its way to the store.
    var startingAgain by mutableStateOf(false)
        private set

    fun pick(limit: PictureLimit?, startsAgain: Boolean): Picked {
        val choice = Picked(limit)
        picked = choice
        startingAgain = startsAgain
        return choice
    }

    // The store's answer to a choice: it was kept, or not.
    fun answered(choice: Picked, kept: Boolean) {
        // An earlier choice may come back while a newer one is on its way.
        if (picked !== choice) return
        if (!kept) picked = null
        startingAgain = false
    }

    // On the summary, focus rests on this row rather than on Technical details.
    var onRow = false

    // Whether the foot's rows are one above the other, as the panel last laid them out.
    var stacked = false

    // The menu's choice that focus is on, or goes to once the menu is drawn.
    var focused = 0
        private set
    var drawn = false

    fun focus(index: Int) {
        focused = index.coerceIn(0, choices.lastIndex)
        if (drawn) choices[focused].requestFocus()
    }
}

// One choice made in the menu, its limit null for none. The same limit chosen twice is two choices.
internal class Picked(val limit: PictureLimit?)

// The menu over How it plays, above its row: the six choices, the one in use checked. The screen is dimmed behind it
// but for the row, drawn again filled in the text tone.
@Composable
internal fun PictureLimitMenu(controls: PlayerControls, feed: FilmFeed) {
    val menu = controls.limitRow
    SaveChoices(menu, feed)
    if (!controls.infoOpen || controls.infoLevel != InfoLevel.Limit) return
    DisposableEffect(menu) {
        menu.drawn = true
        menu.focus(menu.focused)
        // The menu holds focus while it is drawn, so its row takes it once the menu has gone.
        onDispose {
            menu.drawn = false
            if (controls.infoOpen) controls.focusInfo()
        }
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val heading = sharedWords(SharedR.string.settings_picture_limit)
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }) {
        Box(Modifier.fillMaxSize().background(DIM).clearAndSetSemantics {})
        OpenRow(controls, origin)
        val open = { controls.infoLevel == InfoLevel.Limit }
        MenuPanel(menu.bounds, origin, MENU_WIDTH, heading, PaddingValues(MENU_PADDING), holdsFocus = open) {
            Choices(controls, heading)
        }
    }
}

@Composable
private fun SaveChoices(menu: LimitRow, feed: FilmFeed) {
    val context = LocalContext.current.applicationContext
    val store = remember { KeptSettings.of(context) }
    val scope = rememberCoroutineScope()
    SideEffect {
        // shortcut: a save that fails leaves the film and the row as they were, saying nothing; say so once the design
        // words it.
        menu.save = { choice ->
            scope.launch {
                val kept = store.choosePictureLimit(choice.limit)
                if (kept) feed.relimit(choice.limit)
                menu.answered(choice, kept)
            }
        }
    }
}

// The row's face while its menu is open, above the dim; the row itself keeps its name.
@Composable
private fun OpenRow(controls: PlayerControls, origin: Offset) {
    val density = LocalDensity.current.density
    val bounds = controls.limitRow.bounds
    Row(
        Modifier
            .offset(x = ((bounds.left - origin.x) / density).dp, y = ((bounds.top - origin.y) / density).dp)
            .size((bounds.width / density).dp, (bounds.height / density).dp)
            .clearAndSetSemantics {}
            .background(OctaveColors.textPrimary, cornerShape(OctaveCorners.small))
            .padding(horizontal = FOOT_ROW_PADDING_X),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FootRowFace(
            words = sharedWords(SharedR.string.settings_picture_limit),
            color = tokenColor(Tokens.refColorAmbientNeutralGround),
            value = limitName(controls.limitInUse()),
        )
    }
}

// The heading stays; where the screen can't hold the choices, they scroll under it.
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ColumnScope.Choices(controls: PlayerControls, heading: String) {
    OctaveText(
        heading,
        MENU_HEADING,
        Modifier.padding(bottom = HEADING_GAP - RING_REACH).semantics { heading() },
    )
    val scroll = rememberScrollState()
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberKeptWhole(HIDDEN_FADE, HIDDEN_FADE)) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .fadesWhereHidden(scroll, OctaveColors.surfaceRaised)
                .verticalScroll(scroll)
                .padding(RING_REACH),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
        ) {
            LIMIT_CHOICES.forEachIndexed { index, choice -> ChoiceItem(controls, index, choice) }
        }
    }
    OctaveText(
        sharedWords(SharedR.string.picture_limit_kept),
        OctaveType.meta,
        Modifier.padding(top = HEADING_GAP - RING_REACH),
        color = OctaveColors.textSecondary,
    )
}

@Composable
private fun ChoiceItem(controls: PlayerControls, index: Int, choice: PictureLimit?) {
    val menu = controls.limitRow
    val name = limitName(choice)
    val needs = limitNeeds(choice)
    val chosen = choice == controls.limitInUse()
    MenuRow(
        menu.choices[index],
        "$name, $needs",
        onFocused = { menu.focus(index) },
        onClick = { controls.chooseLimit(choice) },
        selected = chosen,
    ) {
        val style = if (chosen) OctaveType.body.copy(fontWeight = FontWeight.SemiBold) else OctaveType.body
        Column(Modifier.weight(1f).heightIn(min = CHOICE_HEIGHT), Arrangement.Center) {
            OctaveText(name, style, color = OctaveColors.textPrimary)
            OctaveText(needs, OctaveType.meta, color = OctaveColors.textSecondary)
        }
        if (chosen) Icon(SharedR.drawable.ic_check, CHECK_SIZE, OctaveColors.textPrimary)
    }
}
