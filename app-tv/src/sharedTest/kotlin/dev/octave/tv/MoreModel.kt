package dev.octave.tv

import android.view.KeyEvent

// More's menu on a title's page: its Version row, where there are two versions or more, then the picture limit, the one
// Settings keeps; a step deeper the versions, each its name over what it holds, or the limits. Choosing closes the menu
// on More; Back steps out a level at a time. Written from the intended behaviour, with the versions' names in the order
// the page lists them.
internal class MoreModel(private val versions: List<String>) {
    private enum class Level { Version, Limit, Versions, Limits }

    private var level: Level? = null
    private var chosen = 0
    private var at = 0
    private val limit get() = SettingsOracle.limit ?: LIMITS.first()

    val open get() = level != null

    // A row is read with what is in use; a version by its name, then what it holds.
    val expected: Expected
        get() = when (level) {
            Level.Versions -> Expected.Control(versions[at], named = Naming.Start)
            Level.Limits -> Expected.Control(LIMITS[at])
            Level.Limit -> Expected.Control("Picture limit, $limit, every film and show")
            else -> Expected.Control("Version, ${versions[chosen]}")
        }

    private val firstRow = if (versions.size > 1) Level.Version else Level.Limit

    fun openMenu() {
        level = firstRow
    }

    fun press(key: Int) {
        when (level) {
            Level.Version, Level.Limit -> pressOnRow(key)
            Level.Versions -> pressInList(key, versions.lastIndex, from = Level.Version) { chosen = at }
            Level.Limits -> pressInList(key, LIMITS.lastIndex, from = Level.Limit) {
                SettingsOracle.limit = LIMITS[at].takeIf { at > 0 }
            }
            null -> Unit
        }
    }

    private fun pressOnRow(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> level = firstRow
            KeyEvent.KEYCODE_DPAD_DOWN -> level = Level.Limit
            KeyEvent.KEYCODE_DPAD_CENTER -> openList()
            KeyEvent.KEYCODE_BACK -> level = null
        }
    }

    // Each list opens on the one in use.
    private fun openList() {
        if (level == Level.Version) {
            level = Level.Versions
            at = chosen
            return
        }
        level = Level.Limits
        at = LIMITS.indexOf(limit)
    }

    // Up and Down along a list stop at its ends.
    private fun pressInList(key: Int, last: Int, from: Level, choose: () -> Unit) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> at = (at - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_DOWN -> at = (at + 1).coerceAtMost(last)
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                choose()
                level = null
            }
            KeyEvent.KEYCODE_BACK -> level = from
        }
    }
}
