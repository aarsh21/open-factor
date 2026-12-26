package org.openfactor.app

import org.json.JSONArray
import org.json.JSONObject

/** Text stays raw until Save; invalid edits survive recreation without changing a saved template. */
internal data class TemplateTargetInput(
    val exerciseId: String, val sets: String, val min: String, val max: String, val rest: String,
    val rowId: String = newId(), val note: String = "",
    val warmups: String = "",
) {
    val warmupCount get() = if (warmups.isBlank()) 0 else warmups.toIntOrNull()?.takeIf { it in 0..30 }
    val setCount get() = sets.toIntOrNull()?.takeIf { it in 1..30 || (it == 0 && (warmupCount ?: 0) > 0) }

    fun target(hasReps: Boolean): TemplateExercise? {
        val count = setCount ?: return null
        val warmupSets = warmupCount ?: return null
        val restValue = rest.takeIf(String::isNotBlank)?.toIntOrNull()
        if (rest.isNotBlank() && (restValue == null || restValue !in 0..1800)) return null
        val low = min.takeIf(String::isNotBlank)?.toIntOrNull()
        val high = max.takeIf(String::isNotBlank)?.toIntOrNull()
        if (hasReps && ((min.isNotBlank() && (low == null || low !in 1..9999)) ||
            (max.isNotBlank() && (high == null || high !in 1..9999)) || (low != null && high != null && low > high))) return null
        if (note.trim().length > TEMPLATE_NOTE_LIMIT) return null
        return TemplateExercise(exerciseId, count, low.takeIf { hasReps }, high.takeIf { hasReps }, restValue, note.trim(), warmupSets)
    }
    fun json() = JSONObject().put("rowId", rowId).put("id", exerciseId).put("sets", sets).put("min", min).put("max", max).put("rest", rest).put("note", note).put("warmups", warmups)
    companion object {
        fun from(target: TemplateExercise) = TemplateTargetInput(target.exerciseId, target.sets.toString(),
            target.repsMin?.toString().orEmpty(), target.repsMax?.toString().orEmpty(), target.restSeconds?.toString().orEmpty(), note = target.note,
            warmups = target.warmupSets.takeIf { it > 0 }?.toString().orEmpty())
        fun decode(j: JSONObject) = TemplateTargetInput(j.getString("id"), j.getString("sets"), j.getString("min"), j.getString("max"), j.getString("rest"), j.getString("rowId"), j.optString("note"), j.optString("warmups"))
    }
}
internal data class TemplateEditorInput(val id: String, val name: String, val targets: List<TemplateTargetInput>) {
    fun json() = JSONObject().put("id", id).put("name", name).put("targets", JSONArray(targets.map { it.json() })).toString()
    companion object {
        fun from(routine: Routine) = TemplateEditorInput(routine.id, routine.name, routine.effectivePrescriptions().map(TemplateTargetInput::from))
        fun decode(raw: String): TemplateEditorInput = JSONObject(raw).let { j ->
            val list = j.getJSONArray("targets")
            TemplateEditorInput(j.getString("id"), j.getString("name"), (0 until list.length()).map { TemplateTargetInput.decode(list.getJSONObject(it)) })
        }
    }
}
internal fun List<TemplateExercise>.setCounts(): String {
    val work = sumOf { it.sets }
    val warmups = sumOf { it.warmupSets }
    return listOfNotNull(counted(work, "set").takeIf { work > 0 }, counted(warmups, "warm-up").takeIf { warmups > 0 }).joinToString(" · ")
}

internal fun templateTargetSummary(input: TemplateTargetInput): String = buildString {
    input.warmupCount?.takeIf { it > 0 }?.let {
        append(counted(it, "warm-up"))
        if (input.setCount == 0) return@buildString
        append(" · ")
    }
    append(input.sets.ifBlank { "—" }); append(if (input.sets == "1") " set" else " sets")
    if (input.min.isNotBlank() || input.max.isNotBlank()) {
        append(" · ")
        append(when {
            input.min.isBlank() -> "≤${input.max}"
            input.max.isBlank() -> "${input.min}+"
            input.max == input.min -> input.min
            else -> "${input.min}–${input.max}"
        })
        append(" reps")
    }
}
