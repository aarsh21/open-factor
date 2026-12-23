package org.openfactor.app

import java.time.LocalDate
import kotlin.math.floor
import org.json.JSONArray
import org.json.JSONObject

enum class ProfileGender(val label: String) {
    MAN("Man"), WOMAN("Woman"), NON_BINARY("Non-binary"), UNSPECIFIED("Prefer not to say");
}

/** One question each, answered by touching the thing itself. */
enum class SetupStep { CHOOSE, WEEK, HEALTH, WEIGHT, ASSIST, PRACTICE }

/** That many days with rest between them where the week allows it. */
fun spreadDays(count: Int): Set<Int> = when (count) {
    1 -> setOf(0); 2 -> setOf(0, 3); 3 -> setOf(0, 2, 4); 4 -> setOf(0, 1, 3, 4)
    5 -> setOf(0, 1, 3, 4, 5); 6 -> (0..5).toSet(); else -> (0..6).toSet()
}

/** Raw input stays durable; canonical measurements only reach saved records after validation. */
data class ProfileSetupDraft(
    val step: SetupStep = SetupStep.CHOOSE,
    val name: String = "",
    val gender: ProfileGender = ProfileGender.UNSPECIFIED,
    val pounds: Boolean = false,
    val heightInFeet: Boolean = false,
    val weightText: String = "",
    val heightText: String = "",
    val heightInchesText: String = "",
    val weeklyGoal: Int = 3,
    val rateEffort: Boolean = true,
    val autoRest: Boolean = true,
    val restSeconds: Int = 120,
    val weightEdited: Boolean = false,
    val weightSourceDate: String? = null,
    val weightSourceId: String? = null,
    val localWeightId: String = newId(),
    /** What the first run asks: which halves of the app, which days, and whether to begin with ready-made workouts. */
    val trains: Boolean = true,
    val eats: Boolean = false,
    val days: Set<Int> = spreadDays(weeklyGoal),
    val plan: Boolean = true,
) {
    /** The questions that apply, in order. Health Connect is only asked about on a phone that can have it, a photo of a meal only of someone who logs food. */
    fun steps(health: Boolean): List<SetupStep> = SetupStep.entries.filter { step ->
        when (step) { SetupStep.WEEK -> trains; SetupStep.HEALTH -> health; SetupStep.ASSIST -> eats; else -> true }
    }
    /** On the same question, or on the next one where this phone or these answers leave it out. */
    fun on(health: Boolean): ProfileSetupDraft = if (step in steps(health)) this else copy(step = steps(health).first { it > step })
    /** One question on, or back. Null past either end. */
    fun moved(by: Int, health: Boolean): ProfileSetupDraft? = steps(health).let { asked -> asked.getOrNull(asked.indexOf(on(health).step) + by) }?.let { copy(step = it) }
    fun canContinue(): Boolean = when (step) {
        SetupStep.CHOOSE -> trains || eats
        SetupStep.WEEK -> days.isNotEmpty()
        SetupStep.HEALTH, SetupStep.ASSIST -> true
        SetupStep.WEIGHT -> bodyError() == null
        SetupStep.PRACTICE -> validationError() == null
    }
    /** The goal is the days: nobody is asked the same thing twice. */
    fun withDays(chosen: Set<Int>) = copy(days = chosen, weeklyGoal = chosen.size.coerceAtLeast(1))
    fun nameError(): String? = when {
        name.trim().length > 60 -> "Keep your name to 60 characters."
        else -> null
    }
    fun weightKg(): Double? = weightText.bodyDecimal()?.let { if (pounds) it / 2.2046226218 else it }
        ?.takeIf { it.isFinite() && it in 1.0..1000.0 }
    fun heightCm(): Double? {
        if (!heightInFeet) return heightText.bodyDecimal()?.takeIf { it in 30.0..300.0 }
        val feet = heightText.bodyDecimal()?.takeIf { it >= 0 && it % 1.0 == 0.0 } ?: return null
        val inches = if (heightInchesText.isBlank()) 0.0 else heightInchesText.bodyDecimal() ?: return null
        if (inches !in 0.0..<12.0) return null
        return ((feet * 12 + inches) * 2.54).takeIf { it.isFinite() && it in 30.0..300.0 }
    }
    fun bodyError(): String? = when {
        weightText.isNotBlank() && weightKg() == null -> "Enter a valid weight in ${if (pounds) "lb" else "kg"}."
        (heightText.isNotBlank() || heightInchesText.isNotBlank()) && heightCm() == null ->
            if (heightInFeet) "Use whole feet and inches from 0 to less than 12." else "Enter a height from 30 to 300 cm."
        else -> null
    }
    fun validationError(): String? = nameError() ?: bodyError() ?: when {
        weeklyGoal !in 1..7 -> "Choose 1–7 workouts a week."
        restSeconds !in 0..1800 -> "Choose a rest time from 0 to 1800 seconds."
        localWeightId.isBlank() -> "Reopen setup to refresh this draft."
        else -> null
    }
    fun withPounds(value: Boolean): ProfileSetupDraft {
        if (value == pounds) return this
        val kg = weightKg()
        // Keep invalid input visibly invalid rather than interpreting it in a different unit.
        if (weightText.isNotBlank() && kg == null) return this
        return copy(pounds = value, weightText = kg?.bodyWeightNumber(value, 3).orEmpty())
    }
    fun withHeightInFeet(value: Boolean): ProfileSetupDraft {
        if (value == heightInFeet) return this
        val cm = heightCm()
        if ((heightText.isNotBlank() || heightInchesText.isNotBlank()) && cm == null) return this
        if (cm == null) return copy(heightInFeet = value, heightText = "", heightInchesText = "")
        if (!value) return copy(heightInFeet = false, heightText = cm.bodyNumber(3), heightInchesText = "")
        val whole = floor(cm / 2.54 / 12).toInt()
        val rounded = (cm / 2.54 - whole * 12).bodyNumber(3).toDouble()
        return copy(heightInFeet = true, heightText = (whole + if (rounded >= 12) 1 else 0).toString(),
            heightInchesText = if (rounded >= 12) "0" else rounded.bodyNumber(3))
    }
    /** Provider refresh may fill an untouched baseline, but never replace what the user typed. */
    fun refreshWeight(records: List<ScaleWeightRecord>, today: LocalDate = LocalDate.now()): ProfileSetupDraft {
        if (weightEdited) return this
        val latest = latestProfileWeight(records, today) ?: return this
        return copy(weightText = latest.weightKg.bodyWeightNumber(pounds, 3),
            weightSourceId = latest.id, weightSourceDate = latest.date.toString())
    }
    fun json(): JSONObject = JSONObject()
        .put("step", step.name).put("name", name).put("gender", gender.name)
        .put("pounds", pounds).put("heightInFeet", heightInFeet)
        .put("weightText", weightText).put("heightText", heightText).put("heightInchesText", heightInchesText)
        .put("weeklyGoal", weeklyGoal).put("rateEffort", rateEffort).put("autoRest", autoRest).put("restSeconds", restSeconds)
        .put("weightEdited", weightEdited).put("weightSourceDate", weightSourceDate).put("weightSourceId", weightSourceId)
        .put("localWeightId", localWeightId)
        .put("trains", trains).put("eats", eats).put("days", JSONArray(days.sorted())).put("plan", plan)

    companion object {
        fun fromJson(j: JSONObject): ProfileSetupDraft = ProfileSetupDraft(
            step = SetupStep.entries.find { it.name == j.optString("step") } ?: stepBefore016(j), name = j.optString("name"),
            gender = ProfileGender.entries.find { it.name == j.optString("gender") } ?: ProfileGender.UNSPECIFIED,
            pounds = j.optBoolean("pounds"), heightInFeet = j.optBoolean("heightInFeet"),
            weightText = j.optString("weightText"), heightText = j.optString("heightText"), heightInchesText = j.optString("heightInchesText"),
            weeklyGoal = j.optInt("weeklyGoal", 3), rateEffort = j.optBoolean("rateEffort", true),
            autoRest = j.optBoolean("autoRest", true), restSeconds = j.optInt("restSeconds", 120),
            weightEdited = j.optBoolean("weightEdited"),
            weightSourceDate = j.optString("weightSourceDate").takeIf { it.isNotBlank() && it != "null" },
            weightSourceId = j.optString("weightSourceId").takeIf { it.isNotBlank() && it != "null" },
            localWeightId = j.optString("localWeightId").takeIf { it.isNotBlank() } ?: newId(),
            trains = j.optBoolean("trains", true), eats = j.optBoolean("eats"), plan = j.optBoolean("plan", true),
            days = j.optJSONArray("days")?.let { a -> (0 until a.length()).map(a::getInt).filter { it in 0..6 }.toSet() }
                ?: spreadDays(j.optInt("weeklyGoal", 3)),
        )

        /** Until 0.15.1 a draft counted its way through the questions that applied, and neither Health Connect nor photos were among them. */
        private fun stepBefore016(j: JSONObject): SetupStep = SetupStep.entries
            .filter { it != SetupStep.HEALTH && it != SetupStep.ASSIST && (it != SetupStep.WEEK || j.optBoolean("trains", true)) }
            .let { it[j.optInt("stage").coerceIn(it.indices)] }
    }
}

private fun latestProfileWeight(records: List<ScaleWeightRecord>, today: LocalDate): ScaleWeightRecord? = records
    .filter { it.date <= today && it.weightKg.isFinite() && it.weightKg in 1.0..1000.0 }
    .maxWithOrNull(compareBy<ScaleWeightRecord> { it.date }.thenBy { it.healthConnectOrigin == null })

fun AppData.profileSetupDraft(today: LocalDate = LocalDate.now()): ProfileSetupDraft {
    val p = preferences
    val old = onboarding
    val legacyWeight = old.weightKg.bodyDecimal()?.takeIf { it in 1.0..1000.0 }
    val height = old.heightCm.bodyDecimal()?.takeIf { it in 30.0..300.0 }
    val current = latestProfileWeight(scaleWeights, today)
    val manualToday = scaleWeights.firstOrNull { it.date == today && it.healthConnectOrigin == null }
    return ProfileSetupDraft(
        name = if (!old.completed && !old.deferred && old.name.isNotBlank()) old.name
            else p.displayName.takeUnless { it == "Athlete" && !old.completed }.orEmpty(),
        gender = old.gender, pounds = p.pounds, heightInFeet = false,
        weightText = current?.weightKg?.bodyWeightNumber(p.pounds, 3) ?: legacyWeight?.bodyWeightNumber(p.pounds, 3).orEmpty(),
        heightText = height?.bodyNumber(3).orEmpty(), weeklyGoal = p.weeklyWorkoutGoal ?: 3,
        rateEffort = p.rateEffortAfterExercise, autoRest = p.autoRest, restSeconds = p.restSeconds,
        weightEdited = current == null && legacyWeight != null && !old.completed,
        weightSourceDate = current?.date?.toString(), weightSourceId = current?.id,
        localWeightId = manualToday?.id ?: newId(),
        eats = p.foodTracking, plan = routines.isEmpty(),
    ).withHeightInFeet(p.heightInFeet)
}

fun AppData.withProfileSetup(draft: ProfileSetupDraft, today: LocalDate = LocalDate.now()): AppData {
    require(draft.validationError() == null) { draft.validationError().orEmpty() }
    var updated = copy(
        preferences = preferences.copy(displayName = draft.name.trim().ifEmpty { preferences.displayName }, pounds = draft.pounds,
            heightInFeet = draft.heightInFeet, weeklyWorkoutGoal = draft.weeklyGoal,
            rateEffortAfterExercise = draft.rateEffort, autoRest = draft.autoRest, restSeconds = draft.restSeconds),
        onboarding = onboarding.copy(completed = true, deferred = false, step = 0,
            name = draft.name.trim(), pounds = draft.pounds, gender = draft.gender,
            heightCm = draft.heightCm()?.bodyNumber(3).orEmpty(), weightKg = draft.weightKg()?.bodyNumber(3).orEmpty(), profileDraft = null),
    )
    // An imported or unchanged historical baseline never becomes a fabricated weigh-in today.
    if (draft.weightEdited && draft.weightKg() != null) {
        // The draft can outlive the day it was opened. Only today's manual reading is editable here.
        val previous = scaleWeights.find { it.date == today && it.healthConnectOrigin == null }
        val id = previous?.id ?: draft.localWeightId.takeUnless { id -> scaleWeights.any { it.id == id } } ?: newId()
        updated = updated.withScaleWeight(ScaleWeightRecord(id = id, date = today,
            weightKg = draft.weightKg()!!, bodyFatPercent = previous?.bodyFatPercent))
    }
    return updated
}
