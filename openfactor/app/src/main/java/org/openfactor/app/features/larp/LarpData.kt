package org.openfactor.app

import java.time.LocalDate
import java.time.ZoneId

/** A training block ending yesterday. The same templates, exercises and serving IDs drive every screen. */
internal fun larpData(today: LocalDate, catalog: List<Exercise>, foods: List<Food>, gym: GymProfile): AppData {
    val byName = catalog.associateBy { it.name.lowercase() }
    fun lift(name: String, kg: Double, reps: Int, sets: Int = 3) = ExampleLift(byName.getValue(name.lowercase()).id, kg, reps, sets)
    val days = listOf(
        "Push" to listOf(lift("Barbell bench press", 57.5, 8, 4), lift("Cable shoulder press", 17.5, 10),
            lift("Dual cable lateral raise", 7.5, 14), lift("Cable rope triceps pushdown", 20.0, 12)),
        "Pull" to listOf(lift("Bent-over barbell row", 50.0, 8, 4), lift("Wide grip cable lat pulldown", 45.0, 10),
            lift("Cable face pull", 15.0, 15), lift("Dumbbell preacher curl", 10.0, 12)),
        "Legs" to listOf(lift("Barbell back squat", 75.0, 6, 4), lift("Barbell Romanian deadlift", 65.0, 8),
            lift("45° leg press", 120.0, 12), lift("Standing machine calf raise", 40.0, 15, 4)),
    )
    val routines = days.map { (name, lifts) ->
        Routine(name = name, exerciseIds = lifts.map { it.id },
            prescriptions = lifts.map { TemplateExercise(it.id, it.sets, it.reps - 2, it.reps + 1) })
    }
    val history = (0 until 13).flatMap { week ->
        days.mapIndexed { index, (name, lifts) ->
            val date = today.minusDays(week * 7L + listOf(6L, 4L, 1L)[index])
            val start = date.atTime(if (date.dayOfWeek.value > 5) 10 else 18, (week * 13 + index * 7) % 50)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            Workout(name = name, routineId = routines[index].id, gymId = gym.id,
                startedAt = start, finishedAt = start + (49 + (week * 5 + index * 3) % 14) * 60_000L,
                exercises = lifts.mapIndexed { place, lift -> lift.session(12 - week, first = place == 0) })
        }.reversed()
    }
    val weights = (90 downTo 0).filter { it % 7 !in 2..3 }.map { back ->
        val kg = 72.0 + back * .03 + listOf(.2, -.1, .3, -.3, .1, .0, -.2, .4)[back % 8]
        ScaleWeightRecord(date = today.minusDays(back.toLong()), weightKg = Math.round(kg * 10) / 10.0)
    }
    val measurements = (12 downTo 0 step 2).map { week ->
        BodyMeasurementRecord(date = today.minusWeeks(week.toLong()), visualBodyFatPercent = 17.0 + week * .15,
            centimeters = mapOf(BodyMeasurement.WAIST to 80.0 + week * .25, BodyMeasurement.CHEST to 99.0 - week * .1,
                BodyMeasurement.NECK to 37.0, BodyMeasurement.RIGHT_BICEP to 34.5 - week * .05))
    }
    val mainLifts = routines.map { it.exerciseIds.first() }
    return AppData(
        routines = routines, history = history, gyms = listOf(gym), favorites = mainLifts.toSet(),
        templateSplits = listOf(TemplateSplit(name = "Push, pull, legs", days = listOf(
            routines[0].id, null, routines[1].id, null, null, routines[2].id, null))),
        onboarding = OnboardingState(completed = true, name = "Kabir", gender = ProfileGender.MAN, heightCm = "175",
            weightKg = weights.last().weightKg.toString(), gymId = gym.id, gymName = gym.name),
        preferences = Preferences(displayName = "Kabir", weeklyWorkoutGoal = 3, stepGoal = 8000,
            foodTracking = true, dismissedTutorials = setOf("food"), dashboard = DashboardPreferences(
                bodyMetrics = listOf("weight", "waist", "visualBodyFat"), exerciseIds = mainLifts, showPhotos = false)),
        scaleWeights = weights, bodyMeasurements = measurements,
        healthConnect = HealthConnectSyncState(
            lastSyncedAtMillis = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            firstDate = today.minusDays(29), lastDate = today, stepsAccess = true,
            dailySteps = (29 downTo 0).map { HealthConnectStepDay(today.minusDays(it.toLong()), 5817L + it * 1709L % 6500) }),
        nutrition = exampleNutrition(today, foods.associateBy { it.id }),
    )
}

private class ExampleLift(val id: String, val kg: Double, val reps: Int, val sets: Int) {
    fun session(week: Int, first: Boolean): SessionExercise {
        val load = kg + (week / if (kg >= 40) 2 else 5) * (if (kg >= 100) 5.0 else 2.5)
        val easy = week == 6
        val warmups = if (!first) emptyList() else buildList<LoggedSet> {
            add(LoggedSet(weightKg = 20.0, reps = 10 + week % 3, warmup = true, completed = true))
            add(LoggedSet(weightKg = 5.0 * Math.round(load * .6 / 5.0), reps = 6, warmup = true, completed = true))
            if (week % 3 != 1 && !easy) add(LoggedSet(weightKg = load - 10, reps = 3, warmup = true, completed = true))
        }
        return SessionExercise(exerciseId = id, sets = warmups + List(if (easy) sets - 1 else sets) { set ->
            LoggedSet(weightKg = if (easy) load - 2.5 else load, reps = reps + week % 2 - set / 2,
                rir = if (easy) 4 else (2 - set / 2), completed = true)
        })
    }
}

private fun exampleNutrition(today: LocalDate, foods: Map<String, Food>): NutritionLog {
    fun portion(key: String, count: Double = 1.0) = foods.getValue("of:$key").serving(count = count)
    val breakfasts = listOf(
        listOf(portion("poha", 2.0), portion("egg_boiled", 2.0), portion("chai")),
        listOf(portion("thepla", 3.0), portion("dahi"), portion("chai")),
        listOf(portion("idli", 4.0), portion("sambar", 1.5), portion("chai")),
    )
    val lunches = listOf(
        listOf(portion("roti-ghee", 3.0), portion("aloo-gobi"), portion("dal-tadka", 1.5), portion("chaas_plain")),
        listOf(portion("rajma-masala", 2.0), portion("rice_cooked", 2.0), portion("dahi")),
        listOf(portion("paneer-bhurji", 1.5), portion("roti", 3.0), portion("chaas_plain")),
    )
    val entries = (41 downTo 0).flatMap { back ->
        val date = today.minusDays(back.toLong())
        val midnight = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        buildList<FoodEntry> {
            fun meal(which: Meal, items: List<FoodServing>) {
                items.forEach { add(FoodEntry(date = date, meal = which, serving = it, loggedAt = midnight + size)) }
            }
            meal(Meal.BREAKFAST, breakfasts[back % 3])
            meal(Meal.LUNCH, lunches[back / 2 % 3])
            if (back > 0) {
                meal(Meal.SNACKS, listOf(portion("banana"), portion("whey"), portion("chai")))
                meal(Meal.DINNER, if (back % 3 == 1) listOf(portion("palak-paneer", 1.5), portion("roti", 3.0))
                    else listOf(portion("chicken-curry", 2.0), portion("rice_cooked", 2.0)))
            }
        }
    }
    return NutritionLog(entries = entries, goals = NutritionGoals(2200, 115,
        plan = BodyPlan(BodyAim.LOSE, 72.2, 175.0, today.year - 29, DayKind.SITTING, 8000, 3, 70.0, .25),
        carbs = 282, fat = 68), meals = listOf(
        SavedMeal(name = "Office lunch", items = lunches.first(), updatedAt = entries.last().loggedAt),
        SavedMeal(name = "Sunday breakfast", items = breakfasts.last(), updatedAt = entries.first().loggedAt)))
}
