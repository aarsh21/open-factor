package org.openfactor.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every picture of the workouts that are hardest to draw: a single rep, more exercises than fit, nothing with a weight, a first ever workout.
 * To look at them, run it with `-e gallery true` and pull `files/share` from the app's external storage.
 */
@RunWith(AndroidJUnit4::class)
class SharePicturesTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val arguments get() = InstrumentationRegistry.getArguments()
    private val dark = AppPalette.CHARCOAL.colors(dark = true)
    /** By day their colour is deeper and has white words on it. */
    private val light = AppPalette.CHARCOAL.colors(dark = false)

    private class Shown(val style: ShareStyle, val workout: PostedWorkout, val shape: ShareShape, val ground: ShareGround)

    private val names = listOf("Overhand Grip Plate-Loaded Machine Row", "Wide Grip Cable Lat Pulldown", "Chest-Supported Dumbbell Row", "Cable Face Pull", "Incline Dumbbell Biceps Curl", "Incline Hammer Curl", "Barbell Romanian Deadlift")
    private val catalog = (names.mapIndexed { at, name -> Exercise("$at", name, "Upper back", "Barbell", properties = mapOf("Metrics" to "Weight, Reps")) } +
        Exercise("pull", "Pull-up", "Lats", "None", properties = mapOf("Metrics" to "Reps")) + Exercise("plank", "Plank", "Abs", "None", properties = mapOf("Metrics" to "Duration")) +
        Exercise("run", "Treadmill Run", "Quads", "Machine", properties = mapOf("Metrics" to "Distance long, Duration"))).associateBy { it.id }
    private val day = LocalDate.of(2026, 12, 25).atTime(17, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun workout(name: String, entries: List<SessionExercise>, daysAgo: Int = 0) =
        Workout(name = name, startedAt = day - daysAgo * 86_400_000L, finishedAt = day - daysAgo * 86_400_000L + 63 * 60_000, exercises = entries)
    private fun lift(id: String, kg: Double?, vararg reps: Int, partials: Int? = null) =
        SessionExercise(exerciseId = id, sets = reps.mapIndexed { at, count -> LoggedSet(weightKg = kg, reps = count, partialReps = partials.takeIf { at == reps.lastIndex }, completed = true) })

    private val pull = workout("Pull day", listOf(lift("0", 27.5, 10, 9, 8, partials = 2), lift("1", 59.0, 12, 11, 9), lift("2", 24.0, 10, 10, 8, partials = 4), lift("3", 22.5, 15, 14, 13),
        lift("4", 12.5, 12, 10, 9, partials = 4), lift("5", 16.0, 10, 9, 8), lift("6", 120.0, 8, 8, 7, partials = 3)))
    private val before = listOf(100.0 to 14, 102.5 to 12, 107.5 to 9, 107.5 to 7, 112.5 to 4, 105.0 to 2).mapIndexed { at, (kg, ago) -> workout("Pull day", listOf(lift("6", kg, 8, 8), lift("1", 59.0, 10 + at)), ago) } +
        listOf(95.0 to 30, 87.5 to 40, 80.0 to 50).map { (kg, ago) -> workout("Pull day", listOf(lift("6", kg, 8, 8)), ago) }
    private val single = workout("Heavy singles", listOf(lift("6", 200.0, 1, 1, 1, 1, 1)))
    private val huge = workout("Full body", List(22) { at -> lift("${at % 7}", 20.0 + at * 4, 12, 10, 8).copy(id = "e$at") }.mapIndexed { at, entry -> if (at < 7) entry else entry.copy(exerciseId = "more$at", exerciseName = names[at % 7] + " " + at) })
    private val bare = workout("Calisthenics and a run", listOf(lift("pull", null, 12, 10, 8), SessionExercise(exerciseId = "plank", sets = List(2) { LoggedSet(durationSeconds = 95.0, completed = true) }),
        SessionExercise(exerciseId = "run", sets = listOf(LoggedSet(distanceMeters = 5000.0, durationSeconds = 1500.0, completed = true)))))
    /** As many sets as a receipt still prints, and an exercise nothing was done in. */
    private val long = workout("Ten by four", List(9) { at -> lift("long$at", 102.5 + at, 12, 11, 10, 9, partials = 3).copy(exerciseName = names[at % 7]) } + lift("6", 60.0, 0, 0))
    private val timed = workout("Planks", listOf(SessionExercise(exerciseId = "plank", sets = listOf(LoggedSet(durationSeconds = 95.0, completed = true)))))

    private var shown by mutableStateOf<Shown?>(null)
    private lateinit var layer: GraphicsLayer

    private fun picture(style: ShareStyle, workout: PostedWorkout, shape: ShareShape, ground: ShareGround): Bitmap {
        shown = Shown(style, workout, shape, ground)
        compose.waitForIdle()
        return runBlocking { layer.toImageBitmap() }.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
    }

    @Test fun everyPictureOfEveryWorkoutIsDrawn() {
        MuscleDrawings.loadShapes(context)
        val gallery = arguments.getString("gallery") == "true"
        val only = arguments.getString("styles")?.split(',')
        val folder = File(context.getExternalFilesDir(null), "share").apply { deleteRecursively(); mkdirs() }
        compose.setContent {
            layer = rememberGraphicsLayer()
            CompositionLocalProvider(LocalDensity provides Density(ShareDensity, 1f), LocalPalette provides dark) {
                shown?.let { now ->
                    key(now) {
                        Box(Modifier.requiredSize(ShareWidth, now.shape.height).drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }) {
                            SharePictureOf(now.style, now.workout, mapOf("Upper back" to 9.0, "Lats" to 7.0, "Rear delts" to 5.0, "Glutes" to 3.0, "Hamstrings" to 3.0, "Forearms" to 2.0), now.shape, now.ground) { 1f }
                        }
                    }
                }
            }
        }
        val photo = (arguments.getString("photo")?.let { BitmapFactory.decodeFile(it) } ?: Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.rgb(120, 90, 80)) }).asImageBitmap()
        fun flat(plane: SharePlane) = plane.ground(dark)
        fun over(plane: SharePlane) = flat(SharePlane.NIGHT).let { ShareGround(it.colour, Color.White, Color.White, it.palette, photo, around = flat(plane)) }
        val workouts = mapOf("pull" to pull.posted(catalog, before + pull, false), "single" to single.posted(catalog, emptyList(), true), "huge" to huge.posted(catalog, emptyList(), false),
            "bare" to bare.posted(catalog, listOf(bare, pull.copy(id = "o", startedAt = pull.startedAt - 86_400_000)), false), "timed" to timed.posted(catalog, emptyList(), false), "long" to long.posted(catalog, emptyList(), false))
        for ((name, workout) in workouts) for ((at, style) in workout.styles(mapOf("Lats" to 1.0), MuscleDrawings.included(context)).withIndex()) {
            if (only != null && style.name !in only) continue
            for (shape in ShareShape.entries) {
                val plane = SharePlane.entries[(at + shape.ordinal + workouts.keys.indexOf(name)) % SharePlane.entries.size]
                val grounds = mapOf(plane.name to flat(plane), "LIGHT" to SharePlane.OWN.ground(light), "PHOTO" to over(plane)) + if (gallery && name == "pull") SharePlane.entries.associate { it.name to flat(it) } else emptyMap()
                for ((on, ground) in grounds) {
                    // The body is read from a file, so it is not there in the first frame.
                    if (style == ShareStyle.MUSCLES) { picture(style, workout, shape, ground); Thread.sleep(150) }
                    val drawn = picture(style, workout, shape, ground)
                    val case = "$name ${style.name} ${shape.name} $on"
                    assertEquals(case, 1080 to (shape.height.value * ShareDensity).toInt(), drawn.width to drawn.height)
                    val colours = (0 until drawn.height step 9).flatMapTo(HashSet()) { y -> (0 until drawn.width step 27).map { drawn.getPixel(it, y) } }
                    assertTrue("$case is empty", colours.size > 1)
                    if (gallery) File(folder, case.replace(' ', '-').lowercase() + ".jpg").outputStream().use { drawn.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                }
            }
        }
    }
}
