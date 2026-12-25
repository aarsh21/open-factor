package org.openfactor.app

import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

/** What is looked up in years of workouts takes shortcuts. Each has to say exactly what a plain look at every workout says. */
class LongHistoryTest {
    private val today = LocalDate.of(2026, 3, 29) // Clocks change on this day in Europe.
    private val random = Random(11)

    private fun set(id: String) = LoggedSet(id, weightKg = random.nextInt(8, 12) * 10.0, reps = random.nextInt(3, 6), completed = random.nextInt(4) > 0, warmup = random.nextInt(4) == 0)

    private fun exercise(id: String): SessionExercise {
        val plain = List(random.nextInt(4)) { set("$id-$it") }
        val sides = listOf(set("$id-l").copy(side = SetSide.LEFT, warmup = false), set("$id-r").copy(side = SetSide.RIGHT, warmup = false, pairId = "$id-l"))
        val extra = listOf(set("$id-m").copy(kind = SetKind.MYO, warmup = false), set("$id-n").copy(kind = SetKind.MYO, warmup = false, segmentOf = "$id-m"))
        return SessionExercise(id = id, exerciseId = "exercise-${random.nextInt(6)}", sets = plain + (if (random.nextInt(3) == 0) sides else emptyList()) + if (random.nextInt(3) == 0) extra else emptyList())
    }

    /** Unordered, some identities twice, and many starts within hours of midnight. */
    private fun data(): AppData {
        val history = List(300) { index ->
            val start = today.minusDays(random.nextLong(-3, 80)).toEpochDay() * 86_400_000L + random.nextLong(-20 * 3_600_000L, 40 * 3_600_000L)
            Workout(id = "w${if (random.nextInt(8) == 0) random.nextInt(300) else index}", name = "W", startedAt = start, finishedAt = start + 1, routineId = listOf(null, "a", "b", "gone").random(random),
                programId = listOf(null, "p").random(random), exercises = List(random.nextInt(4)) { exercise("e$index-$it") })
        }
        return AppData(active = history.random(random).copy(finishedAt = null), history = history, routines = listOf(Routine("a", "A", emptyList()), Routine("b", "B", emptyList()), Routine("c", "C", emptyList())))
    }

    private fun inZones(test: () -> Unit) {
        val usual = TimeZone.getDefault()
        try { for (zone in listOf("UTC", "Pacific/Kiritimati", "Etc/GMT+12", "Asia/Kolkata", "Europe/Berlin")) { TimeZone.setDefault(TimeZone.getTimeZone(zone)); assertEquals(ZoneId.of(zone).rules, ZoneId.systemDefault().rules); test() } }
        finally { TimeZone.setDefault(usual) }
    }

    @Test fun theDaysOfAPeriodAreThePlainOnes() = inZones {
        repeat(20) {
            val data = data()
            for (days in listOf(today.minusDays(6)..today, today..today, today.minusDays(40)..today.minusDays(12), today.plusDays(900)..today.plusDays(901)))
                assertEquals(data.trainingWorkouts().filter { it.localDate() in days }, data.trainingWorkouts(days))
            val plain = data.history.distinctBy { it.id }.filter { !it.localDate().isAfter(today) }.flatMap { it.exercises }.groupBy { it.exerciseId }
                .mapValues { (_, all) -> all.sumOf { exercise -> exercise.logicalSets().count { !it.root.warmup && it.completed(any = true) } } }
            assertEquals(plain, recordedExerciseSets(data.history, today))
        }
    }

    private fun LogicalSet.completed(any: Boolean) = if (any) logs.any { it.completed } else completed

    @Test fun setsWithSidesAndExtrasCountOnce() {
        repeat(300) {
            val exercise = exercise("e")
            assertEquals(exercise.logicalSets().count { !it.root.warmup && it.completed(any = true) }, exercise.completedWorkingSets())
            val workout = Workout(name = "W", exercises = listOf(exercise, exercise("f")))
            assertEquals(workout.exercises.sumOf { all -> all.logicalSets().count { it.completed(any = true) } }, workout.completedSets())
        }
    }

    @Test fun theLastOfEachTemplateIsTheLatestWithACompletedSet() = repeat(60) {
        val data = data()
        val latest = data.history.filter { it.routineId in setOf("a", "b", "c") && it.completedSets() > 0 }.groupBy { it.routineId }.mapValues { (_, saved) -> saved.maxBy { it.startedAt } }
        val previous = latest.values.maxByOrNull { it.startedAt }?.routineId
        val next = data.routines[(data.routines.indexOfFirst { it.id == previous } + 1) % 3]
        assertEquals(UpNext(next, latest[next.id]), data.upNext())
    }

    @Test fun recordsAndLastTimeAreThePlainOnes() = repeat(40) {
        val data = data()
        for (id in List(7) { "exercise-$it" }) {
            val sets = data.history.flatMap { workout -> workout.exercises.filter { it.exerciseId == id }.flatMap { it.sets }.filter { it.countsForStrength() }.map { workout to it } }
            val records = exerciseRecords(data.history, id)
            fun best(record: RecordValue?, value: (LoggedSet) -> Double?) {
                val top = sets.mapNotNull { (workout, set) -> value(set)?.let { it to workout.startedAt } }.sortedWith(compareByDescending<Pair<Double, Long>> { it.first }.thenBy { it.second }).firstOrNull()
                assertEquals(top?.first ?: -1.0, record?.valueKg ?: -1.0, 1e-9)
                assertEquals(top?.second, record?.startedAt)
            }
            best(records.heaviestWeight) { it.weightKg }
            best(records.bestSetVolume) { it.weightKg!! * it.reps!! }
            best(records.estimatedOneRepMax) { estimatedOneRepMaxKg(it.weightKg, it.reps) }
            val last = data.history.filter { workout -> workout.exercises.any { entry -> entry.exerciseId == id && entry.sets.any { it.completed && it.segmentOf == null } } }.maxByOrNull { it.startedAt }
            assertEquals(last?.exercises.orEmpty().filter { it.exerciseId == id }.map { entry -> entry.sets.filter { it.completed && it.segmentOf == null } }.filter { it.isNotEmpty() }, previousEntries(data.history, id))
        }
    }
}

class TitleTest {
    @Test fun aTitleIsWhatTheRuleSays() {
        val rule = Regex("(^|[\\s(\\-/])([\\p{L}])")
        val names = DataCodec.catalog(java.io.File("../app/src/main/assets/catalog.json").readBytes()).map { it.name } +
            listOf("", "a", "push-up (wide)/narrow", " x  y", "élévation latérale", "3/4 sit-up", "over\u00a0head press", "tab\tbed", "a-b-c d")
        for (name in names) assertEquals(name.replace(rule) { it.groupValues[1] + it.groupValues[2].uppercase() }, Exercise("id", name, "Chest", "Barbell").title)
    }
}
