package dev.octave.tv

import android.content.Context
import android.hardware.input.InputManager
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.performSemanticsAction
import dev.octave.tv.library.Library
import dev.octave.tv.library.Loaded
import dev.octave.tv.library.SampleLibrary
import dev.octave.tv.library.SearchPage
import dev.octave.tv.sample.SampleTitle
import androidx.test.core.app.ApplicationProvider
import dev.octave.tv.ui.theme.DeviceOctaveTheme
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowInputDevice
import org.robolectric.util.ReflectionHelpers
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// The way into Search: the app shell, drawn as Octave draws it, on `library`, with Search chosen on the side menu.
// The activity's content is replaced, so presses reach this shell.
internal fun AndroidComposeTestRule<*, MainActivity>.openSearch(
    library: Library,
    server: String? = null,
    signInEnded: (() -> Unit)? = null,
) {
    runOnUiThread {
        val keyGate = KeyGate()
        val content = ComposeView(activity).apply {
            setContent {
                CompositionLocalProvider(LocalKeyGate provides keyGate) {
                    DeviceOctaveTheme { AppShell(library, signInEnded, server = server) }
                }
            }
        }
        activity.setContentView(
            KeyGateLayout(activity).apply {
                gate = keyGate
                addView(content, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            },
        )
    }
    // Chosen as a screen reader chooses it; the remote's way there is the side menu's own test.
    onNode(control("Search")).performSemanticsAction(SemanticsActions.OnClick)
    waitForFocus("a")
}

// The sample's library, whose search answers as a test says and remembers what it was asked. A query a test holds
// waits until it is let go, as a slow server would.
internal class SearchingLibrary(
    private val answer: (query: String, from: String?) -> Loaded<SearchPage> = { _, _ -> found() },
) : Library by SampleLibrary {
    val asked = CopyOnWriteArrayList<Pair<String, String?>>()
    private val held = mutableMapOf<String, CountDownLatch>()

    fun hold(query: String) = synchronized(held) { held[query] = CountDownLatch(1) }

    fun letGo(query: String) = synchronized(held) { held.getValue(query).countDown() }

    override fun search(query: String, from: String?): Loaded<SearchPage> {
        asked += query to from
        synchronized(held) { held[query] }?.await(HOLD_SECONDS, TimeUnit.SECONDS)
        return answer(query, from)
    }
}

internal const val HOLD_SECONDS = 10L

// Long enough for an answer let go to land, were it going to.
internal const val ANSWER_MS = 200L

internal fun found(vararg titles: SampleTitle, next: String? = null): Loaded<SearchPage> =
    Loaded.Ready(SearchPage(titles.toList(), next))

// Words typed on a connected keyboard, each character as its keys send it.
internal fun AndroidComposeTestRule<*, MainActivity>.type(text: String) {
    val events = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).getEvents(text.toCharArray())
    runOnUiThread { events.forEach(activity::dispatchKeyEvent) }
    waitForIdle()
}

// One key, from the device `deviceId` names: the virtual keyboard, as a remote's presses arrive in tests, unless it
// says.
internal fun AndroidComposeTestRule<*, MainActivity>.typeKey(code: Int, deviceId: Int = KeyCharacterMap.VIRTUAL_KEYBOARD) {
    runOnUiThread {
        val at = SystemClock.uptimeMillis()
        activity.dispatchKeyEvent(KeyEvent(at, at, KeyEvent.ACTION_DOWN, code, 0, 0, deviceId, 0))
        activity.dispatchKeyEvent(KeyEvent(at, at, KeyEvent.ACTION_UP, code, 0, 0, deviceId, 0))
    }
    waitForIdle()
}

// A keyboard with letters, as a connected keyboard reports itself, known to the TV; its device id.
internal fun alphabeticKeyboard(): Int {
    val keyboard = ShadowInputDevice.makeInputDeviceNamed("Keyboard")
    ReflectionHelpers.setField(keyboard, "mId", KEYBOARD_ID)
    ReflectionHelpers.setField(keyboard, "mKeyboardType", InputDevice.KEYBOARD_TYPE_ALPHABETIC)
    val inputs = ApplicationProvider.getApplicationContext<Context>().getSystemService(InputManager::class.java)
    shadowOf(inputs).addInputDevice(keyboard)
    return KEYBOARD_ID
}

private const val KEYBOARD_ID = 7

// Right across the keyboard's top row and into the results, from its first key.
internal fun AndroidComposeTestRule<*, MainActivity>.focusResults() {
    repeat(KEYS_ACROSS) { press(KEYCODE_DPAD_RIGHT) }
}

private const val KEYS_ACROSS = 6

// Words a screen reader is told as they change.
internal fun AndroidComposeTestRule<*, *>.announced(words: String): Boolean {
    val live = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)
    return onAllNodes(hasContentDescription(words) and live).fetchSemanticsNodes().isNotEmpty()
}
