package org.openfactor.app

fun WorkoutCommands.editOnboarding(block: (OnboardingState) -> OnboardingState) = update {
    it.copy(onboarding = block(it.onboarding))
}

fun WorkoutCommands.ensureProfileSetup() = update { d ->
    if (d.onboarding.profileDraft != null) d else d.copy(onboarding = d.onboarding.copy(profileDraft = d.profileSetupDraft()))
}
fun WorkoutCommands.editProfileSetup(block: (ProfileSetupDraft) -> ProfileSetupDraft) = update { d ->
    d.copy(onboarding = d.onboarding.copy(profileDraft = block(d.onboarding.profileDraft ?: d.profileSetupDraft())))
}
fun WorkoutCommands.completeProfileSetup(): String? = data.value.let { saveProfile(it.onboarding.profileDraft ?: it.profileSetupDraft()) }
fun WorkoutCommands.saveProfile(draft: ProfileSetupDraft): String? {
    draft.validationError()?.let { return it }
    update { it.withProfileSetup(draft) }
    return null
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
                gymName = d.gyms.firstOrNull()?.name ?: "Everything Gym",
                gymId = null,
                profileDraft = d.profileSetupDraft(),
            )
        else d.onboarding
    d.copy(onboarding = setup.copy(deferred = false))
}

fun WorkoutCommands.applyOnboardingBasics() = update { d ->
    if (!d.onboarding.validBasics()) d
    else
        d.copy(
            preferences =
                d.preferences.copy(
                    displayName = d.onboarding.name.trim(),
                    pounds = d.onboarding.pounds,
                )
        )
}

fun WorkoutCommands.applyOnboardingGym() = update { d ->
    val s = d.onboarding
    val existing =
        if (s.preset == "current") d.gyms.firstOrNull() else d.gyms.find { it.id == s.gymId }
    val gym =
        if (s.preset == "current" && existing != null) existing.copy(name = s.gymName.trim())
        else
            GymProfile(
                id = existing?.id ?: newId(),
                name = s.gymName.trim(),
                equipmentIds =
                    if (s.preset == "blank") emptySet() else equipmentPreset(s.preset),
            )
    d.copy(
        gyms = listOf(gym) + d.gyms.filterNot { it.id == gym.id },
        onboarding = s.copy(gymId = gym.id),
    )
}

fun WorkoutCommands.finishOnboarding() = update {
    it.copy(onboarding = it.onboarding.copy(completed = true, deferred = false))
}
