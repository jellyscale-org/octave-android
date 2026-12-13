package dev.octave.tv

import android.graphics.Bitmap
import kotlin.math.abs

// The focus ring as it is drawn, read from a screen's pixels: by the Robolectric tests and by the focus gate on a
// device alike. A ring is drawn where its rose closes all the way round what has focus, and it is where the box
// of that rose is; rose that does not close, as scattered pixels, a gap or a cut edge leave, is no ring.

// A screen's pixels as ARGB, row by row.
internal class Pixels(val width: Int, val height: Int, private val argb: IntArray) {
    operator fun get(column: Int, line: Int): Int = argb[line * width + column]
}

internal fun Bitmap.pixels(): Pixels {
    val argb = IntArray(width * height)
    getPixels(argb, 0, width, 0, 0, width, height)
    return Pixels(width, height, argb)
}

// A box of pixels, both ends included.
internal data class PixelBox(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left + 1
    val height get() = bottom - top + 1
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2

    fun grown(by: Int) = PixelBox(left - by, top - by, right + by, bottom + by)

    fun isInside(other: PixelBox) =
        left >= other.left && top >= other.top && right <= other.right && bottom <= other.bottom

    // Whether every edge is on or between the same edge of `one` and of `other`.
    fun isBetween(one: PixelBox, other: PixelBox) = listOf(
        Triple(left, one.left, other.left),
        Triple(top, one.top, other.top),
        Triple(right, one.right, other.right),
        Triple(bottom, one.bottom, other.bottom),
    ).all { (edge, first, second) -> edge in minOf(first, second)..maxOf(first, second) }

    // Whether every edge is out past the same edge of `other`.
    fun isOutside(other: PixelBox) = left < other.left && top < other.top && right > other.right && bottom > other.bottom

    fun isNear(other: PixelBox, slack: Int) = abs(left - other.left) <= slack && abs(top - other.top) <= slack &&
        abs(right - other.right) <= slack && abs(bottom - other.bottom) <= slack
}

// A closed ring: the box its rose takes, and the box of the ground it closes round.
internal class Ring(val outer: PixelBox, val inner: PixelBox)

// What `ringProblem` answers for a ring still on its way from its unlifted place to its lifted one.
internal const val NOT_YET_LIFTED = "RING NOT YET LIFTED"

// Why the ring expected at `expected`, the outer edge of its stroke `stroke` pixels wide, is not drawn there whole,
// inside `safe`; null where it is. `slack` is the pixels of rounding allowed at each edge. The ring is found from
// the middle of its left edge: past its rose, the ground inside it is filled outward, and must not reach past the
// ring's room, so the rose closes round it; the rose round that ground is the ring, and must be where it was
// expected and inside the safe area.
//
// Where the ring lifts, `unlifted` is where it would be without its lift. A ring is lifted only where every edge has
// moved out past its unlifted place: a small control's lift moves its ring less than the slack, and the screen draws
// its outermost pixel too faint to read, so a lifted ring can read as near its unlifted place as its lifted one. A
// ring inside the safe area with every edge on or between its two places is `NOT_YET_LIFTED`, a lift not yet drawn;
// anywhere else it is not round focus.
internal fun Pixels.ringProblem(
    expected: PixelBox,
    stroke: Int,
    safe: PixelBox,
    isRose: (Int) -> Boolean,
    slack: Int = 2,
    unlifted: PixelBox? = null,
): String? {
    val ring = ringAt(expected, unlifted ?: expected, stroke, slack, isRose) ?: return "NO VISIBLE FOCUS RING"
    val drawn = ring.outer
    val lifted = unlifted == null || drawn.isOutside(unlifted)
    if (lifted && drawn.isNear(expected, slack)) {
        if (!drawn.isInside(safe)) return "OUTSIDE THE SAFE AREA: ring drawn at $drawn"
        return null
    }
    if (unlifted != null && drawn.isBetween(unlifted, expected) && drawn.isInside(safe)) {
        return "$NOT_YET_LIFTED: drawn at $drawn, from $unlifted to $expected"
    }
    if (unlifted != null && drawn.isNear(expected, slack)) return "RING NOT LIFTED: drawn at $drawn, expected at $expected"
    return "RING NOT ROUND FOCUS: drawn at $drawn, expected at $expected"
}

// The ring is looked for from the left edge of where it is expected, or of where it would be unlifted, whichever is
// further left, to past the other: a ring partway through its lift is between the two.
private fun Pixels.ringAt(expected: PixelBox, unlifted: PixelBox, stroke: Int, slack: Int, isRose: (Int) -> Boolean): Ring? {
    val line = expected.centerY
    if (line !in 0 until height) return null
    val from = minOf(expected.left, unlifted.left) - slack
    val reach = maxOf(expected.left, unlifted.left) + stroke + 2 * slack
    val roseAt = (maxOf(from, 0)..minOf(reach, width - 1)).firstOrNull { isRose(this[it, line]) } ?: return null
    val insideAt = (roseAt until minOf(expected.right, width)).firstOrNull { !isRose(this[it, line]) } ?: return null
    return closedRingFrom(insideAt, line, expected.grown(slack + stroke), stroke, isRose)
}

// Whether any focus ring is drawn on the screen, or wholly inside `area`: a closed rose outline at least `least`
// pixels across inside, its band no thicker than `band`, so a rose disc with a mark on it, or a filled icon, is not
// taken for one.
internal fun Pixels.anyRing(
    least: Int,
    band: Int,
    isRose: (Int) -> Boolean,
    area: PixelBox = PixelBox(0, 0, width - 1, height - 1),
): Ring? {
    val seen = BooleanArray(width * height)
    for (line in maxOf(area.top, 0)..minOf(area.bottom, height - 1) step 2) {
        for (column in maxOf(area.left, 0)..minOf(area.right, width - 1)) {
            if (seen[line * width + column] || !isRose(this[column, line])) continue
            val box = roseBox(column, line, seen, isRose)
            if (box.width < least || box.height < least) continue
            val ring = ringAt(box, box, band, 0, isRose) ?: continue
            val thin = ring.inner.left - ring.outer.left <= band && ring.outer.right - ring.inner.right <= band &&
                ring.inner.top - ring.outer.top <= band && ring.outer.bottom - ring.inner.bottom <= band
            if (thin && ring.inner.width >= least && ring.outer.isInside(area)) return ring
        }
    }
    return null
}

// The ground round (`column`, `line`) filled outward through every pixel that isn't rose, side to side and up and down, and
// the rose that bounds it, out to `band` pixels from that ground: rose that merely touches the ring, as a rose letter
// beside it, is not the ring. Null where the fill reaches the edge of `room` or of the screen, so the rose is open.
internal fun Pixels.closedRingFrom(column: Int, line: Int, room: PixelBox, band: Int, isRose: (Int) -> Boolean): Ring? {
    val area = PixelBox(maxOf(room.left, 0), maxOf(room.top, 0), minOf(room.right, width - 1), minOf(room.bottom, height - 1))
    if (column !in area.left..area.right || line !in area.top..area.bottom || isRose(this[column, line])) return null
    val inside = BooleanArray(area.width * area.height)
    val rose = mutableListOf<Int>()
    val queue = ArrayDeque<Int>()
    fun visit(px: Int, py: Int) {
        val index = (py - area.top) * area.width + (px - area.left)
        if (inside[index]) return
        if (isRose(this[px, py])) {
            rose.add(py * width + px)
            return
        }
        inside[index] = true
        queue.addLast(py * width + px)
    }
    visit(column, line)
    var bounds = PixelBox(column, line, column, line)
    while (queue.isNotEmpty()) {
        val at = queue.removeFirst()
        val px = at % width
        val py = at / width
        if (px == area.left || px == area.right || py == area.top || py == area.bottom) return null
        bounds = PixelBox(minOf(bounds.left, px), minOf(bounds.top, py), maxOf(bounds.right, px), maxOf(bounds.bottom, py))
        visit(px - 1, py)
        visit(px + 1, py)
        visit(px, py - 1)
        visit(px, py + 1)
    }
    return Ring(bandBox(rose, band, area, isRose), bounds)
}

// The box of the rose within `band` pixels of `edge`, corner to corner too, inside `area`.
private fun Pixels.bandBox(edge: List<Int>, band: Int, area: PixelBox, isRose: (Int) -> Boolean): PixelBox {
    val seen = edge.toMutableSet()
    var front = edge
    repeat(band - 1) {
        front = front.flatMap { at ->
            val px = at % width
            val py = at / width
            (-1..1).flatMap { dy -> (-1..1).map { dx -> (px + dx) to (py + dy) } }
                .filter { (nx, ny) -> nx in area.left..area.right && ny in area.top..area.bottom && isRose(this[nx, ny]) }
                .map { (nx, ny) -> ny * width + nx }
                .filter(seen::add)
        }
    }
    return PixelBox(
        seen.minOf { it % width },
        seen.minOf { it / width },
        seen.maxOf { it % width },
        seen.maxOf { it / width },
    )
}

// The box of the rose joined to (`column`, `line`), corner to corner too, inside `area`. A pixel already `seen` adds nothing.
private fun Pixels.roseBox(column: Int, line: Int, seen: BooleanArray, isRose: (Int) -> Boolean): PixelBox {
    val area = PixelBox(0, 0, width - 1, height - 1)
    var box = PixelBox(column, line, column, line)
    if (seen[line * width + column]) return box
    seen[line * width + column] = true
    val queue = ArrayDeque(listOf(line * width + column))
    while (queue.isNotEmpty()) {
        val at = queue.removeFirst()
        val px = at % width
        val py = at / width
        box = PixelBox(minOf(box.left, px), minOf(box.top, py), maxOf(box.right, px), maxOf(box.bottom, py))
        for (dy in -1..1) for (dx in -1..1) {
            val nx = px + dx
            val ny = py + dy
            if (nx !in area.left..area.right || ny !in area.top..area.bottom) continue
            if (seen[ny * width + nx] || !isRose(this[nx, ny])) continue
            seen[ny * width + nx] = true
            queue.addLast(ny * width + nx)
        }
    }
    return box
}
