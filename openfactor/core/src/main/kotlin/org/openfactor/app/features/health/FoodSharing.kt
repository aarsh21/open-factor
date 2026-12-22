package org.openfactor.app

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId

object SharedFood : Shareable<NutritionLog, FoodEntry> {
    /** Food planned for a later day has not been eaten yet. */
    override fun ready(log: NutritionLog, now: Instant, zone: ZoneId): List<FoodEntry> {
        val today = now.atZone(zone).toLocalDate()
        return log.entries.filterNot { it.date.isAfter(today) }
    }
    override fun id(item: FoodEntry) = item.id
    override fun date(item: FoodEntry, zone: ZoneId) = item.date
    override fun said(item: FoodEntry) = listOf(item.date, item.meal, item.loggedAt, item.serving.name) + Nutrient.entries.map(item.serving::known)
    override fun recordId(id: String) = "open-factor:food:$id"
}

/** When it was logged, if that was the same day; a day filled in later gets the meal's usual hour. */
fun FoodEntry.eatenAt(now: Instant, zone: ZoneId): Instant {
    val logged = Instant.ofEpochMilli(loggedAt)
    val day = if (logged.atZone(zone).toLocalDate() == date) logged else date.atTime(meal.usualHour).atZone(zone).toInstant()
    // A record needs a minute that is over and lies inside its own day.
    val latest = minOf(now, date.plusDays(1).atStartOfDay(zone).toInstant()).minusSeconds(60)
    return maxOf(minOf(day, latest), date.atStartOfDay(zone).toInstant())
}

private val Meal.usualHour: LocalTime get() = when (this) {
    Meal.BREAKFAST -> LocalTime.of(9, 0)
    Meal.LUNCH -> LocalTime.of(13, 0)
    Meal.SNACKS -> LocalTime.of(17, 0)
    Meal.DINNER -> LocalTime.of(20, 0)
}

/** Null when nobody said: a quick add of 300 kcal knows nothing about its protein. */
fun FoodServing.known(nutrient: Nutrient): Double? =
    nutrients[nutrient]?.takeUnless { isQuickAdd && nutrient != Nutrient.KCAL && it == 0.0 }
