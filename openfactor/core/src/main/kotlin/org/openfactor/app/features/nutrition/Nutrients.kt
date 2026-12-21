package org.openfactor.app

/** Order is storage order: entries keep positional arrays, so only ever append here. */
enum class Nutrient(val label: String, val unit: String) {
    KCAL("Calories", "kcal"), PROTEIN("Protein", "g"), CARBS("Carbs", "g"), FAT("Fat", "g"),
    FIBRE("Fibre", "g"), SUGARS("Sugars", "g"), SATURATED_FAT("Saturated fat", "g"),
    SODIUM("Sodium", "mg"), CALCIUM("Calcium", "mg"), IRON("Iron", "mg");

    /** Every food must have these four; the rest may be unknown. Only a quick add may leave out all but calories. */
    val required: Boolean get() = ordinal < 4
}

/** An unknown amount stays null: a label that leaves out fibre is not a food without fibre. */
data class Nutrients(val values: List<Double?>) {
    init {
        require(values.size == Nutrient.entries.size) { "Invalid nutrition values" }
        require(values[0] != null) { "Enter the calories" }
        require(values.all { it == null || it.isFinite() && it in 0.0..MAX_NUTRIENT }) { "Enter valid nutrition values" }
    }

    operator fun get(nutrient: Nutrient): Double? = values[nutrient.ordinal]
    val kcal: Double get() = values[0]!!
    /** The known part, for arithmetic; use [get] to show an amount, where null reads as "not stated". */
    val protein: Double get() = values[1] ?: 0.0
    val carbs: Double get() = values[2] ?: 0.0
    val fat: Double get() = values[3] ?: 0.0

    operator fun times(factor: Double) = Nutrients(values.map { it?.times(factor) })

    /** Unknown plus known is unknown. Totals that should still show the known part use [NutrientTotals]. */
    operator fun plus(other: Nutrients) = Nutrients(values.zip(other.values) { a, b -> if (a == null || b == null) null else a + b })

    companion object {
        fun of(kcal: Double, protein: Double, carbs: Double, fat: Double, vararg details: Double?) =
            Nutrients(listOf(kcal, protein, carbs, fat) + List(Nutrient.entries.size - 4) { details.getOrNull(it) })

        val Zero = Nutrients(List(Nutrient.entries.size) { 0.0 })
        private const val MAX_NUTRIENT = 1_000_000.0
    }
}

/** What is known of a day or a meal, and how many of its foods did not say. */
class NutrientTotals(servings: List<FoodServing>) {
    private val amounts = servings.map { it.nutrients }
    val count: Int = amounts.size
    private val known = DoubleArray(Nutrient.entries.size)
    private val missing = IntArray(Nutrient.entries.size)

    init {
        for (amount in amounts) amount.values.forEachIndexed { index, value ->
            if (value == null) missing[index]++ else known[index] += value
        }
    }

    operator fun get(nutrient: Nutrient): Double = known[nutrient.ordinal]
    fun unknownIn(nutrient: Nutrient): Int = missing[nutrient.ordinal]
    val kcal: Double get() = known[0]
    val protein: Double get() = known[1]
}

/** 4/4/9 with fibre between 0 and 4 kcal per gram: a typed label that lands far outside has a slip in it. */
fun Nutrients.energyLooksWrong(): Boolean {
    val fibre = this[Nutrient.FIBRE] ?: 0.0
    val low = 4 * protein + 9 * fat + 4 * (carbs - fibre).coerceAtLeast(0.0)
    val high = 4 * protein + 9 * fat + 4 * carbs
    val slack = maxOf(15.0, .12 * high)
    return kcal < low - slack || kcal > high + slack
}

/** Whole numbers from 10 up: a tenth of a gram there is noise the source data does not support. */
fun Double.foodNumber(decimals: Int = if (this < 9.95) 1 else 0): String {
    val shown = String.format(java.util.Locale.US, "%.${decimals}f", this)
    return if ('.' in shown) shown.trimEnd('0').trimEnd('.') else shown
}
