package org.openfactor.app

import kotlin.math.roundToLong

/** Common gym plate sets, heaviest first, in the unit the lifter enters. */
val KILOGRAM_PLATES = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)
val POUND_PLATES = listOf(45.0, 35.0, 25.0, 10.0, 5.0, 2.5)
val KILOGRAM_BARS = listOf(20.0, 15.0, 10.0)
val POUND_BARS = listOf(45.0, 35.0, 25.0, 15.0)

/**
 * Plates to load on each side of a bar. [loaded] is the total the bar actually carries (bar
 * included), which is below [target] when the plate set cannot make it exactly.
 */
data class PlateLoad(val target: Double, val bar: Double, val perSide: List<Double>, val loaded: Double) {
    val exact get() = kotlin.math.abs(loaded - target) < 1e-6
    val belowBar get() = target < bar - 1e-6
}

private const val PLATE_SCALE = 1000.0

/**
 * Fills each side from the heaviest plate down without exceeding [target]. Values share one unit;
 * arithmetic runs in thousandths so 1.25 kg or 2.5 lb plates never accumulate float error.
 * Unlimited plates of each size are assumed.
 */
fun plateLoad(target: Double, bar: Double, plates: List<Double>): PlateLoad {
    require(target.isFinite() && bar.isFinite() && bar >= 0.0) { "Invalid bar or target" }
    require(plates.all { it.isFinite() && it > 0.0 }) { "Invalid plate" }
    val barUnits = (bar * PLATE_SCALE).roundToLong()
    val targetUnits = (target * PLATE_SCALE).roundToLong()
    if (targetUnits <= barUnits) return PlateLoad(target, bar, emptyList(), bar)
    var remaining = (targetUnits - barUnits) / 2
    val perSide = buildList {
        for (plate in plates.sortedDescending()) {
            val units = (plate * PLATE_SCALE).roundToLong()
            while (remaining >= units) {
                add(plate)
                remaining -= units
            }
        }
    }
    return PlateLoad(target, bar, perSide, bar + 2 * perSide.sum())
}

/** Whether a plate calculator is meaningful: the exercise is loaded on a standard or specialty bar. */
fun Exercise.usesLoadedBar(): Boolean =
    (equipmentOptions + equipment).any { BAR_EQUIPMENT.matches(it.trim()) }

/*
 * An allow-list of catalog equipment names, matched whole. Fixed-weight bars, T-bar rows, tib and
 * wrist bars and the cable "Smith machine functional trainer" have no standard bar to load.
 */
private val BAR_EQUIPMENT = Regex(
    "barbell\\b.*" +
        "|(ez|axle|buffalo|cambered bench press|cambered squat|marrs|open trap|safety squat|swiss|trap) bar( and weight plates)?" +
        "|smith machine( and weight plates)?",
    RegexOption.IGNORE_CASE,
)
