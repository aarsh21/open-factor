package org.openfactor.app

import org.json.JSONArray
import org.json.JSONObject

object PreferencesCodec {
    fun encode(p: Preferences): JSONObject =
        JSONObject()
            .put("pounds", p.pounds)
            .put("restSeconds", p.restSeconds)
            .put("autoRest", p.autoRest)
            .put("showRir", p.showRir)
            .put("displayName", p.displayName)
            .put("dashboardAllWorkouts", p.dashboardAllWorkouts)
            .put("showWeeklyWorkouts", p.showWeeklyWorkouts)
            .put("showInsights", p.showInsights)
            .put("showHabits", p.showHabits)
            .put("exerciseAutoNext", p.exerciseAutoNext)
            .put("keepAlive", p.keepAlive)
            .put("showWorkoutTimer", p.showWorkoutTimer)
            .put("showBodyweightContribution", p.showBodyweightContribution)
            .put("distanceImperial", p.distanceImperial)
            .put("heightInFeet", p.heightInFeet)
            .put("clock24Hour", p.clock24Hour)
            .put("dataVisibility", DataVisibilityCodec.encode(p.dataVisibility))
            .put("dismissedTutorials", JSONArray(p.dismissedTutorials.sorted()))
            .put("theme", p.theme.name)
            .put("palette", p.palette.name)
            .put("shortcuts", p.shortcuts.json())
            .put("dashboard", p.dashboard.json())
            .put("restAfterLastWarmupSet", p.restAfterLastWarmupSet)
            .put("restBetweenExercises", p.restBetweenExercises)
            .put("supersetAutoNext", p.supersetAutoNext)
            .put("restBetweenSidesPercent", p.restBetweenSidesPercent)
            .put("rateEffortAfterExercise", p.rateEffortAfterExercise)
            .put("effortPromptTiming", p.effortPromptTiming.name)
            .put("workoutKeypad", p.workoutKeypad)
            .put("weeklyWorkoutGoal", p.weeklyWorkoutGoal)
            .put("stepGoal", p.stepGoal)
            .put("videoStreaming", p.videoStreaming.name)
            .put("foodTracking", p.foodTracking)
            .put("vibration", p.vibration)
            .put("foodNotes", JSONArray(p.foodNotes))

    /** Missing fields are what an older version did not know of yet. */
    fun decode(json: JSONObject?): Preferences {
        val p = json ?: JSONObject()
        return Preferences(
            p.optBoolean("pounds"),
            p.optInt("restSeconds", 120).coerceIn(0, 1800),
            p.optBoolean("autoRest", true),
            p.optBoolean("showRir", true),
            p.optString("displayName", "Athlete"),
            p.optBoolean("dashboardAllWorkouts"),
            p.optBoolean("showWeeklyWorkouts", true),
            p.optBoolean("showInsights", true),
            p.optBoolean("showHabits", true),
            p.optBoolean("exerciseAutoNext", true),
            keepAlive = p.optBoolean("keepAlive", false),
            showWorkoutTimer = p.optBoolean("showWorkoutTimer", true),
            showBodyweightContribution = p.optBoolean("showBodyweightContribution", true),
            distanceImperial = p.optBoolean("distanceImperial", false),
            heightInFeet = p.optBoolean("heightInFeet", false),
            clock24Hour = p.optBoolean("clock24Hour", false),
            dataVisibility = if (p.has("dataVisibility"))
                DataVisibilityCodec.decode(p.getJSONObject("dataVisibility")) else DataVisibility(),
            dismissedTutorials = if (p.has("dismissedTutorials"))
                p.getJSONArray("dismissedTutorials").strings().toSet() else emptySet(),
            theme = AppTheme.valueOf(p.optString("theme", AppTheme.DARK.name)),
            // Cosmetic: a missing or unknown palette (older or newer backup) falls back to Charcoal.
            palette = AppPalette.entries.firstOrNull { it.name == p.optString("palette") } ?: AppPalette.CHARCOAL,
            shortcuts = ShortcutPreferences.decode(p.child("shortcuts")),
            dashboard = DashboardPreferences.decode(p.child("dashboard")),
            restAfterLastWarmupSet = p.optBoolean("restAfterLastWarmupSet", true),
            restBetweenExercises = p.optBoolean("restBetweenExercises", true),
            supersetAutoNext = p.optBoolean("supersetAutoNext", true),
            restBetweenSidesPercent = if (!p.has("restBetweenSidesPercent")) 100 else p.get("restBetweenSidesPercent").let {
                require(it is Number && it.toDouble() % 1.0 == 0.0 && it.toDouble() in 0.0..100.0) { "Side rest must be 0–100%" }
                it.toInt()
            },
            rateEffortAfterExercise = p.optBoolean("rateEffortAfterExercise", true),
            // Older backups (and unknown future values) get the new on-leave timing.
            effortPromptTiming = EffortPromptTiming.entries.find { it.name == p.optString("effortPromptTiming") }
                ?: EffortPromptTiming.NEXT_EXERCISE,
            workoutKeypad = p.optBoolean("workoutKeypad", true),
            weeklyWorkoutGoal = if (p.isNull("weeklyWorkoutGoal")) null else p.optInt("weeklyWorkoutGoal").takeIf { it in 1..7 },
            stepGoal = p.optInt("stepGoal").takeIf { it in 1..100_000 },
            // Older backups predate the setting; unknown values get the conservative default.
            videoStreaming = VideoStreaming.fromName(p.optString("videoStreaming").takeIf { it.isNotEmpty() }),
            foodTracking = p.optBoolean("foodTracking", false),
            vibration = p.optBoolean("vibration", true),
            foodNotes = foodNotes(if (p.has("foodNotes")) p.getJSONArray("foodNotes").strings() else emptyList()),
        )
    }

    /** [now] with every field that [some] has a value for. Food notes are somebody's own words, so they are added to. */
    fun overlay(now: Preferences, some: JSONObject): Preferences = decode(encode(now).also { all ->
        some.keys().asSequence().filterNot(some::isNull).forEach { key ->
            val mine = all.opt(key); val theirs = some.get(key)
            all.put(key, if (mine is JSONObject && theirs is JSONObject) theirs.over(mine) else theirs)
        }
        some.optJSONArray("foodNotes")?.let { all.put("foodNotes", JSONArray(foodNotes(it.strings().filterNot(now.foodNotes::contains) + now.foodNotes))) }
    })

    /** This group of settings, with those it did not have yet from [mine]. How an order was written belongs to that order. */
    private fun JSONObject.over(mine: JSONObject) = JSONObject().also { both ->
        mine.keys().asSequence().filterNot { has("order") && (it == "knowsFood" || it == "dailyFirst") }.forEach { both.put(it, mine.get(it)) }
        keys().asSequence().forEach { both.put(it, get(it)) }
    }

    private fun JSONObject.child(key: String): JSONObject? = if (isNull(key)) null else getJSONObject(key)
    private fun JSONArray.strings() = (0 until length()).map { getString(it) }
}
