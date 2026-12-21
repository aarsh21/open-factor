package org.openfactor.app

internal fun validationProgram(count: Int = 1) = TrainingProgram(
    id = "plan", name = "Validation", cycleCount = count,
    days = listOf(ProgramDay(id = "day", name = "Upper", exercises = listOf(
        PlannedExercise(id = "entry", exerciseId = "press", cycles = List(count) {
            CycleTarget(listOf(SetTarget(id = "set-$it", repsMin = 1, repsMax = 9, rir = 1)), restSeconds = 1)
        }),
    ))),
)

internal fun firstTarget(json: org.json.JSONObject) = json.getJSONArray("days").getJSONObject(0)
    .getJSONArray("exercises").getJSONObject(0).getJSONArray("cycles").getJSONObject(0)
