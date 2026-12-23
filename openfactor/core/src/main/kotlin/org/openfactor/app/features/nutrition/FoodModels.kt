package org.openfactor.app

import java.time.LocalDate
import java.time.LocalTime

/** The Indian day in the order it is eaten: evening chai and snacks come before a late dinner. */
enum class Meal(val label: String) {
    BREAKFAST("Breakfast"), LUNCH("Lunch"), SNACKS("Snacks"), DINNER("Dinner");

    companion object {
        /** The meal someone is most likely logging right now; always one tap to change. */
        fun at(time: LocalTime): Meal = when (time.hour) {
            in 4..10 -> BREAKFAST
            in 11..15 -> LUNCH
            in 16..18 -> SNACKS
            in 19..23 -> DINNER
            else -> SNACKS
        }
    }
}

/** Where a food's numbers come from, in the words shown next to it. */
enum class FoodKind(val label: String, val estimate: Boolean) {
    TABLE("Food composition table", false),
    ANALYSED("Laboratory analysis of the dish", false),
    STAND_IN("Estimate from the closest food", true),
    LABELS("Median of Indian pack labels", false),
    PUBLISHED_RECIPE("Published recipe calculation", true),
    RECIPE("Estimate from a typical recipe", true),
    MAKER("Maker’s label", false),
    PACKAGED("Pack label, from Open Food Facts", false),
    CUSTOM("Your food", false),
    MY_RECIPE("Your recipe", true),
    QUICK("Quick add", false),
    /** Numbers a language model gave for a food the app does not have. Never part of the bundled foods. */
    AI("AI estimate", true),
}

/** [label] names one of the measure ("katori"); [grams] is what one weighs. */
data class FoodMeasure(val label: String, val grams: Double) {
    init {
        require(label.isNotBlank() && label.length <= 80) { "Name the measure" }
        require(grams.isFinite() && grams > 0 && grams <= MAX_FOOD_GRAMS) { "A measure must weigh between 0 and 10,000 g" }
    }
}

/** Visible cooking fat. Values are the bundled oil, ghee and butter records, per gram; 1 tsp is 5 ml. */
enum class CookingFat(val label: String, val teaspoonGrams: Double, val kcal: Double, val fat: Double, val saturated: Double) {
    OIL("oil", 4.5, 8.84, 1.0, .157), GHEE("ghee", 4.5, 8.78, .976, .584), BUTTER("butter", 4.7, 7.24, .8, .51);

    fun nutrients(grams: Double): List<Double> = listOf(kcal * grams, 0.0, 0.0, fat * grams, 0.0, 0.0, saturated * grams, 0.0, 0.0, 0.0)
}

data class RecipeItem(val foodId: String?, val name: String, val per100g: Nutrients, val grams: Double) {
    init { require(name.isNotBlank() && grams.isFinite() && grams > 0 && grams <= MAX_FOOD_GRAMS) { "Check the ingredient amounts" } }
}

/** [cookedGrams] is the weight of the finished dish: water boiled off or taken up changes every number per 100 g. */
data class FoodRecipe(val items: List<RecipeItem>, val cookedGrams: Double) {
    init {
        require(items.isNotEmpty()) { "Add at least one ingredient" }
        require(cookedGrams.isFinite() && cookedGrams > 0 && cookedGrams <= 100_000) { "Enter the cooked weight" }
    }

    fun per100g(): Nutrients = requireNotNull(per100gOrNull()) { "Check the recipe yield" }

    fun per100gOrNull(): Nutrients? = Nutrients.checked(Nutrient.entries.map { nutrient ->
        if (items.any { it.per100g[nutrient] == null }) null
        else items.sumOf { it.per100g[nutrient]!! * it.grams } / cookedGrams
    })
}

data class Food(
    val id: String,
    val name: String,
    val per100g: Nutrients,
    val measures: List<FoodMeasure> = emptyList(),
    val kind: FoodKind = FoodKind.CUSTOM,
    val hindi: String = "",
    val aliases: String = "",
    val category: String = "",
    val region: String = "",
    val state: String = "",
    /** Identifier in the original source, for example "usda:169757" or a barcode. */
    val cite: String = "",
    val source: String = "",
    val note: String = "",
    /** Packs of drinks are labelled per 100 ml, so their amounts are millilitres. */
    val byVolume: Boolean = false,
    val brand: String = "",
    /** Digits printed under the bars; scanning them finds this food. */
    val barcode: String = "",
    val addedFatPer100g: Double = 0.0,
    val addedFat: CookingFat? = null,
    val recipe: FoodRecipe? = null,
    val prominence: Int = 0,
    val updatedAt: Long = 0,
) {
    init {
        require(id.isNotBlank()) { "Missing food ID" }
        require(name.isNotBlank()) { "Name the food" }
        require(name.length <= MAX_FOOD_NAME) { "Keep the name under $MAX_FOOD_NAME characters" }
        require(barcode.isEmpty() || Barcode.digits(barcode) == barcode) { "Check the barcode" }
    }

    val unit: String get() = if (byVolume) "ml" else "g"
    val mine: Boolean get() = kind == FoodKind.CUSTOM || kind == FoodKind.MY_RECIPE
    val defaultMeasure: FoodMeasure get() = measures.firstOrNull { per100g.scaledOrNull(it.grams / 100) != null } ?: FoodMeasure("100 $unit", 100.0)

    fun serving(measure: FoodMeasure = defaultMeasure, count: Double = 1.0, extraFatGrams: Double = 0.0) = FoodServing(
        foodId = id, name = name, kind = kind, cite = cite, per100g = per100g, grams = measure.grams * count, measure = measure,
        byVolume = byVolume, extraFat = extraFatGrams, fat = addedFat.takeIf { extraFatGrams != 0.0 },
    )
}

/**
 * What was eaten, frozen: a newer bundled catalog never rewrites it. Editing the food corrects only today and the
 * day it was edited from ([saveFoodEdit]), never the days before.
 * A quick add has no [foodId] and no [measure]; its [per100g] is the total and [grams] is 100.
 */
data class FoodServing(
    val foodId: String?,
    val name: String,
    val kind: FoodKind,
    val cite: String,
    val per100g: Nutrients,
    val grams: Double,
    val measure: FoodMeasure?,
    val byVolume: Boolean = false,
    /** Oil, ghee or butter more (or less) than the recipe has, in grams for this serving. */
    val extraFat: Double = 0.0,
    val fat: CookingFat? = null,
) {
    init {
        require(name.isNotBlank() && name.length <= MAX_FOOD_NAME) { "Name the food" }
        require(foodId == null || foodId.isNotBlank()) { "Missing food ID" }
        require(grams.isFinite() && grams > 0 && grams <= MAX_FOOD_GRAMS) { "Enter an amount up to 10,000" }
        require(extraFat.isFinite() && extraFat in -500.0..500.0 && (extraFat == 0.0) == (fat == null)) { "Check the oil or ghee" }
    }

    val nutrients: Nutrients = (per100g * (grams / 100)).let { base ->
        // Old quick entries filled unasked macros with zero. New entries use null for
        // carbs and fat, so a measured zero for protein survives display and sharing.
        if (kind == FoodKind.QUICK && base[Nutrient.CARBS] == 0.0 && base[Nutrient.FAT] == 0.0) {
            Nutrients(base.values.mapIndexed { index, value -> value.takeUnless { index in 1..3 && it == 0.0 } })
        } else if (fat == null) base else {
            val change = fat.nutrients(extraFat)
            Nutrients(base.values.mapIndexed { index, value -> value?.plus(change[index])?.coerceAtLeast(0.0) })
        }
    }
    val isQuickAdd: Boolean get() = kind == FoodKind.QUICK
    val unit: String get() = if (byVolume) "ml" else "g"
    /** How many of [measure]; a quick add counts as one. */
    val count: Double get() = measure?.let { grams / it.grams } ?: 1.0
    /** The same food logged again, whatever the amount. */
    val key: String get() = foodId ?: "quick:${name.lowercase()}:${per100g.kcal}"

    companion object {
        fun quick(name: String, totals: Nutrients) = FoodServing(
            null, name.trim().ifEmpty { "Quick add" }, FoodKind.QUICK, "", totals, 100.0, null)
    }
}

data class FoodEntry(
    val id: String = newId(),
    val date: LocalDate,
    val meal: Meal,
    val serving: FoodServing,
    val loggedAt: Long,
    val updatedAt: Long = loggedAt,
) {
    init { require(id.isNotBlank()) { "Missing food entry ID" } }
}

/** Several foods logged together, such as a usual tiffin. */
data class SavedMeal(val id: String = newId(), val name: String, val items: List<FoodServing>, val updatedAt: Long) {
    init {
        require(id.isNotBlank()) { "Missing meal ID" }
        require(name.isNotBlank() && name.length <= MAX_FOOD_NAME) { "Name the meal" }
        require(items.isNotEmpty() && items.size <= MAX_SAVED_MEAL_ITEMS) { "A saved meal needs at least one food" }
    }
}

/** For a day, and each on its own: null is no goal, never zero. [plan] is there when the calories were worked out from someone's answers rather than typed. */
data class NutritionGoals(val kcal: Int? = null, val protein: Int? = null, val plan: BodyPlan? = null, val carbs: Int? = null, val fat: Int? = null) {
    init {
        require(kcal == null || kcal in MIN_GOAL_KCAL..MAX_GOAL_KCAL) { "Choose between 1,200 and 8,000 kcal" }
        require(protein == null || protein in PROTEIN) { "Choose between 10 and 500 g of protein" }
        require(carbs == null || carbs in CARBS) { "Choose between 5 and 1,000 g of carbs" }
        require(fat == null || fat in FAT) { "Choose between 5 and 500 g of fat" }
    }

    /** What is aimed for of [nutrient], when anything is. */
    operator fun get(nutrient: Nutrient): Int? = when (nutrient) { Nutrient.KCAL -> kcal; Nutrient.PROTEIN -> protein; Nutrient.CARBS -> carbs; Nutrient.FAT -> fat; else -> null }

    companion object {
        /** Lower targets belong with a doctor or dietitian, not an app. */
        const val MIN_GOAL_KCAL = 1200
        const val MAX_GOAL_KCAL = 8000
        val PROTEIN = 10..500
        val CARBS = 5..1000
        val FAT = 5..500
    }
}

data class NutritionLog(
    /** Ordered by date, then the order they were logged. */
    val entries: List<FoodEntry> = emptyList(),
    val foods: List<Food> = emptyList(),
    val meals: List<SavedMeal> = emptyList(),
    val goals: NutritionGoals = NutritionGoals(),
)

const val MAX_FOOD_GRAMS = 10_000.0
const val MAX_FOOD_NAME = 120
const val MAX_SAVED_MEAL_ITEMS = 60
