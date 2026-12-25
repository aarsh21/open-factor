package org.openfactor.app

import org.json.JSONArray
import org.json.JSONObject

/*
 * Programs were the app's first way to plan a week, before splits. Nothing makes one any more: each becomes a split once
 * ([withProgramsAsSplits]), and the original stays in the data and in backups, so nothing somebody wrote is lost.
 */
data class SetTarget(
    val id: String = newId(),
    val repsMin: Int? = null,
    val repsMax: Int? = null,
    val rir: Int? = null,
    val kind: SetKind = SetKind.STANDARD,
)

data class CycleTarget(
    val sets: List<SetTarget> = listOf(SetTarget()),
    val skip: Boolean = false,
    val restSeconds: Int? = null,
)

data class PlannedExercise(
    val id: String = newId(),
    val exerciseId: String,
    val cycles: List<CycleTarget> = List(7) { CycleTarget() },
    val deloadTargets: Map<ProgramDeload, CycleTarget> = emptyMap(),
)

data class ProgramDay(
    val id: String = newId(),
    val name: String = "Rest",
    val gymId: String? = null,
    val exercises: List<PlannedExercise> = emptyList(),
)

/** Presentation provenance, not an inference that every cycle lasts seven days. */
enum class ProgramCycleUnit(val singular: String, val plural: String) {
    CYCLE("Cycle", "Cycles"),
    WEEK("Week", "Weeks"),
}

data class TrainingProgram(
    val id: String = newId(),
    val name: String,
    val color: Long = 0xFFFF2F4A,
    val days: List<ProgramDay> = listOf(ProgramDay()),
    val cycleCount: Int = 7,
    val icon: String = "rocket",
    val cycleUnit: ProgramCycleUnit = ProgramCycleUnit.CYCLE,
    val deloadPlacement: ProgramDeload? = null,
    /** Its split has been made. Deleting that split later does not bring it back. */
    val asSplit: Boolean = false,
)

/** Derived deload targets can add three RIR to the normal 0–10 range, even after a plan is deleted. */
val Workout.targetRirLimit: Int
    get() = if (programId != null && ProgramDeload.entries.any { it.sourceCycle == programCycle }) 13 else 10

object ProgramCodec {
    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

    private fun encodeTarget(c: CycleTarget): JSONObject =
        JSONObject()
            .put("skip", c.skip)
            .put("restSeconds", c.restSeconds)
            .put("sets", JSONArray(c.sets.map { s ->
                JSONObject()
                    .put("id", s.id)
                    .put("repsMin", s.repsMin)
                    .put("repsMax", s.repsMax)
                    .put("rir", s.rir)
                    .put("kind", s.kind.name)
            }))

    private fun optionalInt(j: JSONObject, key: String, deload: Boolean = false): Int? {
        if (j.isNull(key)) return null
        val value = j.get(key)
        // A backup is read number by number, and there every whole number is a Long.
        if (deload) require(value is Int || value is Long) { "Invalid deload $key" }
        require(value is Number && value.toDouble().isFinite() && value.toDouble() % 1.0 == 0.0 &&
            value.toDouble() in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble()) { "Invalid program $key" }
        return value.toInt()
    }

    private fun decodeTarget(c: JSONObject, deload: Boolean = false): CycleTarget {
        val rest = optionalInt(c, "restSeconds", deload)
        require(rest == null || rest in 0..1800) { "Invalid program rest timer" }
        val sets = c.getJSONArray("sets").objects().map { s ->
            val min = optionalInt(s, "repsMin", deload)
            val max = optionalInt(s, "repsMax", deload)
            val rir = optionalInt(s, "rir", deload)
            require(min == null || min in 1..9999) { "Invalid minimum reps" }
            require(max == null || max in 1..9999) { "Invalid maximum reps" }
            require(min == null || max == null || min <= max) { "Minimum reps exceeds maximum" }
            require(rir == null || rir in 0..(if (deload) 13 else 10)) { "Invalid target RIR" }
            val kind = if (s.has("kind")) SetKind.valueOf(s.getString("kind")) else SetKind.STANDARD
            SetTarget(s.getString("id"), min, max, rir, kind)
        }
        require(sets.map { it.id }.distinct().size == sets.size) { "Duplicate program set" }
        if (c.has("skip")) require(c.get("skip") is Boolean) { "Invalid program skip" }
        return CycleTarget(sets, c.optBoolean("skip"), rest)
    }

    fun encode(p: TrainingProgram): JSONObject =
        JSONObject()
            .put("id", p.id)
            .put("name", p.name)
            .put("color", p.color)
            .put("cycleCount", p.cycleCount)
            .put("icon", p.icon)
            .put("cycleUnit", p.cycleUnit.name)
            .put("deloadPlacement", p.deloadPlacement?.name)
            .put("asSplit", if (p.asSplit) true else null)
            .put(
                "days",
                JSONArray(
                    p.days.map { day ->
                        JSONObject()
                            .put("id", day.id)
                            .put("name", day.name)
                            .put("gymId", day.gymId)
                            .put(
                                "exercises",
                                JSONArray(
                                    day.exercises.map { e ->
                                        JSONObject()
                                            .put("id", e.id)
                                            .put("exerciseId", e.exerciseId)
                                            .put(
                                                "cycles",
                                                JSONArray(e.cycles.map(::encodeTarget)),
                                            )
                                            .also { encoded ->
                                                if (e.deloadTargets.isNotEmpty()) encoded.put(
                                                    "deloadTargets",
                                                    JSONObject().also { overrides ->
                                                        e.deloadTargets.forEach { (placement, target) ->
                                                            overrides.put(placement.name, encodeTarget(target))
                                                        }
                                                    },
                                                )
                                            }
                                    }
                                ),
                            )
                    }
                ),
            )

    fun decode(j: JSONObject): TrainingProgram {
        val count = if (j.has("cycleCount")) requireNotNull(optionalInt(j, "cycleCount")) { "Invalid program cycle count" } else 7
        require(count in 1..52) { "Program cycles must be between 1 and 52" }
        val days =
            j.getJSONArray("days").objects().map { day ->
                ProgramDay(
                    day.getString("id"),
                    day.getString("name"),
                    day.optString("gymId").takeIf { it.isNotBlank() && it != "null" },
                    day.getJSONArray("exercises").objects().map { e ->
                        val cycles =
                            e.getJSONArray("cycles").objects().map { decodeTarget(it) }
                        require(cycles.size == count) { "Program exercise cycle count differs" }
                        val overrides = if (e.has("deloadTargets")) {
                            val targets = e.getJSONObject("deloadTargets")
                            targets.keys().asSequence().associate { key ->
                                val placement = ProgramDeload.valueOf(key)
                                placement to decodeTarget(targets.getJSONObject(key), deload = true)
                            }
                        } else emptyMap()
                        PlannedExercise(e.getString("id"), e.getString("exerciseId"), cycles, overrides)
                    },
                )
            }
        days.forEach { day ->
            require(day.exercises.map { it.id }.distinct().size == day.exercises.size) {
                "Duplicate program exercise"
            }
        }
        require(days.isNotEmpty()) { "Program needs at least one day" }
        require(days.map { it.id }.distinct().size == days.size) { "Duplicate program day" }
        return TrainingProgram(
            j.getString("id"),
            j.getString("name"),
            j.optLong("color", 0xFFFF2F4A),
            days,
            count,
            j.optString("icon", "rocket"),
            j.optString("cycleUnit", "CYCLE").let { value ->
                require(value in ProgramCycleUnit.entries.map { it.name }) { "Invalid cycle unit" }
                ProgramCycleUnit.valueOf(value)
            },
            if (j.isNull("deloadPlacement")) null else ProgramDeload.valueOf(j.getString("deloadPlacement")),
            j.optBoolean("asSplit"),
        )
    }
}
