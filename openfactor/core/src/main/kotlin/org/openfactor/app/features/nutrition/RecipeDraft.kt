package org.openfactor.app

/**
 * A recipe being written. Home cooks know what went in and how many it feeds; the cooked weight is optional.
 * Per serving the numbers are right either way, because nothing is lost by dividing the whole pot.
 */
data class RecipeDraft(
    val name: String = "",
    val items: List<RecipeItem> = emptyList(),
    val servings: Double? = null,
    val cookedGrams: Double? = null,
    /** The food this started from, whose katori and cooked weight carry over. */
    val base: Food? = null,
) {
    val rawGrams: Double get() = items.sumOf { it.grams }

    /** Typed, or the base recipe's own yield moved by what was added or taken out, or simply everything that went in. */
    val finishedGrams: Double get() = cookedGrams
        ?: base?.recipe?.let { it.cookedGrams + rawGrams - it.items.sumOf { item -> item.grams } }?.takeIf { it > 0 }
        ?: rawGrams

    val problem: String? get() = when {
        name.isBlank() -> "Name the recipe"
        name.length > MAX_FOOD_NAME -> "Shorten the recipe name"
        items.isEmpty() -> "Add at least one ingredient"
        servings == null && base == null -> "Say how many servings it makes"
        servings != null && servings !in .25..200.0 -> "Servings can be from ¼ to 200"
        finishedGrams <= 0 || finishedGrams > 100_000 -> "Check the ingredient amounts"
        finishedGrams / (servings ?: 1.0) > MAX_FOOD_GRAMS && servings != null -> "Check the number of servings"
        total() == null || FoodRecipe(items, finishedGrams).per100gOrNull() == null ||
            servings != null && total()?.scaledOrNull(1 / servings) == null -> "Check the ingredient amounts and cooked weight"
        else -> null
    }

    fun portion(): FoodMeasure? = servings?.takeIf { it > 0 && finishedGrams > 0 && finishedGrams / it <= MAX_FOOD_GRAMS }
        ?.let { FoodMeasure("serving", finishedGrams / it) }

    fun total(): Nutrients? = if (items.isEmpty()) null else FoodRecipe(items, 100.0).per100gOrNull()

    fun build(id: String): Food {
        problem?.let { throw IllegalArgumentException(it) }
        val recipe = FoodRecipe(items, finishedGrams)
        val fats = items.mapNotNull { item -> fatFoods[item.foodId]?.let { it to item.grams } }
        return Food(id, name.trim(), recipe.per100g(), kind = FoodKind.MY_RECIPE, recipe = recipe,
            measures = (listOfNotNull(portion()) + base?.measures.orEmpty()).distinctBy { it.label },
            addedFat = fats.maxByOrNull { it.second }?.first, addedFatPer100g = fats.sumOf { it.second } / finishedGrams * 100)
    }

    companion object {
        /** Bundled ids of the fats a cook adds by the spoon. */
        private val fatFoods = mapOf("of:oil" to CookingFat.OIL, "of:mustard_oil" to CookingFat.OIL, "of:groundnut_oil" to CookingFat.OIL,
            "of:coconut_oil" to CookingFat.OIL, "of:sesame_oil" to CookingFat.OIL, "of:olive_oil" to CookingFat.OIL,
            "of:ghee" to CookingFat.GHEE, "of:butter" to CookingFat.BUTTER)

        fun from(food: Food) = RecipeDraft(food.name, food.recipe?.items.orEmpty(),
            food.measures.find { it.label == "serving" }?.let { food.recipe!!.cookedGrams / it.grams }, base = food)
    }
}
