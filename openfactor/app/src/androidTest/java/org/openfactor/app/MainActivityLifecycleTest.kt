package org.openfactor.app

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on the app's own clock, see [RealScreen]. `-e turns 200` turns the typing test into a soak run. */
@RunWith(AndroidJUnit4::class)
class MainActivityLifecycleTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val screen = RealScreen

    private fun withWorkout(workout: Workout, use: (ActivityScenario<MainActivity>, WorkoutStore) -> Unit) {
        if (Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val store = WorkoutStore(context)
        val before = store.load()
        var activity: ActivityScenario<MainActivity>? = null
        try {
            store.save(AppData(active = workout, onboarding = OnboardingState(completed = true)))
            activity = ActivityScenario.launch(Intent(context, MainActivity::class.java).setAction(WorkoutNotifications.OPEN_WORKOUT))
            use(activity, store)
        } finally {
            activity?.close()
            store.save(before)
        }
    }

    @Test fun notificationOpensWorkoutOnceButRecreationKeepsTheCurrentDestination() {
        val workout = Workout(name = "Notification continuity")
        withWorkout(workout) { activity, store ->
            screen.press("Minimize workout")
            screen.press("Settings")
            screen.await("Profile")
            activity.recreate()
            screen.await("Profile")
            assertFalse(screen.has("Minimize workout"))

            // A genuinely new notification still opens the active session via onNewIntent.
            activity.onActivity {
                it.startActivity(Intent(it, MainActivity::class.java)
                    .setAction(WorkoutNotifications.OPEN_WORKOUT).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
            screen.press("Add exercise")
            screen.await("Add exercises")
            screen.type("bench")
            activity.recreate()
            screen.await("Add exercises")
            assertEquals("bench", screen.typed())
            assertEquals(workout, store.load().active)
        }
    }

    @Test fun textTypedJustBeforeTheScreenIsRebuiltIsStillThere() = withWorkout(Workout(name = "Rotation")) { activity, _ ->
        screen.press("Add exercise")
        val turns = InstrumentationRegistry.getArguments().getString("turns")?.toInt() ?: 5
        repeat(turns) { turn ->
            val words = if (turn % 2 == 0) "bench" else "squat"
            screen.type(words)
            activity.recreate()
            assertEquals("after turn ${turn + 1}", words, screen.typed())
        }
    }
}
