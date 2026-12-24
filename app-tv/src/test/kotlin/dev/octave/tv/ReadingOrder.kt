package dev.octave.tv

import android.accessibilityservice.AccessibilityServiceInfo
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeProvider
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onRoot
import org.robolectric.Shadows.shadowOf

// The key under which Compose tells a test which node a screen reader reaches next.
private const val NEXT = "android.view.accessibility.extra.EXTRA_DATA_TEST_TRAVERSALBEFORE_VAL"

// What a screen reader says as it moves through the screen, in the order the app gives Android: each item's name.
internal fun AndroidComposeTestRule<*, MainActivity>.readingOrder(): List<String> {
    // A screen reader is on.
    val manager = shadowOf(activity.getSystemService(AccessibilityManager::class.java))
    manager.setEnabledAccessibilityServiceList(listOf(AccessibilityServiceInfo()))
    manager.setEnabled(true)
    manager.setTouchExplorationEnabled(true)
    waitForIdle()
    val provider = activity.window.decorView.nodeProvider() ?: error("no accessibility provider")
    // A control is named by the words merged into it.
    val names = onRoot().fetchSemanticsNode().withDescendants()
        .associate { it.id to it.spokenName() }
    val next = names.keys.mapNotNull { id -> provider.nextAfter(id)?.let { id to it } }.toMap()
    val first = next.keys.firstOrNull { it !in next.values } ?: return emptyList()
    return generateSequence(first) { next[it] }.mapNotNull { names[it] }.filter { it.isNotEmpty() }.toList()
}

// Whether the app tells Android of something that has focus and can be seen.
internal fun AndroidComposeTestRule<*, MainActivity>.findsFocusInTheTree(): Boolean {
    val provider = activity.window.decorView.nodeProvider() ?: error("no accessibility provider")
    return onRoot().fetchSemanticsNode().withDescendants()
        .mapNotNull { provider.createAccessibilityNodeInfo(it.id) }
        .any { it.isFocused && it.isVisibleToUser }
}

private fun AccessibilityNodeProvider.nextAfter(id: Int): Int? {
    val info = createAccessibilityNodeInfo(id) ?: return null
    addExtraDataToAccessibilityNodeInfo(id, info, NEXT, null)
    return info.extras.getInt(NEXT, -1).takeIf { it >= 0 }
}

private fun View.nodeProvider(): AccessibilityNodeProvider? {
    accessibilityNodeProvider?.let { return it }
    if (this !is ViewGroup) return null
    return (0 until childCount).firstNotNullOfOrNull { getChildAt(it).nodeProvider() }
}

private fun SemanticsNode.withDescendants(): List<SemanticsNode> =
    listOf(this) + children.flatMap { it.withDescendants() }

private fun SemanticsNode.spokenName(): String {
    val described = config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
    val text = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    return (described + text).joinToString(" ")
}
