package org.openfactor.app

import java.time.LocalDate
import java.util.Collections
import java.util.IdentityHashMap

/**
 * What putting back one part does: [added] is new to the app, [replaced] was there and is different in the file, and
 * [left] is in the file only and stays there. [total] is how many the file has.
 */
data class RestoreChange(val part: RestorePart, val name: String, val total: Int, val added: Int, val replaced: Int, val left: Int = 0) {
    val any: Boolean get() = added + replaced > 0
}

class Restored(val data: AppData, val changes: List<RestoreChange>)

/**
 * Adds [chosen] parts of [file]. Nothing in the app is removed: a record of the same id is as it is in the file
 * afterwards, every other one stays. [catalog] holds the ids of the exercises that come with the app.
 */
fun AppData.restoring(file: BackupContents, chosen: Set<RestorePart>, catalog: Set<String>): Restored {
    val changes = mutableListOf<RestoreChange>()
    var data = this
    for (part in RestorePart.entries) {
        if (part !in chosen || part !in file.parts) continue
        val (next, change) = data.with(part, file, catalog)
        data = next
        changes += change
    }
    return Restored(data, changes)
}

/** What each part of [file] would do on its own, before anybody chooses. */
fun AppData.restoreChanges(file: BackupContents, catalog: Set<String>): List<RestoreChange> = file.parts.flatMap { restoring(file, setOf(it), catalog).changes }

/** One list joined with the file's. The same list when the file has nothing else to say. */
private class Joined<T>(val all: List<T>, val added: Int, val replaced: Int)

private fun <T> List<T>.join(theirs: List<T>, id: (T) -> Any, meet: (T, T) -> T = { _, saved -> saved }): Joined<T> {
    val saved = theirs.associateByTo(LinkedHashMap(), id)
    var replaced = 0
    val kept = map { mine -> saved.remove(id(mine))?.let { meet(mine, it) }?.takeIf { it != mine }?.also { replaced++ } ?: mine }
    return if (saved.isEmpty() && replaced == 0) Joined(this, 0, 0) else Joined(kept + saved.values, saved.size, replaced)
}

private fun <T> Joined<T>.inOrder(order: Comparator<T>): List<T> = if (added == 0) all else all.sortedWith(order)

private fun AppData.with(part: RestorePart, file: BackupContents, catalog: Set<String>): Pair<AppData, RestoreChange> {
    val theirs = file.data
    fun <T> change(joined: Joined<T>, total: Int, one: String, many: String, left: Int = 0) = RestoreChange(part, total.counted(one, many), total, joined.added, joined.replaced, left)
    /** For what there is one of: [new] when nothing was set before. */
    fun one(next: AppData, name: String, new: Boolean) = next to RestoreChange(part, name, 1, if (next != this && new) 1 else 0, if (next != this && !new) 1 else 0)
    return when (part) {
        RestorePart.WORKOUTS -> {
            val own = withExercisesOf(theirs, theirs.history.flatMapTo(HashSet()) { workout -> workout.exercises.map { it.exerciseId } })
            val known = catalog + own.customExercises.map { it.id }
            // A correction somebody is still typing can only be saved onto the workout it was begun on.
            val (edited, others) = theirs.history.partition { it.id == pastWorkoutEdit?.original?.id }
            val saved = others.filter { it.finishedAt != null && it.id != active?.id }.map { it.named(file.exerciseNames, known) }
            val joined = history.join(saved, { it.id }) { mine, workout -> workout.meeting(mine, known, notes = file.noted == null || workout.id in file.noted) }
            own.copy(history = joined.inOrder(compareByDescending { it.startedAt })) to change(joined, theirs.history.size, "workout", "workouts", left = edited.size)
        }
        RestorePart.TEMPLATES -> {
            val own = withExercisesOf(theirs, theirs.routines.flatMapTo(HashSet()) { it.exerciseIds })
            val routines = routines.join(theirs.routines, { it.id })
            val splits = templateSplits.join(theirs.templateSplits, { it.id })
            // Where somebody is in their week belongs to the splits it came with.
            val next = own.copy(routines = routines.all, templateSplits = splits.all).let {
                if (templateSplits.isEmpty()) it.copy(nextSplitId = theirs.nextSplitId, splitPlace = theirs.splitPlace) else it
            }
            next to RestoreChange(part, listOf(theirs.routines.size.counted("template", "templates"), theirs.templateSplits.size.counted("split", "splits"))
                .take(if (theirs.templateSplits.isEmpty()) 1 else 2).inWords(), theirs.routines.size + theirs.templateSplits.size, routines.added + splits.added, routines.replaced + splits.replaced)
        }
        RestorePart.OWN_EXERCISES -> customExercises.join(theirs.customExercises, { it.id }).let {
            copy(customExercises = it.all) to change(it, theirs.customExercises.size, "exercise of your own", "exercises of your own")
        }
        RestorePart.FOOD_LOG -> nutrition.entries.joinFood(theirs.nutrition.entries, { it.id }, { entry, id -> entry.copy(id = id) }, ReadableFood.entryLooks, ReadableFood::amountOf).let {
            val order = compareBy<FoodEntry>({ entry -> entry.date }, { entry -> entry.loggedAt })
            showingFood(it.added > 0).copy(nutrition = nutrition.copy(entries = it.inOrder(order))) to change(it, theirs.nutrition.entries.size, "food eaten", "foods eaten")
        }
        RestorePart.OWN_FOODS -> {
            val foods = nutrition.foods.joinFood(theirs.nutrition.foods, { it.id }, { food, id -> food.copy(id = id) }, ReadableFood.foodLooks)
            val meals = nutrition.meals.joinFood(theirs.nutrition.meals, { it.id }, { meal, id -> meal.copy(id = id) }, ReadableFood.mealLooks)
            showingFood(foods.added + meals.added > 0).copy(nutrition = nutrition.copy(foods = foods.all, meals = meals.all)) to
                RestoreChange(part, (theirs.nutrition.foods.size + theirs.nutrition.meals.size).counted("food or meal of your own", "foods and meals of your own"), theirs.nutrition.foods.size + theirs.nutrition.meals.size, foods.added + meals.added, foods.replaced + meals.replaced)
        }
        RestorePart.FOOD_GOALS -> {
            val mine = nutrition.goals; val saved = theirs.nutrition.goals
            val goals = mine.copy(kcal = saved.kcal ?: mine.kcal, protein = saved.protein ?: mine.protein, carbs = saved.carbs ?: mine.carbs, fat = saved.fat ?: mine.fat)
            // The answers a goal was worked out from belong to that goal only.
            val plan = if (saved.kcal != null) saved.plan ?: mine.plan.takeIf { goals.kcal == mine.kcal } else mine.plan
            one(copy(nutrition = nutrition.copy(goals = goals.copy(plan = plan)), preferences = preferences.copy(stepGoal = theirs.preferences.stepGoal ?: preferences.stepGoal)),
                "Goals", mine == NutritionGoals() && preferences.stepGoal == null)
        }
        RestorePart.WEIGHT -> {
            // Health Connect gives one reading a day. The one that is here is as good as the one in the file.
            val days = scaleWeights.mapTo(HashSet()) { it.date }; val ids = scaleWeights.mapTo(HashSet()) { it.id }
            val (left, saved) = theirs.scaleWeights.partition { !it.owner.manual && it.id !in ids && it.date in days }
            val joined = scaleWeights.join(saved, { it.id })
            val same = scaleWeights.mapTo(HashSet()) { it.date to it.weightKg }
            copy(scaleWeights = joined.inOrder(compareByDescending { it.date })) to change(joined, theirs.scaleWeights.size, "weigh-in", "weigh-ins", left.count { (it.date to it.weightKg) !in same })
        }
        RestorePart.MEASUREMENTS -> bodyMeasurements.join(theirs.bodyMeasurements, { it.id }).let { joined ->
            copy(bodyMeasurements = joined.inOrder(compareByDescending { it.date })) to change(joined, theirs.bodyMeasurements.size, "day of measurements", "days of measurements")
        }
        // A picture is never swapped for another one: that would delete the only copy.
        RestorePart.PHOTOS -> progressPhotos.join(theirs.progressPhotos, { it.id }) { mine, saved -> mine.copy(photos = saved.photos + mine.photos, notes = mine.notes.ifBlank { saved.notes }) }.let { joined ->
            copy(progressPhotos = joined.inOrder(compareByDescending { it.date })) to run {
                // Counted in pictures: a day that gains one is no day replaced.
                val here = progressPhotos.associate { it.id to it.photos }
                val pictures = theirs.progressPhotos.flatMap { day -> day.photos.map { (pose, picture) -> here[day.id]?.get(pose) to picture } }
                val new = pictures.count { it.first == null }
                RestoreChange(part, pictures.size.counted("progress photo", "progress photos"), pictures.size, new, if (new == 0) joined.replaced else 0, pictures.count { (mine, saved) -> mine != null && mine != saved })
            }
        }
        RestorePart.STEPS -> healthConnect.withSteps(theirs.healthConnect).let { joined ->
            copy(healthConnect = joined.first) to change(joined.second, theirs.healthConnect.dailySteps.size, "day of steps", "days of steps", left = theirs.healthConnect.dailySteps.map { it.date }.minus(joined.first.dailySteps.mapTo(HashSet()) { it.date }).size)
        }
        RestorePart.PROFILE -> one(copy(
            preferences = preferences.copy(displayName = theirs.preferences.displayName.takeUnless { it == NO_NAME } ?: preferences.displayName,
                weeklyWorkoutGoal = theirs.preferences.weeklyWorkoutGoal ?: preferences.weeklyWorkoutGoal),
            onboarding = onboarding.copy(gender = theirs.onboarding.gender.takeUnless { it == ProfileGender.UNSPECIFIED } ?: onboarding.gender,
                heightCm = theirs.onboarding.heightCm.ifBlank { onboarding.heightCm }),
        ), "Profile", profileUnset())
        RestorePart.SETTINGS -> one(copy(preferences = PreferencesCodec.overlay(preferences, file.settings)), "Settings", new = false).let { (next, change) ->
            // Only so many food notes fit, and those in the app come first.
            next to change.copy(left = theirs.preferences.foodNotes.count { note -> next.preferences.foodNotes.none { it.equals(note, ignoreCase = true) } })
        }
        RestorePart.EXERCISE_SETTINGS -> one(copy(exerciseDefaults = exerciseDefaults + theirs.exerciseDefaults, favorites = favorites + theirs.favorites),
            "Exercise settings", exerciseDefaults.keys.none { it in theirs.exerciseDefaults })
        RestorePart.GYMS -> {
            // Every phone starts with a gym of its own that is the same but for its id.
            fun GymProfile.looks() = copy(id = "")
            val here = gyms.mapTo(HashSet()) { it.looks() }; val ids = gyms.mapTo(HashSet()) { it.id }
            val joined = gyms.join(theirs.gyms.filterNot { it.id !in ids && it.looks() in here }, { it.id })
            copy(gyms = joined.all) to change(joined, theirs.gyms.size, "gym", "gyms")
        }
    }
}

private fun AppData.showingFood(added: Boolean) = if (added) copy(preferences = preferences.copy(foodTracking = true)) else this

/** A workout or template is of no use without the exercises somebody made for it. Those that are here stay as they are. */
private fun AppData.withExercisesOf(theirs: AppData, used: Set<String>): AppData {
    val here = customExercises.mapTo(HashSet()) { it.id }
    val missing = theirs.customExercises.filter { it.id in used && it.id !in here }
    return if (missing.isEmpty()) this else copy(customExercises = customExercises + missing)
}

private fun Workout.named(names: Map<String, String>, known: Set<String>): Workout =
    if (exercises.all { it.exerciseId in known || it.exerciseName != null || it.exerciseId !in names }) this
    else copy(exercises = exercises.map { if (it.exerciseId in known) it else it.copy(exerciseName = it.exerciseName ?: names[it.exerciseId]) })

/** This workout from the file, beside [mine] of the same id. What the file does not say, or only one phone knows, is no difference. */
private fun Workout.meeting(mine: Workout, known: Set<String>, notes: Boolean): Workout {
    val entries = mine.exercises.associateBy { it.id }
    return copy(restUntil = mine.restUntil, selectedExerciseId = mine.selectedExerciseId, notes = if (notes) this.notes else mine.notes, exercises = exercises.map { entry ->
        val here = entries[entry.id]?.takeIf { it.exerciseId == entry.exerciseId } ?: return@map entry
        entry.copy(exerciseName = here.exerciseName ?: entry.exerciseName.takeIf { entry.exerciseId !in known }, fallbackMetrics = here.fallbackMetrics, lastNoteDismissed = here.lastNoteDismissed, notes = if (notes) entry.notes else here.notes)
    })
}

/**
 * Files from before 0.26 leave out the id of food, so it is told by how it looks: an older file's record is the one that
 * is here, and what came from an older file takes the id a newer one has for it.
 */
private fun <T> List<T>.joinFood(theirs: List<T>, id: (T) -> String, named: (T, String) -> T, looks: List<ReadableFood.Look<T>>, meet: (T, T) -> T = { mine, _ -> mine }): Joined<T> {
    val here = mapTo(HashSet(), id); val there = theirs.mapTo(HashSet(), id)
    val (exact, readable) = theirs.filter { id(it) !in here }.partition { ReadableFood.known(id(it)) }
    val (own, restored) = filter { id(it) !in there }.partition { ReadableFood.known(id(it)) }
    val renamed = pairs(restored, exact, looks); val same = pairs(readable, own + restored.filterNot(renamed::containsKey), looks)
    val mine = if (renamed.isEmpty()) this else map { record -> renamed[record]?.let { named(record, id(it)) } ?: record }
    val joined = mine.join(if (same.isEmpty()) theirs else theirs.map { saved -> same[saved]?.let { meet(it, saved) } ?: saved }, id)
    // An exact record that says no more than the one it takes over still brings the id.
    return if (renamed.isNotEmpty() && joined.added + joined.replaced == 0) Joined(mine, 0, renamed.size) else joined
}

/** Who of [these] is who of [those]. The first of [looks] is asked about everybody before the next. */
private fun <T> pairs(these: List<T>, those: List<T>, looks: List<ReadableFood.Look<T>>): Map<T, T> {
    val found = IdentityHashMap<T, T>()
    if (these.isEmpty() || those.isEmpty()) return found
    val taken = Collections.newSetFromMap(IdentityHashMap<T, Boolean>())
    for (look in looks) {
        val free = those.filterNot(taken::contains).groupByTo(HashMap(), look.of)
        val asking = these.filterNot(found::containsKey).groupBy(look.of)
        for ((sight, all) in asking) {
            val answers = free[sight] ?: continue
            if (!look.alone || all.size == 1 && answers.size == 1) all.zip(answers).forEach { (one, other) -> found[one] = other; taken += other }
        }
    }
    return found
}

/** The app keeps the last 30 days. A day only ever gains steps, so the higher count is the later one. */
private fun HealthConnectSyncState.withSteps(file: HealthConnectSyncState): Pair<HealthConnectSyncState, Joined<HealthConnectStepDay>> {
    // Nobody has walked next week. Such a day would push the real ones out of the 30.
    val soon = LocalDate.now().plusDays(1)
    val saved = file.copy(dailySteps = file.dailySteps.filter { it.date <= soon })
    if (saved.dailySteps.isEmpty()) return this to Joined(dailySteps, 0, 0)
    val last = listOfNotNull(lastDate, (dailySteps + saved.dailySteps).maxOfOrNull { it.date }).max()
    val first = last.minusDays(29)
    val joined = dailySteps.join(saved.dailySteps.filter { it.date >= first }, { it.date }) { mine, theirs -> maxOf(mine, theirs, compareBy { it.count }) }
    if (joined.added + joined.replaced == 0) return this to joined
    val days = joined.all.filter { it.date >= first }.sortedBy { it.date }
    return copy(lastSyncedAtMillis = lastSyncedAtMillis ?: saved.lastSyncedAtMillis ?: last.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli(),
        firstDate = maxOf(first, minOf(firstDate ?: first, days.first().date)), lastDate = last, dailySteps = days, stepsAccess = true) to joined
}

/** Everything a restore of parts touched, on both sides of it. */
class RestoreUndo(private val before: AppData, private val after: AppData) {
    private val touched = listOf<(AppData) -> Any?>({ it.history }, { it.routines }, { it.templateSplits }, { it.nextSplitId }, { it.splitPlace }, { it.customExercises },
        { it.nutrition }, { it.preferences }, { it.scaleWeights }, { it.bodyMeasurements }, { it.progressPhotos }, { it.healthConnect },
        { it.onboarding }, { it.exerciseDefaults }, { it.favorites }, { it.gyms }).filter { it(before) != it(after) }

    /** Only while everything it brought is as it was: Undo never takes something newer with it. */
    fun possible(now: AppData): Boolean = touched.isNotEmpty() && touched.all { it(now) == it(after) }

    internal fun undone(now: AppData): AppData {
        if (!possible(now)) return now
        // What the restore did not touch may have changed since, and stays.
        fun <T> back(of: (AppData) -> T): T = if (of(before) == of(after)) of(now) else of(before)
        return now.copy(
            history = back { it.history }, routines = back { it.routines }, templateSplits = back { it.templateSplits }, nextSplitId = back { it.nextSplitId },
            splitPlace = back { it.splitPlace }, customExercises = back { it.customExercises }, nutrition = back { it.nutrition }, preferences = back { it.preferences },
            scaleWeights = back { it.scaleWeights }, bodyMeasurements = back { it.bodyMeasurements }, progressPhotos = back { it.progressPhotos },
            healthConnect = back { it.healthConnect }, onboarding = back { it.onboarding }, exerciseDefaults = back { it.exerciseDefaults },
            favorites = back { it.favorites }, gyms = back { it.gyms },
        )
    }
}

/** Null when everything chosen was here already. */
fun WorkoutCommands.restoreParts(file: BackupContents, chosen: Set<RestorePart>, catalog: Set<String>): RestoreUndo? = withSnapshot { before ->
    update { it.restoring(file, chosen, catalog).data }
    val after = data.value
    if (after === before) null else RestoreUndo(before, after)
}

fun WorkoutCommands.undoRestore(undo: RestoreUndo) = update { undo.undone(it) }
