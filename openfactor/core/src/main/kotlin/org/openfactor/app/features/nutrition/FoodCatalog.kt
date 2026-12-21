package org.openfactor.app

/** Reads the tables written by tooling/build_food_catalog.py and tooling/extract_packaged_foods.py. */
object FoodCatalog {
    private val kinds = mapOf("table" to FoodKind.TABLE, "analysed" to FoodKind.ANALYSED, "labels" to FoodKind.LABELS,
        "published recipe" to FoodKind.PUBLISHED_RECIPE, "recipe" to FoodKind.RECIPE)

    fun parse(table: String): List<Food> {
        // Recipes come after the single foods they are made of.
        val known = HashMap<String, Food>()
        return table.records().map { row ->
            val fat = row["added_fat_kind"].substringBefore(" and ").ifEmpty { null }?.let { CookingFat.valueOf(it.uppercase()) }
            Food(
                id = row["id"], name = row["name"], hindi = row["hindi"], aliases = row["aliases"], category = row["category"],
                region = row["region"], state = row["state"], kind = kinds.getValue(row["kind"]), cite = row["cite"], source = row["source"],
                per100g = row.nutrients(), measures = measures(row["measures"]), prominence = row["prominence"].toInt(), note = row["note"],
                addedFat = fat, addedFatPer100g = row["added_fat"].toDoubleOrNull() ?: 0.0, recipe = recipe(row["recipe"], known),
            ).also { known[it.id] = it }
        }.toList()
    }

    fun parsePackaged(table: String): List<Food> = table.records().map { row ->
        val volume = row["unit"] == "ml"
        val serving = row["serving"].toDoubleOrNull()?.let { FoodMeasure("serving (${it.foodNumber()} ${row["unit"]})", it) }
        Food(
            id = "off:${row["barcode"]}", name = row["name"], brand = row["brand"], category = "Packaged", state = row["pack"],
            kind = FoodKind.PACKAGED, cite = row["barcode"], source = "Open Food Facts", per100g = row.nutrients(),
            measures = listOfNotNull(serving, FoodMeasure("100 ${row["unit"]}", 100.0)), byVolume = volume,
        )
    }.toList()

    private fun measures(text: String) = text.split(';').filter(String::isNotEmpty).map {
        FoodMeasure(it.substringBeforeLast('='), it.substringAfterLast('=').toDouble())
    }

    private fun recipe(text: String, known: Map<String, Food>): FoodRecipe? {
        if (text.isEmpty()) return null
        return FoodRecipe(text.substringBefore('>').split(';').map {
            val food = known.getValue("of:" + it.substringBefore('='))
            RecipeItem(food.id, food.name, food.per100g, it.substringAfter('=').toDouble())
        }, text.substringAfter('>').toDouble())
    }

    private class Row(private val columns: Map<String, Int>, private val cells: List<String>) {
        operator fun get(column: String): String = cells[columns.getValue(column)]
        fun nutrients() = Nutrients(COLUMNS.map { get(it).toDoubleOrNull() })
    }

    private fun String.records(): Sequence<Row> {
        val lines = lineSequence().filter(String::isNotEmpty).iterator()
        val columns = lines.next().split('\t').withIndex().associate { it.value to it.index }
        return lines.asSequence().map { line -> Row(columns, line.split('\t').also { require(it.size == columns.size) { "Invalid food row" } }) }
    }

    private val COLUMNS = listOf("kcal", "protein", "carbs", "fat", "fibre", "sugars", "satfat", "sodium", "calcium", "iron")

    /** What a first day is likely to need, across regions, until the person's own habits take over. */
    fun common(meal: Meal): List<String> = when (meal) {
        Meal.BREAKFAST -> listOf("chai", "poha", "idli", "aloo-paratha", "dosa-plain", "egg_boiled", "upma", "filter-coffee", "bread_white", "banana")
        Meal.LUNCH -> listOf("roti", "rice_cooked", "dal-tadka", "mixed-veg", "dahi", "sambar", "rajma-masala", "curd-rice", "chicken-curry", "salad-kachumber")
        Meal.SNACKS -> listOf("chai", "samosa", "banana", "marie", "roasted_chana", "filter-coffee", "bhel-puri", "apple", "vada-pav", "almond")
        Meal.DINNER -> listOf("roti", "dal-tadka", "rice_cooked", "paneer", "aloo-gobi", "chicken-curry", "khichdi", "egg-curry", "veg-biryani", "dahi")
    }.map { "of:$it" }
}
