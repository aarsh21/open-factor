package org.openfactor.app

fun WorkoutCommands.ensureProfileSetup() = update { d ->
    if (d.onboarding.profileDraft != null) d else d.copy(onboarding = d.onboarding.copy(profileDraft = d.profileSetupDraft()))
}
fun WorkoutCommands.editProfileSetup(block: (ProfileSetupDraft) -> ProfileSetupDraft) = update { d ->
    d.copy(onboarding = d.onboarding.copy(profileDraft = block(d.onboarding.profileDraft ?: d.profileSetupDraft())))
}
fun WorkoutCommands.completeProfileSetup(): String? {
    val draft = data.value.let { it.onboarding.profileDraft ?: it.profileSetupDraft() }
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
/** Saves a goal that was worked out again later, with the weight and height it came from. Returns what was there before, for an Undo. */
fun WorkoutCommands.saveGoalPlan(draft: ProfileSetupDraft): Pair<NutritionGoals, Int?>? {
    if (draft.validationError() != null || draft.calorieGoal() == null) return null
    val before = data.value.let { it.nutrition.goals to it.preferences.stepGoal }
    update { it.withProfileSetup(draft).withGoalPlan(draft) }
    return before
}
fun WorkoutCommands.undoGoalPlan(before: Pair<NutritionGoals, Int?>) = update {
    it.copy(nutrition = it.nutrition.copy(goals = before.first), preferences = it.preferences.copy(stepGoal = before.second))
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
