package org.openfactor.app

/*
 * Reps are written the way lifters write them: "8+3" is eight full reps and then three partials. A partial
 * is kept with its set and never counted as a full rep, so volume, records and targets are unchanged by it.
 */

const val MAX_PARTIAL_REPS = 999
private const val PARTIAL_MARK = '+'

fun String.hasPartials(): Boolean = PARTIAL_MARK in this

/** The full reps of "8+3". */
fun String.fullReps(): String = substringBefore(PARTIAL_MARK)

private fun String.partialPart(): String = substringAfter(PARTIAL_MARK, "").trim()

/** The partials of "8+3", or null for "8" and for a half-typed "8+". */
fun String.partialReps(): Int? = partialPart().toIntOrNull()?.takeIf { it in 1..MAX_PARTIAL_REPS }

/** A half-typed "8+" is still eight reps; "8+0" and "8+x" are mistakes to put right. */
internal fun String.partialsAreValid(): Boolean = partialPart().isEmpty() || partialReps() != null

/** What a set's field holds: the value, with its partials where the value is reps. */
fun SetMetric.entry(set: LoggedSet, pounds: Boolean, distanceImperial: Boolean = false): String {
    val value = display(set, pounds, distanceImperial)
    return if (isReps && value.isNotEmpty() && set.partialReps != null) "$value$PARTIAL_MARK${set.partialReps}" else value
}

/** The "+ Partial" key: from any reps, or from the reps shown as last time's, the next digits are partials. */
internal fun startPartials(state: KeypadEdit, metric: SetMetric, hint: String?): KeypadEdit {
    val full = state.text.ifBlank { hint.orEmpty() }.fullReps()
    if (!metric.isReps || metric.parse(full, pounds = false) == null) return state
    return KeypadEdit("$full$PARTIAL_MARK", false)
}

internal fun typePartial(state: KeypadEdit, digit: Int): KeypadEdit {
    val next = (state.text.partialPart() + digit).toIntOrNull()?.takeIf { it in 1..MAX_PARTIAL_REPS } ?: return state
    return KeypadEdit(state.text.fullReps() + PARTIAL_MARK + next, false)
}

/** Stepping counts partials while they are being entered; below one, the set is back to full reps only. */
internal fun stepPartials(shown: String, increase: Boolean): KeypadEdit {
    val next = (shown.partialReps() ?: 0) + if (increase) 1 else -1
    return KeypadEdit(if (next < 1) shown.fullReps() else shown.fullReps() + PARTIAL_MARK + next.coerceAtMost(MAX_PARTIAL_REPS), true)
}
