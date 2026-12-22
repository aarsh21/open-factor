package org.openfactor.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Fills an emulator with ten weeks of training and three weeks of food, for screenshots and films. It
 * replaces whatever the app holds, so it only runs when asked: `-e demo true`,
 * optionally with `-e palette EMBER -e theme LIGHT`.
 */
@RunWith(AndroidJUnit4::class)
class DemoDataSeed {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val today = LocalDate.now()

    private fun LocalDate.at(hour: Int, minute: Int = 0) =
        atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun argument(name: String, default: String) = InstrumentationRegistry.getArguments().getString(name) ?: default

    @Test fun seed() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("demo") == "true")
        WorkoutStore(context).save(data())
    }

    private val exercises by lazy { context.assets.open("catalog.json").bufferedReader().use { DataCodec.catalog(it.readText()) } }
    private fun exercise(name: String) = exercises.first { it.name.equals(name, ignoreCase = true) }.id

    private class Lift(val id: String, val sets: Int, val reps: Int, val kg: Double)

    private fun plan() = listOf(
        "Push" to listOf(Lift(exercise("Barbell bench press"), 4, 8, 60.0), Lift(exercise("Cable shoulder press"), 3, 10, 18.0),
            Lift(exercise("Dual cable lateral raise"), 3, 14, 8.0), Lift(exercise("Cable rope triceps pushdown"), 3, 12, 22.5)),
        "Pull" to listOf(Lift(exercise("Bent-over barbell row"), 4, 8, 55.0), Lift(exercise("Wide grip cable lat pulldown"), 3, 10, 50.0),
            Lift(exercise("Cable face pull"), 3, 15, 15.0), Lift(exercise("Dumbbell preacher curl"), 3, 12, 12.0)),
        "Legs" to listOf(Lift(exercise("Barbell back squat"), 4, 6, 80.0), Lift(exercise("Barbell Romanian deadlift"), 3, 8, 70.0),
            Lift(exercise("45° leg press"), 3, 12, 120.0), Lift(exercise("Standing machine calf raise"), 4, 15, 40.0)),
    )

    private fun data(): AppData {
        val plan = plan()
        val routines = plan.map { (name, lifts) ->
            Routine("demo-$name", name, lifts.map { it.id }, lifts.map { TemplateExercise(it.id, it.sets, it.reps - 2, it.reps + 2) })
        }
        val days = (70 downTo 1).filter { today.minusDays(it.toLong()).dayOfWeek.value in setOf(1, 2, 4, 5) }
        val history = days.mapIndexed { index, back ->
            val (name, lifts) = plan[index % 3]
            val start = today.minusDays(back.toLong()).at(18, 40)
            val gain = index / 3
            Workout(id = "demo-$index", name = name, startedAt = start, finishedAt = start + (52 + index % 9) * 60_000L, routineId = "demo-$name",
                exercises = lifts.map { lift ->
                    SessionExercise(exerciseId = lift.id, sets = List(lift.sets) { set ->
                        LoggedSet(weightKg = lift.kg + gain * if (lift.kg > 40) 1.25 else .5, reps = (lift.reps - set / 2).coerceAtLeast(1), completed = true)
                    })
                })
        }
        val weights = (68 downTo 0 step 2).map { back ->
            ScaleWeightRecord("demo-weight-$back", today.minusDays(back.toLong()), 74.6 - (68 - back) * .038 + listOf(.3, -.2, .1, -.35, .2)[back % 5])
        }
        val steps = (29 downTo 0).map { HealthConnectStepDay(today.minusDays(it.toLong()), 6200L + (it * 1731L) % 5400) }
        return AppData(
            onboarding = OnboardingState(completed = true), routines = routines, history = history, scaleWeights = weights,
            preferences = Preferences(palette = AppPalette.valueOf(argument("palette", "CHARCOAL")), theme = AppTheme.valueOf(argument("theme", "DARK")),
                foodTracking = true, weeklyWorkoutGoal = 4, rateEffortAfterExercise = false, dismissedTutorials = setOf("food")),
            healthConnect = HealthConnectSyncState(lastSyncedAtMillis = today.at(0), firstDate = today.minusDays(29), lastDate = today,
                dailySteps = steps, stepsAccess = true),
            nutrition = food(), progressPhotos = photos(),
        )
    }

    /** Drawn figures, never a person. The front was photographed again last week; the back only once. */
    private fun photos(): List<ProgressPhotoRecord> {
        val store = ProgressPhotoStore(context)
        fun drawn(position: PhotoPosition, back: Int): String {
            val page = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888)
            val hue = listOf(28f, 200f, 150f)[back % 3]
            Canvas(page).run {
                drawColor(Color.HSVToColor(floatArrayOf(hue, .16f, .82f)))
                val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.HSVToColor(floatArrayOf(hue, .45f, .34f)) }
                val wide = if (position == PhotoPosition.SIDE) 105f else 190f
                drawCircle(450f, 290f, 92f, ink)
                drawRoundRect(450 - wide, 410f, 450 + wide, 900f, 90f, 90f, ink)
                if (position != PhotoPosition.SIDE) listOf(-1, 1).forEach { side -> drawRoundRect(450 + side * 255f - 38, 430f, 450 + side * 255f + 38, 860f, 38f, 38f, ink) }
                drawRect(450 - wide * .8f, 850f, 450 + wide * .8f, 1200f, ink)
            }
            val file = File(context.cacheDir, "demo-$position-$back.jpg")
            file.outputStream().use { page.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            return store.attach(Uri.fromFile(file))
        }
        fun day(back: Int, vararg poses: PhotoPosition, note: String = "") = ProgressPhotoRecord("demo-photos-$back", today.minusDays(back.toLong()), poses.associateWith { drawn(it, back) }, note)
        return listOf(day(7, PhotoPosition.FRONT, PhotoPosition.SIDE), day(36, PhotoPosition.FRONT, PhotoPosition.SIDE, PhotoPosition.BACK, note = "Start of the second block"), day(65, PhotoPosition.FRONT))
    }

    private fun food(): NutritionLog {
        val foods = FoodCatalog.parse(context.assets.open("foods/catalog.tsv").bufferedReader().use { it.readText() }).associateBy { it.id }
        fun entry(back: Int, meal: Meal, key: String, count: Double, order: Int) = foods["of:$key"]?.let { food ->
            FoodEntry("demo-$back-$meal-$key", today.minusDays(back.toLong()), meal, food.serving(count = count),
                (today.toEpochDay() - back - 1) * 86_400_000 + order)
        }
        val breakfasts = listOf(listOf("poha" to 1.5, "chai" to 1.0), listOf("thepla" to 3.0, "dahi" to 1.0, "chai" to 1.0), listOf("idli" to 3.0, "sambar" to 1.0, "chai" to 1.0))
        val dinners = listOf(listOf("dal-tadka" to 1.0, "rice_cooked" to 1.0, "roti" to 2.0), listOf("palak-paneer" to 1.0, "roti" to 3.0),
            listOf("rajma" to 1.0, "rice_cooked" to 1.5))
        val entries = (20 downTo 0).flatMap { back ->
            val meals = buildList {
                breakfasts[back % 3].forEach { add(Meal.BREAKFAST to it) }
                listOf("roti-ghee" to 3.0, "aloo-gobi" to 1.0, "dal-tadka" to 1.0, "chaas_plain" to 1.0).forEach { add(Meal.LUNCH to it) }
                if (back > 0) {
                    listOf("banana" to 1.0, "chai" to 1.0).forEach { add(Meal.SNACKS to it) }
                    dinners[back % 3].forEach { add(Meal.DINNER to it) }
                }
            }
            meals.mapIndexedNotNull { order, (meal, item) -> entry(back, meal, item.first, item.second, order) }
        }
        return NutritionLog(entries = entries, goals = NutritionGoals(kcal = 2100, protein = 110))
    }
}
