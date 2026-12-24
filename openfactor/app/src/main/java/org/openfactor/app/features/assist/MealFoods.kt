package org.openfactor.app

import android.content.Context
import kotlinx.coroutines.flow.first

/**
 * The foods a meal is looked up in: the bundled ones, packs, and the person's own. A list that cannot be read leaves
 * only the provider's own numbers, which the page marks as estimates.
 */
internal suspend fun FoodLibraryRepository.mealMatcher(context: Context, log: () -> NutritionLog): MealMatcher {
    load(context)
    // Packs come last; without them a named biscuit would be called unknown.
    val library = state.first { it.settled }.library
    val words = library?.words ?: FoodWords("")
    val own = FoodSearchIndex(log().foods, words)
    return MealMatcher(listOfNotNull(library?.let { it::everyday }, library?.let { foods -> { query, familiar, limit -> foods.packaged(query, familiar, limit) } }, own::search), words, log().familiarity())
}
