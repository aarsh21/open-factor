package org.openfactor.app

/** Reads the tables written by tooling/build_food_catalog.py and tooling/extract_packaged_foods.py. */
object FoodCatalog {
    private val kinds = mapOf("table" to FoodKind.TABLE, "analysed" to FoodKind.ANALYSED, "labels" to FoodKind.LABELS,
        "published recipe" to FoodKind.PUBLISHED_RECIPE, "recipe" to FoodKind.RECIPE, "maker" to FoodKind.MAKER, "stand-in" to FoodKind.STAND_IN)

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

    /** Packs read by Open Food Facts volunteers. */
    fun parsePackaged(table: String): List<Food> = table.records().map { row ->
        row.pack("off:${row["barcode"]}", FoodKind.PACKAGED, row["barcode"], "Open Food Facts")
    }.toList()

    /** Packs copied from the maker's own published label by tooling/build_product_labels.py. */
    fun parseProducts(table: String): List<Food> = table.records().map { row ->
        val id = row["barcode"].ifEmpty { null }?.let { "off:$it" }
            ?: ("maker:" + foodWords("${row["brand"]} ${row["name"]} ${row["pack"]}").joinToString("-"))
        // Checked numbers come before a volunteer's, even when the volunteer's name fits the typed words better.
        row.pack(id, FoodKind.MAKER, row["source"], "Read on ${row["checked"]}").copy(prominence = 170)
    }.toList()

    /** Packs to search, and every barcode that leads to one of them by [Barcode.key]. */
    class Packs(val foods: List<Food>, val byBarcode: Map<String, Food>)

    /**
     * The maker's own numbers replace a volunteer's for the same barcode or the same product name. The replaced
     * pack's barcode still finds the product, so scanning works for labels published without one.
     */
    fun mergePacks(products: List<Food>, volunteers: List<Food>): Packs {
        fun Food.words() = foodWords("$brand $name").toSet()
        val byBarcode = HashMap<String, Food>((products.size + volunteers.size) * 2)
        products.forEach { if (it.barcode.isNotEmpty()) byBarcode[Barcode.key(it.barcode)] = it }
        val byName = products.associateBy { it.words() }
        val kept = volunteers.filter { pack ->
            val key = Barcode.key(pack.barcode)
            val maker = byBarcode[key] ?: byName[pack.words()]
            byBarcode[key] = maker ?: pack
            maker == null
        }
        // In-store labels can mean different foods in different shops. Keep name search only.
        byBarcode.keys.removeAll { Barcode.isShopOwn(it) }
        return Packs(products + kept, byBarcode)
    }

    private fun Row.pack(id: String, kind: FoodKind, cite: String, source: String): Food {
        val serving = get("serving").toDoubleOrNull()?.let { FoodMeasure("serving (${it.foodNumber()} ${get("unit")})", it) }
        return Food(
            id = id, name = get("name"), brand = get("brand"), category = "Packaged", state = get("pack"), kind = kind, cite = cite,
            source = source, per100g = nutrients(), measures = listOfNotNull(serving, FoodMeasure("100 ${get("unit")}", 100.0)),
            byVolume = get("unit") == "ml", barcode = get("barcode"),
        )
    }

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
        fun nutrients() = Nutrients(COLUMNS.map { get(it).toDoubleOrNull() }).also {
            require(it.values.take(4).none { value -> value == null }) { "Incomplete bundled food" }
        }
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
