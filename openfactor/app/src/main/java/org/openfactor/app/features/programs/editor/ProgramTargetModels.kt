package org.openfactor.app

import androidx.compose.runtime.saveable.Saver

internal data class TargetInput(
    val id: String,
    val min: String = "",
    val max: String = "",
    val rir: String = "",
    val kind: SetKind = SetKind.STANDARD,
) : java.io.Serializable {
    fun valid(maxRir: Int = 10) =
        listOf(min, max).all { it.isEmpty() || (it.toIntOrNull() ?: 0) in 1..9999 } &&
            (min.isEmpty() || max.isEmpty() || min.toInt() <= max.toInt()) &&
            (rir.isEmpty() || (rir.toIntOrNull() ?: -1) in 0..maxRir)

    fun target() = SetTarget(id, min.toIntOrNull(), max.toIntOrNull(), rir.toIntOrNull(), kind)
}

internal val TargetInputsSaver = androidx.compose.runtime.saveable.Saver<List<TargetInput>, ArrayList<TargetInput>>(
    save = { ArrayList(it) },
    restore = { it },
)

/** Unsaved cycle targets as plain lists: [skip, rest, [[id, min, max, RIR, kind], ...]] per cycle. */
internal val CycleTargetsSaver = androidx.compose.runtime.saveable.Saver<List<CycleTarget>, ArrayList<ArrayList<Any?>>>(
    save = { cycles ->
        cycles.mapTo(ArrayList()) { cycle ->
            arrayListOf(cycle.skip, cycle.restSeconds, cycle.sets.mapTo(ArrayList()) { set ->
                arrayListOf<Any?>(set.id, set.repsMin, set.repsMax, set.rir, set.kind.name)
            })
        }
    },
    restore = { saved ->
        saved.map { cycle ->
            CycleTarget(
                sets = (cycle[2] as List<*>).map { raw ->
                    val set = raw as List<*>
                    SetTarget(set[0] as String, set[1] as Int?, set[2] as Int?, set[3] as Int?, SetKind.valueOf(set[4] as String))
                },
                skip = cycle[0] as Boolean,
                restSeconds = cycle[1] as Int?,
            )
        }
    },
)

internal enum class TargetCycleScope {
    SELECTED,
    FOLLOWING,
    ALL,
}
