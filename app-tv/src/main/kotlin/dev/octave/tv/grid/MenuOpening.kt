package dev.octave.tv.grid

// A menu's row, in pixels: how tall it is, and how far below its top the middle of its first line of words lies.
internal class MenuRowSize(val height: Int, val middle: Int)

// How a menu's rows open, in pixels: how tall what shows of them is, and how far they are scrolled.
internal data class MenuOpening(val height: Int, val scroll: Int)

// Rows that fit the room stand whole. Others open scrolled so that the chosen one is whole, and the menu is made shorter
// until its foot falls `pastMiddle` below the middle of a row's first line: a cut row shows that more follow, which a
// foot falling between two rows would hide. `top` and `foot` are the room over the first row and under the last.
internal fun openingOf(
    rows: List<MenuRowSize>,
    chosen: Int,
    room: Int,
    top: Int,
    gap: Int,
    foot: Int,
    pastMiddle: Int,
    oneLineRow: Int,
): MenuOpening {
    val tops = rows.runningFold(top) { above, row -> above + row.height + gap }.dropLast(1)
    val content = tops.last() + rows.last().height + foot
    if (content <= room) return MenuOpening(content, scroll = 0)
    val furthest = content - room
    val roomBelow = gap + oneLineRow / 2 + pastMiddle
    val scroll = (tops[chosen] + rows[chosen].height + roomBelow - room).coerceIn(0, furthest)
    if (scroll == furthest) return MenuOpening(room, scroll)
    val cut = tops.zip(rows) { rowTop, row -> rowTop + row.middle + pastMiddle }.last { it <= scroll + room }
    return MenuOpening(cut - scroll, scroll)
}
