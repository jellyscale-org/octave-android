package dev.octave.tv.title

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import dev.octave.tv.ui.theme.OctaveColors
import dev.octave.tv.ui.theme.cornerShape
import kotlin.math.roundToInt

// A menu hung by the button that opened it, on the raised tone: under it, or over it where there is more room there,
// never past the safe area, and placed from its first frame. Focus doesn't leave it. `tallest` is the most its levels
// stand, so all of them open on one side; null takes what its content stands. `holdsFocus` turns false once a choice
// has closed it, so focus can go on before it is gone.
@Composable
internal fun MenuPanel(
    button: Rect,
    origin: Offset,
    width: Dp,
    title: String,
    padding: PaddingValues,
    tallest: Float? = null,
    arrangement: Arrangement.Vertical = Arrangement.Top,
    holdsFocus: () -> Boolean = { true },
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier
            .layout { measurable, constraints ->
                val height = tallest ?: measurable.maxIntrinsicHeight(width.roundToPx()).toFloat()
                val place = menuPlace(button, height)
                val room = place.room.roundToInt().coerceAtLeast(0)
                val menu = measurable.measure(constraints.copy(minHeight = 0, maxHeight = room))
                layout(menu.width, menu.height) {
                    val left = button.left - origin.x
                    menu.place(left.roundToInt(), (place.top(menu.height) - origin.y).roundToInt())
                }
            }
            .width(width)
            .semantics { paneTitle = title }
            .clip(cornerShape(MENU_CORNERS))
            .background(OctaveColors.surfaceRaised)
            .focusProperties { onExit = { if (holdsFocus()) cancelFocusChange() } }
            .focusGroup()
            .padding(padding),
        verticalArrangement = arrangement,
        content = content,
    )
}
