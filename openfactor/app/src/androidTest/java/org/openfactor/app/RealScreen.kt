package org.openfactor.app

import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue

/**
 * Drives the app the way an assistive tool does, with no Compose test rule. The rule swaps in its own clock and
 * dispatcher, which can compose on a background thread while the main thread tears an activity down; the shipped app
 * composes on the main thread only. Tests about rebuilding a screen need the real thing.
 */
internal object RealScreen {
    private val automation get() = InstrumentationRegistry.getInstrumentation().uiAutomation

    private fun AccessibilityNodeInfo.find(matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? =
        if (matches(this)) this else (0 until childCount).firstNotNullOfOrNull { getChild(it)?.find(matches) }

    fun has(words: String) = automation.rootInActiveWindow?.find { it.says(words) } != null

    private fun AccessibilityNodeInfo.says(words: String) = text?.toString() == words || contentDescription?.toString() == words

    private fun await(what: String, matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
        val end = SystemClock.uptimeMillis() + 20_000
        while (SystemClock.uptimeMillis() < end) {
            automation.rootInActiveWindow?.find(matches)?.let { return it }
            SystemClock.sleep(50)
        }
        throw AssertionError("Not on screen: $what")
    }

    fun await(words: String) { await(words) { it.says(words) } }

    /** Presses the control that [words] label, trying again while a screen is still sliding in. */
    fun press(words: String) {
        val end = SystemClock.uptimeMillis() + 20_000
        while (SystemClock.uptimeMillis() < end) {
            var node: AccessibilityNodeInfo? = await(words) { it.says(words) }
            while (node != null && !node.isClickable) node = node.parent
            if (node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return
            SystemClock.sleep(50)
        }
        throw AssertionError("Cannot press: $words")
    }

    fun type(text: String) {
        val field = await("a text field") { it.isEditable }
        field.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }))
    }

    fun typed(): String = await("a text field") { it.isEditable }.text?.toString().orEmpty()
}
