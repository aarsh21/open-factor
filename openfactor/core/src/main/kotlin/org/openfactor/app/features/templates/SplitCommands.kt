package org.openfactor.app

const val SPLIT_NAME_LIMIT = 80

/** Named after its workouts, the way ready-made splits are: "Push / Pull / Legs". */
fun splitNameFor(days: List<String?>, routines: List<Routine>): String {
    val names = days.filterNotNull().distinct().mapNotNull { id -> routines.find { it.id == id }?.name?.trim() }.distinct()
    var joined = ""
    for (name in names) {
        val longer = if (joined.isEmpty()) name else "$joined / $name"
        if (longer.length > SPLIT_NAME_LIMIT) break
        joined = longer
    }
    return joined.ifEmpty { "Split" }
}

/** A split made by hand leads the list, and its first workout comes next. */
fun AppData.withSavedSplit(split: TemplateSplit): AppData {
    val saved = split.copy(name = split.name.trim().ifBlank { splitNameFor(split.days, routines) })
    require(saved.id.isNotBlank() && saved.name.length <= SPLIT_NAME_LIMIT) { "Keep the split name under ${SPLIT_NAME_LIMIT + 1} characters." }
    require(saved.days.size == 7 && saved.days.any { it != null }) { "Choose a template for at least one day." }
    require(saved.days.filterNotNull().all { id -> routines.any { it.id == id } }) { "A template in this split was deleted. Choose another." }
    return if (templateSplits.any { it.id == saved.id }) copy(templateSplits = templateSplits.map { if (it.id == saved.id) saved else it })
        else copy(templateSplits = listOf(saved) + templateSplits, nextSplitId = saved.id)
}

fun WorkoutCommands.saveSplit(split: TemplateSplit): String? {
    var error: String? = null
    update { data ->
        try { data.withSavedSplit(split) }
        catch (failure: IllegalArgumentException) { error = failure.message; data }
    }
    return error
}

/** What Undo needs to put a split back where it was. */
data class SplitRemoval(val split: TemplateSplit, val index: Int)

fun AppData.canUndoSplitRemoval(removal: SplitRemoval): Boolean =
    templateSplits.none { it.id == removal.split.id } && removal.split.days.any { id -> routines.any { it.id == id } }

/** Its templates stay: they were made to be used, with a week around them or without. */
fun WorkoutCommands.deleteSplit(id: String): SplitRemoval? {
    var removal: SplitRemoval? = null
    update { data ->
        val index = data.templateSplits.indexOfFirst { it.id == id }
        removal = data.templateSplits.getOrNull(index)?.let { SplitRemoval(it, index) }
        if (index < 0) data else data.copy(templateSplits = data.templateSplits.filterNot { it.id == id })
    }
    return removal
}

fun WorkoutCommands.undoSplitRemoval(removal: SplitRemoval): Boolean {
    var restored = false
    update { data ->
        restored = data.canUndoSplitRemoval(removal)
        if (!restored) data
        else {
            val split = removal.split.copy(days = removal.split.days.map { id -> id?.takeIf { data.routines.any { it.id == id } } })
            data.copy(templateSplits = data.templateSplits.toMutableList().apply { add(removal.index.coerceAtMost(size), split) })
        }
    }
    return restored
}
