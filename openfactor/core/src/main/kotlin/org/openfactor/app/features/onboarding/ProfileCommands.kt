package org.openfactor.app

fun WorkoutCommands.ensureProfileSetup() = update { d ->
    if (d.onboarding.profileDraft != null) d else d.copy(onboarding = d.onboarding.copy(profileDraft = d.profileSetupDraft()))
}
fun WorkoutCommands.editProfileSetup(block: (ProfileSetupDraft) -> ProfileSetupDraft) = update { d ->
    d.copy(onboarding = d.onboarding.copy(profileDraft = block(d.onboarding.profileDraft ?: d.profileSetupDraft())))
}
fun WorkoutCommands.completeProfileSetup(): String? {
    val draft = data.value.let { it.onboarding.profileDraft ?: it.profileSetupDraft() }.asked()
    draft.validationError()?.let { return it }
    var error: String? = null
    update { before ->
        val saved = before.withProfileSetup(draft).let { it.copy(preferences = it.preferences.copy(foodTracking = draft.eats)) }.withGoalPlan(draft)
        // Ready-made workouts are for an empty app; templates someone made are never joined by strangers.
        if (!draft.trains || !draft.plan || before.routines.isNotEmpty()) return@update saved
        val catalog = exercises(before)
        if (catalog.isEmpty()) { error = "Your exercises are still loading. Try again in a moment."; return@update before }
        val ids = catalog.mapTo(HashSet()) { it.id }
        starterWeek(draft.days)?.takeIf { week -> week.days.filterNotNull().all { day -> day.prescriptions.all { it.exerciseId in ids } } }
            ?.let { saved.withStarterSplit(it, catalog) } ?: saved
    }
    return error
}
fun WorkoutCommands.saveProfile(draft: ProfileSetupDraft): String? {
    draft.validationError()?.let { return it }
    update { it.withProfileSetup(draft) }
    return null
}
/** Everything saving a goal touched, on both sides of it. */
class GoalChange(val before: AppData, val after: AppData)

/** Saves a goal that was worked out again later, with the weight and height it came from. Null when these answers change no goal. */
fun WorkoutCommands.saveGoalPlan(draft: ProfileSetupDraft): GoalChange? {
    if (draft.validationError() != null) return null
    var change: GoalChange? = null
    update { before ->
        val after = before.withGoalAnswers(draft)
        if (after.nutrition.goals == before.nutrition.goals && draft.calorieGoal() == null) before else after.also { change = GoalChange(before, it) }
    }
    return change
}
/** Puts back what the goal changed. Whatever was changed again since then stays as it is now. */
fun WorkoutCommands.undoGoalPlan(change: GoalChange) = update { now ->
    val (before, after) = change.before to change.after
    fun <T> back(of: (AppData) -> T): T = if (of(now) == of(after)) of(before) else of(now)
    val weighed = after.scaleWeights.filterNot { it in before.scaleWeights }.toSet()
    now.copy(
        nutrition = now.nutrition.copy(goals = back { it.nutrition.goals }),
        preferences = now.preferences.copy(stepGoal = back { it.preferences.stepGoal }, pounds = back { it.preferences.pounds }, heightInFeet = back { it.preferences.heightInFeet }),
        onboarding = now.onboarding.copy(gender = back { it.onboarding.gender }, heightCm = back { it.onboarding.heightCm }, profileDraft = back { it.onboarding.profileDraft }),
        scaleWeights = if (now.scaleWeights == after.scaleWeights) before.scaleWeights
            else now.scaleWeights.mapNotNull { record -> if (record in weighed) before.scaleWeights.find { it.id == record.id } else record },
    )
}
fun WorkoutCommands.skipProfileSetup() = update { d ->
    d.copy(onboarding = d.onboarding.copy(deferred = true, profileDraft = d.onboarding.profileDraft ?: d.profileSetupDraft()))
}

fun WorkoutCommands.restartOnboarding() = update { d ->
    val setup =
        if (d.onboarding.completed)
            d.onboarding.copy(
                step = 0,
                completed = false,
                name = d.preferences.displayName,
                pounds = d.preferences.pounds,
                preset = "current",
                gymName = d.gyms.firstOrNull()?.name ?: "Everything gym",
                gymId = null,
                profileDraft = d.profileSetupDraft(),
            )
        else d.onboarding
    d.copy(onboarding = setup.copy(deferred = false))
}
