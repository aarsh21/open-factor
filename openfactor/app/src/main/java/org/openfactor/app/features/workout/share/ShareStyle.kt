package org.openfactor.app

import androidx.compose.runtime.Composable

/** Every picture a workout can be sent as. */
internal enum class ShareStyle(val label: String, /** A photo fills only a part of it, so the colour around it is theirs to choose as well. */ val around: Boolean = false) {
    BEST("Best lift"), PLATES("Plates"), GLASS("Glass"), BOLD("Bold"), FLOWERS("Flowers"), VINYL("Vinyl", around = true), LAYERS("Layers", around = true), RECEIPT("Receipt"),
    CUTS("Cuts", around = true), CITY("City"), LINE_UP("Line-up"), CLOSE_UP("Close-up"), CALENDAR("Calendar"),
    TOTAL("Total"), EXERCISES("Exercises"), MUSCLES("Muscles"), MONTH("Month")
}

/** Only what this workout can be: no lift, no best one; two exercises are no line-up; one day is not a month yet. */
internal fun PostedWorkout.styles(muscles: Map<String, Double>, bodies: Boolean): List<ShareStyle> = ShareStyle.entries.filter { style ->
    when (style) {
        ShareStyle.BEST, ShareStyle.LAYERS -> best != null
        // Every petal is a rep.
        ShareStyle.FLOWERS -> reps > 0
        ShareStyle.RECEIPT, ShareStyle.EXERCISES -> exercises.isNotEmpty()
        ShareStyle.VINYL, ShareStyle.CITY -> exercises.any { it.sets.isNotEmpty() }
        ShareStyle.TOTAL -> true
        ShareStyle.PLATES, ShareStyle.CUTS -> exercises.any { it.heaviestKg != null }
        // One pane is a window, not ribbed glass.
        ShareStyle.GLASS -> exercises.sumOf { it.sets.size } >= FLUTES
        // Where all of them are as bold, boldness says nothing.
        ShareStyle.BOLD -> exercises.map { it.heaviestKg }.let { all -> all.toSet().size > 1 || all.singleOrNull() != null }
        ShareStyle.LINE_UP -> exercises.size >= LINE_UP
        ShareStyle.MUSCLES, ShareStyle.CLOSE_UP -> bodies && muscles.isNotEmpty()
        ShareStyle.MONTH, ShareStyle.CALENDAR -> month.workouts > 1
    }
}

@Composable
internal fun SharePictureOf(style: ShareStyle, workout: PostedWorkout, muscles: Map<String, Double>, shape: ShareShape, ground: ShareGround, built: () -> Float) {
    when (style) {
        ShareStyle.BEST -> workout.best?.let { BestLiftCard(workout.name, it, shape, ground, built) }
        ShareStyle.FLOWERS -> FlowersCard(workout, shape, ground, built)
        ShareStyle.VINYL -> VinylCard(workout, shape, ground, built)
        ShareStyle.TOTAL -> TotalCard(workout, shape, ground, built)
        ShareStyle.LINE_UP -> LineUpCard(workout, shape, ground)
        ShareStyle.RECEIPT -> ReceiptCard(workout, shape, ground, built)
        ShareStyle.MUSCLES -> MusclesCard(workout.name, muscles, shape, ground)
        ShareStyle.MONTH -> MonthCard(workout.month, shape, ground, built)
        ShareStyle.PLATES -> PlatesCard(workout, shape, ground, built)
        ShareStyle.GLASS -> GlassCard(workout, shape, ground, built)
        ShareStyle.BOLD -> BoldCard(workout, shape, ground)
        ShareStyle.CUTS -> CutsCard(workout, shape, ground, built)
        ShareStyle.LAYERS -> workout.best?.let { LayersCard(workout.name, it, shape, ground, built) }
        ShareStyle.CITY -> CityCard(workout, shape, ground, built)
        ShareStyle.EXERCISES -> ExercisesCard(workout, shape, ground)
        ShareStyle.CLOSE_UP -> CloseUpCard(workout.name, muscles, shape, ground)
        ShareStyle.CALENDAR -> CalendarCard(workout.month, shape, ground, built)
    }
}

/** What a picture says, for whoever hears it instead. */
internal fun PostedWorkout.spoken(style: ShareStyle, muscles: Set<String>) = name + when (style) {
    ShareStyle.BEST, ShareStyle.LAYERS -> best?.run { ", $exercise ${headline.figure} ${headline.words}" + (if (record) ", personal record" else "") + if (steps.size > 1) ", up from ${steps.last()}" else "" }.orEmpty()
    ShareStyle.FLOWERS -> ", $reps ${if (reps == 1) "rep" else "reps"}"
    ShareStyle.VINYL -> when (records) { 0 -> ", ${total.figure} ${total.words}"; 1 -> ", personal record"; else -> ", $records personal records" }
    ShareStyle.TOTAL, ShareStyle.CITY, ShareStyle.PLATES, ShareStyle.GLASS, ShareStyle.CUTS -> ", ${total.figure} ${total.words}"
    ShareStyle.LINE_UP -> exercises.joinToString("") { ", ${it.name}" }
    ShareStyle.BOLD -> exercises.joinToString("") { ", ${it.name}" + it.heaviest?.let { most -> " $most" }.orEmpty() }
    ShareStyle.RECEIPT, ShareStyle.EXERCISES -> exercises.joinToString("") { ", ${it.name} ${it.best}" } + ", total ${total.figure} ${total.words}"
    ShareStyle.MONTH, ShareStyle.CALENDAR -> ", ${month.workouts} workouts this month"
    ShareStyle.MUSCLES, ShareStyle.CLOSE_UP -> muscles.joinToString("") { ", $it" }
}
