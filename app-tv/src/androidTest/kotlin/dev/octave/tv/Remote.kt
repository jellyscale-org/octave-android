package dev.octave.tv

import android.app.UiAutomation
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo

private const val REPEAT_MILLIS = 50L

// How long the accessibility tree is left between reads while it catches up with the screen after a key.
private const val TREE_AGAIN_MILLIS = 25L

// `content` is where the node that names it is drawn: the control's own bounds, or those of the child Compose gives
// its name to, which for a small control are what is drawn, not the larger touch target the control reports.
internal data class Focused(val label: String?, val bounds: Rect, val visible: Boolean, val content: Rect)

// Real key events through the system, and focus as the system reports it: nothing reaches inside the app.
internal class Remote(private val automation: UiAutomation) {
    // What was pressed and where focus settled, for a failed check to report. Keys only inside a burst: Compose
    // reports no focus event as a card takes focus, and reading the tree between a burst's keys would slow them.
    val trail = KeyTrail()

    // How many keys to or from a title's cast needed their second read: a rise means reads or that move got slower.
    var secondReads = 0
        private set

    fun tap(key: Int) = hold(key, presses = 1)

    // A held key: one down, then repeats at a remote's pace. Each one is a press.
    fun hold(key: Int, presses: Int) {
        val downTime = SystemClock.uptimeMillis()
        repeat(presses) { count ->
            if (count > 0) SystemClock.sleep(REPEAT_MILLIS)
            // Not waiting here stops a slow frame making the system add repeats of its own.
            send(key, KeyEvent.ACTION_DOWN, downTime, count, wait = false)
        }
        send(key, KeyEvent.ACTION_UP, downTime, 0, wait = true)
    }

    private fun send(key: Int, action: Int, downTime: Long, count: Int, wait: Boolean) {
        val event = KeyEvent(
            downTime, SystemClock.uptimeMillis(), action, key, count, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM, InputDevice.SOURCE_DPAD,
        )
        check(automation.injectInputEvent(event, wait)) { "the key event was refused" }
        val name = KeyEvent.keyCodeToString(key).removePrefix("KEYCODE_").removePrefix("DPAD_")
        trail.add("$name ${if (action == KeyEvent.ACTION_DOWN) "down" else "up"}")
    }

    // Focus once it has stopped changing and moving for quietMillis, and only once the tree names something: a tree
    // that reports no focus has not caught up with the screen, and there is nothing there to judge yet.
    fun settledFocus(quietMillis: Long): Focused? {
        val deadline = SystemClock.uptimeMillis() + 15_000
        var last = focusNow()
        var since = SystemClock.uptimeMillis()
        while (last?.label == null || SystemClock.uptimeMillis() - since < quietMillis) {
            check(SystemClock.uptimeMillis() < deadline) { "focus never settled, last $last" }
            SystemClock.sleep(50)
            val next = focusNow()
            if (next == last) continue
            last = next
            since = SystemClock.uptimeMillis()
        }
        trail.add("settled on ${last.label}")
        return last
    }

    // Focus as it is right after a key, before any wait for a transition.
    fun focusNow(): Focused? {
        automation.clearCache()
        val node = automation.rootInActiveWindow?.deepestFocused() ?: return null
        return focused(node)
    }

    // The read straight after a key pressed at `pressedAt`, by the system's uptime. Where the tree has not caught up
    // with the screen, reads repeat while `ringDrawn` finds a ring on the screen at each one, until it reports focus.
    // A key to or from a title's cast (`toOrFromCast`) has one more read before that.
    fun focusRightAfterKey(key: Int, pressedAt: Long, toOrFromCast: Boolean, ringDrawn: () -> Boolean): AfterKey<Focused> {
        val elapsed = { (SystemClock.uptimeMillis() - pressedAt).toInt() }
        // When each read began and ended.
        val reads = mutableListOf<IntRange>()
        val result = focusAfterKey(
            read = {
                val began = elapsed()
                val seen = focusNow()?.takeIf { it.visible }
                reads += began..elapsed()
                seen
            },
            ringDrawn = ringDrawn,
            elapsed = elapsed,
            pause = { SystemClock.sleep(TREE_AGAIN_MILLIS) },
            mayReadAgain = toOrFromCast,
        )
        if (toOrFromCast && reads.size > 1) {
            secondReads++
            val (first, second) = reads
            val line = "${KeyEvent.keyCodeToString(key)} to or from the cast read twice, $first then $second ms after the key"
            Log.i("FocusTest", line)
            trail.add(line)
        }
        if (result is AfterKey.Found && reads.size > 1) {
            Log.i("FocusTest", "focus came back to the tree ${result.waitedMillis} ms after the key: ${result.focused.label}")
        }
        return result
    }

    private fun focused(node: AccessibilityNodeInfo): Focused {
        val bounds = Rect().also(node::getBoundsInScreen)
        val named = node.namer()
        val content = Rect().also { (named ?: node).getBoundsInScreen(it) }
        return Focused(named?.spoken()?.toString(), bounds, node.isVisibleToUser, content)
    }

    // What a screen reader would say comes from the description, else the words; a field is named by its hint, its
    // label, whatever is typed in it. Compose reports the name of a control with children on a child node of its own.
    private fun AccessibilityNodeInfo.namer(): AccessibilityNodeInfo? {
        if (spoken() != null) return this
        return (0 until childCount).firstNotNullOfOrNull { index -> getChild(index)?.takeIf { it.spoken() != null } }
    }

    private fun AccessibilityNodeInfo.spoken(): CharSequence? {
        if (isEditable && hintText != null) return hintText
        return contentDescription ?: text
    }

    private fun AccessibilityNodeInfo.deepestFocused(): AccessibilityNodeInfo? {
        val below = (0 until childCount).firstNotNullOfOrNull { getChild(it)?.deepestFocused() }
        if (below != null) return below
        return takeIf { isFocused }
    }
}
