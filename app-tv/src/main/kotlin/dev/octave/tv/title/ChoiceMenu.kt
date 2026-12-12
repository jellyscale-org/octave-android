package dev.octave.tv.title

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.octave.tv.grid.Icon
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveCorners
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveTokens
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.cornerShape
import dev.octave.tv.ui.theme.focusRing
import dev.octave.tv.ui.theme.isLargeText
import dev.octave.tv.ui.theme.tvDp
import kotlin.math.roundToInt
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

private val MENU_PADDING = 12.tvDp
private val ITEM_GAP = 4.tvDp
private val ITEM_PADDING_X = 20.tvDp
private val ITEM_PADDING_Y = 14.tvDp
private val CHECK_GAP = 16.tvDp
private val EDGE = 2.tvDp
private const val CHECK = 30

// Between a row and its menu.
private val BESIDE = 56.tvDp

// A value is as tall as a control.
private const val ITEM_HEIGHT = 72

// The menus at their rows, over a scrim. Each is always there, unseen and unfocusable while closed, so focus moves
// into it in the same step as it opens; focus stays inside it while it is open. `width` is in canvas pixels.
@Composable
internal fun ChoiceMenuLayer(menus: ChoiceMenus, width: Int, values: @Composable (Choice) -> List<ChoiceValue>) {
    val open = menus.open
    var last by remember { mutableStateOf(open) }
    if (open != null) last = open
    val tokens = OctaveTokens
    val duration = if (open != null) tokens.sysMotionDurationEnter else tokens.sysMotionDurationExit
    val easing = if (open != null) tokens.sysMotionEasingEnter else tokens.sysMotionEasingExit
    val shown by animateFloatAsState(
        if (open != null) 1f else 0f,
        tween(duration, easing = CubicBezierEasing(easing[0], easing[1], easing[2], easing[3])),
        label = "menu",
    )
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = shown }
                .clearAndSetSemantics {}
                .background(OctaveColors.scrim),
        )
        menus.choices.filter { it.opens }.forEach { choice ->
            ChoiceMenu(menus, choice, values(choice), width, visible = { if (last == choice) shown else 0f })
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChoiceMenu(menus: ChoiceMenus, choice: Choice, values: List<ChoiceValue>, width: Int, visible: () -> Float) {
    val open = menus.open == choice
    val shape = cornerShape(OctaveCorners.large)
    val colors = OctaveColors
    val scroll = rememberScrollState()
    val hidden = if (open) Modifier else Modifier.clearAndSetSemantics {}
    Column(
        Modifier
            .beside(choice, width)
            .graphicsLayer { alpha = visible() }
            .then(hidden)
            .background(colors.sheetFill, shape)
            .border(EDGE, colors.lineSubtle, shape)
            .focusProperties { onExit = { if (menus.open == choice) cancelFocusChange() } }
            .focusGroup(),
    ) {
        // Where they don't all fit, the values scroll to keep the focused one whole, with its ring, and show only
        // whole values.
        val shown = remember { ShownArea() }
        CompositionLocalProvider(
            LocalBringIntoViewSpec provides rememberRingInView(),
            LocalShownArea provides shown,
        ) {
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .showsItemsIn(shown)
                    .verticalScroll(scroll, enabled = false)
                    .padding(MENU_PADDING),
                verticalArrangement = Arrangement.spacedBy(ITEM_GAP),
            ) {
                values.forEachIndexed { index, value -> MenuItem(menus, choice, index, value) }
            }
        }
        if (isLargeText() && scroll.maxValue > 0) {
            MoreBelow(scroll.canScrollForward, Modifier.padding(start = MENU_PADDING))
        }
    }
}

// Beside its row, level with it, moved up where it would pass the safe area's foot. At large text it takes the
// room to the right of the row, and is never taller than the safe area.
private fun Modifier.beside(choice: Choice, width: Int): Modifier = layout { measurable, constraints ->
    val insetX = Tokens.sysSpaceInsetX.tvDp.roundToPx()
    val insetY = Tokens.sysSpaceInsetY.tvDp.roundToPx()
    val row = choice.rowBounds
    val x = row.right.roundToInt() + BESIDE.roundToPx()
    val room = (constraints.maxWidth - insetX - x).coerceAtLeast(0)
    val menuWidth = width.tvDp.roundToPx().coerceAtMost(room)
    val tallest = (constraints.maxHeight - 2 * insetY).coerceAtLeast(0)
    val placeable = measurable.measure(Constraints(menuWidth, menuWidth, 0, tallest))
    val lowest = (constraints.maxHeight - insetY - placeable.height).coerceAtLeast(insetY)
    val y = row.top.roundToInt().coerceIn(insetY, lowest)
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(x, y) }
}

// A value: the check and rose words on the one in use, what it means under it. Select chooses it and closes the menu.
@Composable
private fun MenuItem(menus: ChoiceMenus, choice: Choice, index: Int, value: ChoiceValue) {
    var focused by remember { mutableStateOf(false) }
    val chosen = choice.chosen == index
    val colors = OctaveColors
    Row(
        Modifier
            .fillMaxWidth()
            .drawnOnlyWhole()
            // A value with what it means under it is drawn at least a full touch target tall, so the bounds
            // reported for it are the bounds its ring is drawn round.
            .heightIn(min = if (value.help != null) maxOf(scaled(ITEM_HEIGHT), 48.dp) else scaled(ITEM_HEIGHT))
            .focusRequester(choice.items[index])
            .focusProperties { canFocus = menus.open == choice }
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) menus.focused(index)
            }
            .semantics { contentDescription = listOfNotNull(value.words, value.help).joinToString(", ") }
            .selectable(chosen, interactionSource = null, indication = null, role = Role.RadioButton) {
                menus.choose(choice, index)
            }
            .focusRing(focused, colors.focusRing)
            .padding(horizontal = ITEM_PADDING_X, vertical = ITEM_PADDING_Y),
        horizontalArrangement = Arrangement.spacedBy(CHECK_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(scaled(CHECK))) {
            if (chosen) Icon(SharedR.drawable.ic_check, scaled(CHECK), colors.textAccent)
        }
        val words = if (chosen) colors.textAccent else colors.textPrimary
        Column(Modifier.weight(1f)) {
            OctaveText(value.words, OctaveType.label, color = words)
            value.help?.let { OctaveText(it, OctaveType.meta, color = colors.textSecondary) }
        }
    }
}
