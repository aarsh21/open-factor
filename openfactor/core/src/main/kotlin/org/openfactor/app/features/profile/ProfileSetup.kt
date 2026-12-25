package org.openfactor.app

import java.time.LocalDate
import kotlin.math.floor
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject

enum class ProfileGender(val label: String) {
    MAN("Man"), WOMAN("Woman"), NON_BINARY("Non-binary"), UNSPECIFIED("Prefer not to say");
}

/** One question each, answered by touching the thing itself. */
enum class SetupStep { CHOOSE, WEEK, HEALTH, AIM, WEIGHT, MOVE, PLAN, ASSIST, READY }

/** The questions a calorie goal is worked out from, asked in the first run and again whenever someone wants a new goal. */
val GoalSteps = setOf(SetupStep.AIM, SetupStep.WEIGHT, SetupStep.MOVE, SetupStep.PLAN)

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
    /** Null is someone who wants no calorie goal; nothing further is then asked about it. */
    val aim: BodyAim? = null,
    val ageText: String = "",
    val day: DayKind = DayKind.SITTING,
    val steps: Int = GoalPlanner.STEPS,
    /** As wished for. [planner] keeps both to what can be offered. */
    val paceKg: Double? = null,
    val targetKg: Double? = null,
    /** Calories someone typed over the ones worked out. Choosing a pace again goes back to those. */
    val ownKcal: Int? = null,
    /** "Other" was chosen, which leaves [gender] as it was: not said is not the same as not asked yet. */
    val genderSaid: Boolean = false,
) {
    /** The questions that apply, in order. Health Connect is only asked about on a phone that can have it, a photo of a meal only of someone who logs food. */
    fun steps(health: Boolean): List<SetupStep> = SetupStep.entries.filter { step ->
        when (step) {
            SetupStep.WEEK -> trains
            SetupStep.HEALTH -> health
            SetupStep.AIM, SetupStep.ASSIST -> eats
            SetupStep.MOVE -> planning && !minor
            SetupStep.PLAN -> planning && !minor && !tooMuch
            else -> true
        }
    }
    /** Someone who logs food and has said what it is for. */
    val planning: Boolean get() = eats && aim != null
    fun age(): Int? = ageText.trim().toIntOrNull()?.takeIf { it in 13..110 }
    val minor: Boolean get() = age()?.let { it < GoalPlanner.ADULT } == true
    val knowsGender: Boolean get() = genderSaid || gender != ProfileGender.UNSPECIFIED
    /** Null until everything a goal needs is known. Grown-ups only: the equations were made for them. */
    fun planner(): GoalPlanner? = anyPlanner()?.takeIf { it.workable }
    /** A day that comes to more than a goal can be. */
    val tooMuch: Boolean get() = anyPlanner()?.workable == false
    private fun anyPlanner(): GoalPlanner? {
        if (!planning || !knowsGender) return null
        val kg = weightKg() ?: return null
        val cm = heightCm() ?: return null
        val years = age()?.takeIf { GoalPlanner.fits(kg, cm, it) } ?: return null
        return GoalPlanner(kg, cm, years, gender, day, steps, if (trains && days.isNotEmpty()) weeklyGoal else 0)
    }
    /** What the goal is worked out for: the wish, or holding steady where losing more would be too much. */
    fun plannedAim(planner: GoalPlanner): BodyAim = (aim ?: BodyAim.HOLD).takeIf { planner.can(it, pounds) } ?: BodyAim.HOLD
    /** Of someone's own number: the pace it comes to. Null when it leads the other way, nowhere, or faster than the app would plan. */
    fun plannedPace(planner: GoalPlanner): Double? = if (ownKcal == null) planner.pace(plannedAim(planner), pounds, paceKg) else plannedAim(planner).let { aim ->
        planner.paceOf(aim, ownKcal).takeIf { it >= .05 && it <= (planner.paces(aim, pounds).maxOrNull() ?: 0.0) + .01 }
    }
    /** Whole kilograms or pounds, as it is shown. */
    fun plannedTarget(planner: GoalPlanner): Double? {
        if (ownKcal != null && plannedPace(planner) == null) return null
        val range = planner.targets(plannedAim(planner), pounds) ?: return null
        val unit = if (pounds) GoalPlanner.KG_PER_LB else 1.0
        return ((planner.target(plannedAim(planner), pounds, targetKg)!! / unit).roundToInt() * unit).coerceIn(range)
    }
    fun calorieGoal(): CalorieGoal? = planner()?.let { plan -> plan.goal(plannedAim(plan), plannedPace(plan)).let { if (ownKcal == null) it else it.copy(change = ownKcal - it.need.total) } }
    /** None for a typed number: it is theirs, and does not follow their weight. */
    fun bodyPlan(today: LocalDate): BodyPlan? = planner()?.takeIf { ownKcal == null }?.let {
        BodyPlan(plannedAim(it), it.weightKg, it.heightCm, today.year - it.age, day, steps, it.workouts, plannedTarget(it), plannedPace(it))
    }
    /** On the same question, or on the next one where this phone or these answers leave it out. */
    fun on(health: Boolean): ProfileSetupDraft = if (step in steps(health)) this else copy(step = steps(health).first { it > step })
    /** One question on, or back. Null past either end. */
    fun moved(by: Int, health: Boolean): ProfileSetupDraft? = steps(health).let { asked -> asked.getOrNull(asked.indexOf(on(health).step) + by) }?.let { copy(step = it) }
    fun canContinue(): Boolean = when (step) {
        SetupStep.CHOOSE -> trains || eats
        SetupStep.WEEK -> days.isNotEmpty()
        SetupStep.HEALTH, SetupStep.ASSIST, SetupStep.MOVE, SetupStep.PLAN -> true
        SetupStep.AIM -> aim != null
        SetupStep.WEIGHT -> if (!planning) asked().bodyError() == null
            else bodyError() == null && goalError() == null && weightKg() != null && heightCm() != null && age() != null && (minor || knowsGender)
        SetupStep.READY -> asked().validationError() == null
    }
    /** The goal is the days: nobody is asked the same thing twice. */
    fun withDays(chosen: Set<Int>) = copy(days = chosen, weeklyGoal = chosen.size.coerceAtLeast(1))
    /** No days is no weekly goal and no ready-made week: templates are waiting whenever they are wanted. */
    fun withoutWeek() = copy(days = emptySet())
    /** The same without naming the days. Zero is no goal. */
    fun withWeeklyGoal(count: Int) = withDays(if (count <= 0) emptySet() else spreadDays(count))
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
    /** A number that is fine to keep but that no goal can be worked out from. */
    fun goalError(): String? = when {
        !planning || minor -> null
        weightKg()?.let { it !in GoalPlanner.WEIGHTS } == true -> "A goal needs a weight from ${if (pounds) "67 to 661 lb" else "30 to 300 kg"}."
        heightCm()?.let { it !in GoalPlanner.HEIGHTS } == true -> "A goal needs a height from ${if (heightInFeet) "4 ft to 7 ft 6 in" else "120 to 230 cm"}."
        else -> null
    }
    /** Without what only a goal asks about, when it is not usable: nobody is held up by a field they can no longer see. */
    fun asked(): ProfileSetupDraft = if (planning || heightCm() != null) this else copy(heightText = "", heightInchesText = "")
    /** [to] as a screen reader asks for it: one whole kilogram or pound further, however small the step it asked for. */
    fun movedTarget(planner: GoalPlanner, to: Double): Double? {
        val range = planner.targets(plannedAim(planner), pounds) ?: return null
        val now = plannedTarget(planner) ?: return null
        val unit = if (pounds) GoalPlanner.KG_PER_LB else 1.0
        val by = (to - now) / unit
        return (now + (by.roundToInt().takeIf { it != 0 } ?: if (by > .01) 1 else if (by < -.01) -1 else 0) * unit).coerceIn(range)
    }
    /** For when a goal was set some other way: finishing these questions must not bring an older one back. */
    fun withoutGoal(): ProfileSetupDraft = copy(aim = null, paceKg = null, targetKg = null, ownKcal = null)
    /** The body as [answers] have it, for a setup that was left half way: finishing it must not bring back an older weight or height. */
    fun withBodyOf(answers: ProfileSetupDraft): ProfileSetupDraft = copy(gender = answers.gender, genderSaid = answers.genderSaid, ageText = answers.ageText,
        pounds = answers.pounds, weightText = answers.weightText, weightEdited = false, weightSourceDate = answers.weightSourceDate, weightSourceId = answers.weightSourceId,
        heightInFeet = answers.heightInFeet, heightText = answers.heightText, heightInchesText = answers.heightInchesText, day = answers.day, steps = answers.steps)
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
        return copy(pounds = value, weightText = kg?.bodyWeightNumber(value, 3).orEmpty(), paceKg = null, targetKg = null)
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
        .put("aim", aim?.name).put("ageText", ageText).put("day", day.name).put("steps", steps).put("paceKg", paceKg).put("targetKg", targetKg).put("genderSaid", genderSaid).put("ownKcal", ownKcal)

    companion object {
        fun fromJson(j: JSONObject): ProfileSetupDraft = ProfileSetupDraft(
            step = SetupStep.entries.find { it.name == j.optString("step") } ?: if (j.optString("step") == "PRACTICE") SetupStep.READY else stepBefore016(j), name = j.optString("name"),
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
            aim = BodyAim.entries.find { it.name == j.optString("aim") }, ageText = j.optString("ageText"),
            day = DayKind.entries.find { it.name == j.optString("day") } ?: DayKind.SITTING,
            steps = j.optInt("steps", GoalPlanner.STEPS).takeIf { it in STEP_GOALS } ?: GoalPlanner.STEPS,
            paceKg = j.optDouble("paceKg").takeIf { it > 0 && it <= 2 }, targetKg = j.optDouble("targetKg").takeIf { it in 1.0..1500.0 },
            genderSaid = j.optBoolean("genderSaid"),
            ownKcal = j.optInt("ownKcal").takeIf { it in NutritionGoals.MIN_GOAL_KCAL..NutritionGoals.MAX_GOAL_KCAL },
        )

        /** Until 0.15.1 a draft counted its way through the questions that applied, and neither Health Connect nor photos were among them. */
        private fun stepBefore016(j: JSONObject): SetupStep = SetupStep.entries
            .filter { it in setOf(SetupStep.CHOOSE, SetupStep.WEEK, SetupStep.WEIGHT, SetupStep.READY) && (it != SetupStep.WEEK || j.optBoolean("trains", true)) }
            .let { it[j.optInt("stage").coerceIn(it.indices)] }
    }
}

/** What a step goal can be, in steps of 500. */
val STEP_GOALS = 2000..20_000

private fun latestProfileWeight(records: List<ScaleWeightRecord>, today: LocalDate): ScaleWeightRecord? = records
    .filter { it.date <= today && it.weightKg.isFinite() && it.weightKg in 1.0..1000.0 }
    .maxWithOrNull(compareBy<ScaleWeightRecord> { it.date }.thenBy { it.healthConnectOrigin == null })

fun AppData.profileSetupDraft(today: LocalDate = LocalDate.now()): ProfileSetupDraft {
    val p = preferences
    val old = onboarding
    val legacyWeight = old.weightKg.bodyDecimal()?.takeIf { it in 1.0..1000.0 }
    val height = old.heightCm.bodyDecimal()?.takeIf { it in 30.0..300.0 }
    val current = latestProfileWeight(scaleWeights, today)
    val goal = nutrition.goals.plan
    val manualToday = scaleWeights.firstOrNull { it.date == today && it.healthConnectOrigin == null }
    return ProfileSetupDraft(
        name = if (!old.completed && !old.deferred && old.name.isNotBlank()) old.name
            else p.displayName.takeUnless { it == "Athlete" && !old.completed }.orEmpty(),
        gender = old.gender, pounds = p.pounds, heightInFeet = false,
        weightText = current?.weightKg?.bodyWeightNumber(p.pounds, 3) ?: legacyWeight?.bodyWeightNumber(p.pounds, 3).orEmpty(),
        heightText = height?.bodyNumber(3).orEmpty(), weeklyGoal = p.weeklyWorkoutGoal ?: 3,
        // Someone who has no goal is not given one by saving something else.
        days = if (old.completed && p.weeklyWorkoutGoal == null) emptySet() else spreadDays(p.weeklyWorkoutGoal ?: 3),
        rateEffort = p.rateEffortAfterExercise, autoRest = p.autoRest, restSeconds = p.restSeconds,
        weightEdited = current == null && legacyWeight != null && !old.completed,
        weightSourceDate = current?.date?.toString(), weightSourceId = current?.id,
        localWeightId = manualToday?.id ?: newId(),
        // A new app offers both halves. Later, food is as someone left it.
        eats = p.foodTracking || !old.completed && !old.deferred && history.isEmpty(), plan = routines.isEmpty(),
        aim = goal?.aim, ageText = goal?.let { "${today.year - it.bornIn}" }.orEmpty(), day = goal?.day ?: DayKind.SITTING,
        steps = p.stepGoal?.coerceIn(STEP_GOALS) ?: GoalPlanner.STEPS, paceKg = goal?.paceKg, targetKg = goal?.targetKg, genderSaid = goal != null,
    ).withHeightInFeet(p.heightInFeet)
}

fun AppData.withProfileSetup(draft: ProfileSetupDraft, today: LocalDate = LocalDate.now()): AppData {
    require(draft.validationError() == null) { draft.validationError().orEmpty() }
    val updated = copy(
        preferences = preferences.copy(displayName = draft.name.trim().ifEmpty { preferences.displayName }, pounds = draft.pounds,
            heightInFeet = draft.heightInFeet, weeklyWorkoutGoal = draft.weeklyGoal.takeIf { draft.trains && draft.days.isNotEmpty() },
            rateEffortAfterExercise = draft.rateEffort, autoRest = draft.autoRest, restSeconds = draft.restSeconds),
        onboarding = onboarding.copy(completed = true, deferred = false, step = 0,
            name = draft.name.trim(), pounds = draft.pounds, gender = draft.gender,
            heightCm = draft.heightCm()?.bodyNumber(3).orEmpty(), weightKg = draft.weightKg()?.bodyNumber(3).orEmpty(), profileDraft = null),
    )
    return updated.withTypedWeight(draft, today)
}

/** An imported or unchanged historical baseline never becomes a fabricated weigh-in today. */
private fun AppData.withTypedWeight(draft: ProfileSetupDraft, today: LocalDate): AppData {
    val kg = draft.weightKg()?.takeIf { draft.weightEdited } ?: return this
    // The draft can outlive the day it was opened. Only today's manual reading is editable here.
    val previous = scaleWeights.find { it.date == today && it.healthConnectOrigin == null }
    val id = previous?.id ?: draft.localWeightId.takeUnless { id -> scaleWeights.any { it.id == id } } ?: newId()
    return withScaleWeight(ScaleWeightRecord(id = id, date = today, weightKg = kg, bodyFatPercent = previous?.bodyFatPercent))
}

/** Only what the questions about a goal ask: the rest of the profile, and the setup itself, stay as they are. */
fun AppData.withGoalAnswers(draft: ProfileSetupDraft, today: LocalDate = LocalDate.now()): AppData = copy(
    preferences = preferences.copy(pounds = draft.pounds, heightInFeet = draft.heightInFeet),
    onboarding = onboarding.copy(gender = draft.gender, heightCm = draft.heightCm()?.bodyNumber(3) ?: onboarding.heightCm, profileDraft = onboarding.profileDraft?.withBodyOf(draft)?.withoutGoal()),
).withTypedWeight(draft, today).withGoalPlan(draft, today)

/** The calorie goal the answers lead to, and the steps it counts on. Without an aim whatever was set before stays. */
fun AppData.withGoalPlan(draft: ProfileSetupDraft, today: LocalDate = LocalDate.now()): AppData {
    // "None will be set" also holds for the one that was worked out before the age was put right. A typed one is theirs.
    val goal = draft.calorieGoal() ?: return if (!draft.minor && !draft.tooMuch || nutrition.goals.plan == null) this else copy(nutrition = nutrition.copy(goals = nutrition.goals.withoutPlan()))
    return copy(nutrition = nutrition.copy(goals = nutrition.goals.copy(kcal = goal.kcal, protein = goal.protein, plan = draft.bodyPlan(today))),
        preferences = preferences.copy(stepGoal = draft.steps))
}
