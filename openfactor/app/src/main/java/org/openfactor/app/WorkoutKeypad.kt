package org.openfactor.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot

/**
 * Session-scoped keypad state. Visibility is simply "a set field has focus", so every existing
 * focus.clearFocus() (completion, tab switch, Finish, leaving) also closes the keypad.
 */
@Stable
internal class WorkoutKeypad(/** The workout is over: a set is put right, not logged. */ val correcting: Boolean = false) {
    private val fields = HashMap<KeypadTarget, KeypadFieldNode>()
    private sealed interface Focus {
        data class Hidden(val last: KeypadFieldNode? = null) : Focus
        data class Editing(val node: KeypadFieldNode, val replace: Boolean = true) : Focus
    }
    private var focus by mutableStateOf<Focus>(Focus.Hidden())
    private val editing get() = focus as? Focus.Editing
    val target get() = editing?.node?.target
    val shown get() = editing?.node ?: (focus as? Focus.Hidden)?.last
    val replace get() = editing?.replace ?: true
    private var rows by mutableStateOf(emptyList<LoggedSet>())
    private var metrics by mutableStateOf(emptyList<SetMetric>())

    val open get() = target != null
    val next get() = target?.let { editing?.node?.following ?: nextKeypadTarget(rows, metrics, it) }

    fun order(groups: List<LogicalSet>, metrics: List<SetMetric>) {
        rows = groups.flatMap { it.logs }
        this.metrics = metrics
    }

    internal fun register(node: KeypadFieldNode) { fields[node.target] = node }

    internal fun unregister(node: KeypadFieldNode) {
        if (fields[node.target] === node) fields.remove(node.target)
        blurred(node)
    }

    internal fun focused(node: KeypadFieldNode) {
        if (editing?.node !== node) focus = Focus.Editing(node)
    }

    internal fun blurred(node: KeypadFieldNode) {
        if (editing?.node === node) focus = Focus.Hidden(node)
    }

    internal fun active() = editing?.node?.takeIf { fields[it.target] === it }

    fun press(key: KeypadKey) {
        val node = active() ?: return
        val edit = keypadEdit(KeypadEdit(node.text, replace), key, node.target.metric, node.pounds, node.distanceImperial, node.hint)
        focus = Focus.Editing(node, edit.replace)
        if (edit.text != node.text) {
            node.text = edit.text
            node.countingPartials = node.target.metric.isReps && edit.text.hasPartials()
            node.onText(edit.text)
        }
    }

    /** The set menu's way in: the reps field opens with the next digits counting partials. */
    fun startPartials(target: KeypadTarget): Boolean {
        val node = fields[target] ?: return false
        if (runCatching { node.focus.requestFocus() }.isFailure || active() !== node) return false
        press(KeypadKey.Partial)
        return true
    }

    /** False when nothing follows, so the caller hides the keypad instead. */
    fun advance(): Boolean = next?.let(fields::get)?.let { runCatching { it.focus.requestFocus() }.isSuccess } == true

    /** True while the keypad itself completes a set, so the row keeps focus instead of clearing it. */
    var logging = false
        private set

    /**
     * The row's own completion callback (same validation, haptic, rest timer and effort prompt), then
     * straight to the next unfinished set: the keypad stays up between sets instead of sliding away
     * and back. False when nothing is left, so the caller hides it.
     */
    fun log(): Boolean {
        val node = active()?.takeIf { !it.completed && it.canLog } ?: return true
        val following = nextUnfinishedSet(rows, metrics, node.target)
        logging = true
        try { if (!node.onLog()) return true } finally { logging = false }
        return following?.let(fields::get)?.let { runCatching { it.focus.requestFocus() }.isSuccess } == true
    }

    fun containsField(rootPosition: Offset) = fields.values.any { node ->
        node.coordinates?.takeIf { it.isAttached }?.boundsInRoot()?.contains(rootPosition) == true
    }
}

internal class KeypadFieldNode(val target: KeypadTarget) {
    val focus = FocusRequester()
    val view = BringIntoViewRequester()
    var coordinates: LayoutCoordinates? = null
    var text = ""
    var onText: (String) -> Unit = {}
    var onLog: () -> Boolean = { false }
    var hint: String? = null
    var pounds = false
    var distanceImperial = false
    var unit by mutableStateOf("")
    var countingPartials by mutableStateOf(false)
    var completed by mutableStateOf(false)
    var canLog by mutableStateOf(false)
    var following by mutableStateOf<KeypadTarget?>(null)
}

/** What a set row tells its metric field when the keypad is on. */
internal data class KeypadField(
    val keypad: WorkoutKeypad,
    val setId: String,
    val metric: SetMetric,
    val prefs: Preferences,
    val completed: Boolean,
    val canLog: Boolean,
    val onLog: () -> Boolean,
    /** Where Next leads, for a page that knows. Otherwise the next value of the set, then the next set to log. */
    val next: KeypadTarget? = null,
)
