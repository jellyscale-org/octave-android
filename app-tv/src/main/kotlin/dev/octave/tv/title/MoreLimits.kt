package dev.octave.tv.title

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.octave.playback.PictureLimit
import dev.octave.tv.grid.Icon
import dev.octave.tv.settings.KeptSettings
import dev.octave.tv.settings.LIMIT_CHOICES
import dev.octave.tv.settings.LocalPictureLimit
import dev.octave.tv.settings.limitName
import dev.octave.tv.sharedWords
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.OctaveText
import dev.octave.tv.ui.theme.OctaveType
import dev.octave.tv.ui.theme.tvDp
import kotlinx.coroutines.launch
import dev.octave.design.OctaveTokensTvDark as Tokens
import dev.octave.design.R as SharedR

// The picture limit in More: Settings' own, for everything played on this TV, so its row and its choices both say so.

private val DIVIDER_HEIGHT = 2.tvDp

// From the Version row to the line, and from the line to the words under it, less the gap between rows.
private val DIVIDER_GAP = Tokens.sysSpaceS.tvDp - MENU_ROW_GAP
private val NOTE_GAP = Tokens.sysSpaceXs.tvDp

// Sets what is for this title apart from what is for every title.
@Composable
internal fun LimitDivider() {
    Box(
        Modifier
            .padding(horizontal = Tokens.sysSpaceM.tvDp, vertical = DIVIDER_GAP)
            .fillMaxWidth()
            .height(DIVIDER_HEIGHT)
            .background(OctaveColors.lineSubtle),
    )
}

// "Every film and show" over Picture limit and the limit in use, heard as one.
@Composable
internal fun LimitRow(menu: MoreMenu) {
    val inUse = LocalPictureLimit.current()
    val name = sharedWords(SharedR.string.settings_picture_limit)
    val value = limitName(inUse)
    OctaveText(
        sharedWords(SharedR.string.picture_limit_for),
        OctaveType.meta,
        Modifier.padding(horizontal = Tokens.sysSpaceM.tvDp).clearAndSetSemantics {},
        color = OctaveColors.textSecondary,
    )
    val spoken = listOf(name, value, sharedWords(SharedR.string.a11y_picture_limit_for)).joinToString(", ")
    OpensRow(menu, menu.limitRow, name, value, spoken, onClick = { menu.openLimits(inUse) })
}

// Headed "Picture limit", with what it is kept for: the six choices, the one in use checked. The heading and its words
// stay as the choices scroll.
@Composable
internal fun ColumnScope.Limits(menu: MoreMenu) {
    OctaveText(
        sharedWords(SharedR.string.settings_picture_limit),
        OctaveType.body.copy(fontSize = (HEADING_SIZE / 2f).sp, fontWeight = FontWeight.SemiBold),
        Modifier.padding(top = MENU_RING_REACH).semantics { heading() },
    )
    OctaveText(
        sharedWords(SharedR.string.picture_limit_kept_for),
        OctaveType.meta,
        Modifier.padding(top = NOTE_GAP, bottom = MENU_HEADING_GAP - MENU_RING_REACH),
        color = OctaveColors.textSecondary,
    )
    MenuRows {
        LIMIT_CHOICES.forEachIndexed { index, choice -> LimitItem(menu, index, choice) }
    }
}

@Composable
private fun LimitItem(menu: MoreMenu, index: Int, choice: PictureLimit?) {
    val context = LocalContext.current.applicationContext
    val store = remember { KeptSettings.of(context) }
    val scope = rememberCoroutineScope()
    val name = limitName(choice)
    val inUse = choice == LocalPictureLimit.current()
    MenuRow(
        menu.limits[index],
        name,
        onFocused = { menu.focused(menu.limits[index]) },
        onClick = {
            menu.holdPresses()
            scope.launch {
                // shortcut: a save that fails leaves Play's line as it was, saying nothing; say so once the design
                // words it.
                store.choosePictureLimit(choice)
                menu.close()
            }
        },
        selected = inUse,
    ) {
        val style = if (inUse) OctaveType.body.copy(fontWeight = FontWeight.SemiBold) else OctaveType.body
        OctaveText(name, style, Modifier.weight(1f))
        if (inUse) Icon(SharedR.drawable.ic_check, MENU_ICON_SIZE.tvDp, OctaveColors.textPrimary)
    }
}
