package dev.octave.tv

import android.view.KeyEvent

// More's round button, 72 px.
internal const val MORE_SIZE = 36

// More's menu on a title's page: its Version row, a step deeper the versions, each its name over what it holds.
// Choosing one closes the menu on More; Back steps out a level at a time. Written from the intended behaviour, with
// the versions' names in the order the page lists them.
internal class MoreModel(private val versions: List<String>) {
    private enum class Level { Version, Versions }

    private var level: Level? = null
    private var chosen = 0
    private var at = 0

    val shows get() = versions.size > 1
    val open get() = level != null

    // The Version row is read with the version in use; a version by its name, then what it holds.
    val expected: Expected
        get() = when (level) {
            Level.Versions -> Expected.Control(versions[at], named = Naming.Start)
            else -> Expected.Control("Version, ${versions[chosen]}")
        }

    fun openMenu() {
        level = Level.Version
    }

    fun press(key: Int) {
        when (level) {
            Level.Version -> pressOnVersionRow(key)
            Level.Versions -> pressInVersions(key)
            null -> Unit
        }
    }

    private fun pressOnVersionRow(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                level = Level.Versions
                at = chosen
            }
            KeyEvent.KEYCODE_BACK -> level = null
        }
    }

    // Up and Down along the versions stop at their ends.
    private fun pressInVersions(key: Int) {
        when (key) {
            KeyEvent.KEYCODE_DPAD_UP -> at = (at - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_DOWN -> at = (at + 1).coerceAtMost(versions.lastIndex)
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                chosen = at
                level = null
            }
            KeyEvent.KEYCODE_BACK -> level = Level.Version
        }
    }
}
