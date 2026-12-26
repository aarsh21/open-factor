package org.openfactor.app

import java.time.LocalDate
import java.time.YearMonth
import org.json.JSONArray
import org.json.JSONObject

/** Nutrients are positional arrays: several entries a day for years must stay small in every backup. */
object NutritionCodec {
    fun encode(log: NutritionLog): JSONObject = JSONObject()
        .put("entries", encodeEntries(log.entries))
        .put("foods", JSONArray(log.foods.map { it.json() }))
        .put("meals", JSONArray(log.meals.map(::encodeMeal)))
        .put("goals", JSONObject().put("kcal", log.goals.kcal).put("protein", log.goals.protein)
            .put("carbs", log.goals.carbs).put("fat", log.goals.fat).put("plan", log.goals.plan?.json()))

    fun encodeEntries(entries: List<FoodEntry>): JSONArray = JSONArray(entries.map(::encodeEntry))

    fun encodeEntry(entry: FoodEntry): JSONObject = entry.serving.json().put("id", entry.id).put("date", entry.date.toString()).put("meal", entry.meal.name)
            .put("loggedAt", entry.loggedAt).put("updatedAt", entry.updatedAt.takeIf { it != entry.loggedAt })

    fun decodeEntries(array: JSONArray): List<FoodEntry> = array.objects().map(::decodeEntry)

    fun decodeEntries(bytes: ByteArray): List<FoodEntry> = RecordReader.foodEntries(bytes) ?: decodeEntries(JSONArray(bytes.toString(Charsets.UTF_8)))

    fun decodeEntry(json: JSONObject): FoodEntry {
        val logged = json.getLong("loggedAt")
        return FoodEntry(json.getString("id"), LocalDate.parse(json.getString("date")), Meal.valueOf(json.getString("meal")),
            json.serving(), logged, if (json.isNull("updatedAt")) logged else json.getLong("updatedAt"))
    }

    /** Missing means an older backup; anything present must be valid rather than silently dropped. */
    fun decode(json: JSONObject?, entriesOverride: List<FoodEntry>? = null): NutritionLog {
        if (json == null) return NutritionLog(entries = entriesOverride.orEmpty())
        val entries = entriesOverride ?: decodeEntries(json.array("entries"))
        val foods = json.array("foods").objects().map { it.food() }
        val meals = json.array("meals").objects().map(::decodeMeal)
        distinct(entries)
        requireDistinct(foods.map { it.id }, "food")
        requireDistinct(meals.map { it.id }, "saved meal")
        val goals = if (json.isNull("goals")) NutritionGoals() else json.getJSONObject("goals").let {
            fun goal(key: String) = if (it.isNull(key)) null else it.getInt(key)
            NutritionGoals(goal("kcal"), goal("protein"), it.optJSONObject("plan")?.let(BodyPlan::decode), goal("carbs"), goal("fat"))
        }
        return NutritionLog(entries, foods, meals, goals)
    }

    internal fun distinct(entries: List<FoodEntry>): List<FoodEntry> = entries.also {
        val seen = HashSet<String>(entries.size * 2)
        require(entries.all { seen.add(it.id) }) { "Duplicate food entry" }
    }

    /** A recipe being written, before it is a valid food. */
    fun encodeItems(items: List<RecipeItem>): String = JSONArray(items.map { it.json() }).toString()
    fun decodeItems(text: String): List<RecipeItem> = JSONArray(text).objects().map { it.item() }

    /** One serving on its own, for a meal that is not logged yet. */
    fun encodeServing(serving: FoodServing): JSONObject = serving.json()
    fun decodeServing(json: JSONObject): FoodServing = json.serving()
    fun encodeFood(food: Food): JSONObject = food.json()
    fun decodeFood(json: JSONObject): Food = json.food()
    fun encodeMeal(meal: SavedMeal): JSONObject = JSONObject().put("id", meal.id).put("name", meal.name).put("updatedAt", meal.updatedAt)
        .put("items", JSONArray(meal.items.map { it.json() }))
    fun decodeMeal(json: JSONObject): SavedMeal = SavedMeal(json.getString("id"), json.getString("name"), json.getJSONArray("items").objects().map { it.serving() }, json.getLong("updatedAt"))
    fun encodeNutrients(nutrients: Nutrients): JSONArray = nutrients.json()
    fun decodeNutrients(array: JSONArray): Nutrients = array.nutrients()

    private fun requireDistinct(ids: List<String>, what: String) = require(ids.toHashSet().size == ids.size) { "Duplicate $what" }

    /** Older versions refuse a kind they do not know, so newer kinds of estimate are written as a recipe estimate with a mark. */
    private fun FoodServing.json() = JSONObject().put("foodId", foodId).put("name", name)
        .put("kind", if (kind == FoodKind.STAND_IN || kind == FoodKind.AI) FoodKind.RECIPE.name else kind.name)
        .put("standIn", true.takeIf { kind == FoodKind.STAND_IN }).put("ai", true.takeIf { kind == FoodKind.AI })
        .put("cite", cite.ifEmpty { null }).put("per100", per100g.json()).put("grams", grams.stored()).put("measure", measure?.json())
        .put("byVolume", byVolume.takeIf { it }).put("extraFat", extraFat.takeIf { fat != null }?.stored()).put("fat", fat?.name)

    private fun JSONObject.serving() = FoodServing(
        foodId = text("foodId"), name = getString("name"),
        kind = if (optBoolean("standIn")) FoodKind.STAND_IN else if (optBoolean("ai")) FoodKind.AI else FoodKind.valueOf(getString("kind")), cite = text("cite").orEmpty(),
        per100g = getJSONArray("per100").nutrients(), grams = getDouble("grams"),
        measure = if (isNull("measure")) null else getJSONArray("measure").measure(), byVolume = optBoolean("byVolume"),
        extraFat = if (isNull("extraFat")) 0.0 else getDouble("extraFat"), fat = text("fat")?.let(CookingFat::valueOf),
    )

    private fun Food.json(): JSONObject = JSONObject().put("id", id).put("name", name).put("kind", kind.name)
        .put("per100", per100g.json()).put("measures", JSONArray(measures.map { it.json() })).put("byVolume", byVolume.takeIf { it })
        .put("brand", brand.ifEmpty { null }).put("barcode", barcode.ifEmpty { null }).put("cite", cite.ifEmpty { null }).put("source", source.ifEmpty { null })
        .put("addedFat", addedFat?.name).put("addedFatPer100", addedFatPer100g.takeIf { addedFat != null }?.stored())
        .put("updatedAt", updatedAt)
        .put("recipe", recipe?.let { recipe ->
            JSONObject().put("cooked", recipe.cookedGrams.stored()).put("items", JSONArray(recipe.items.map { it.json() }))
        })

    private fun JSONObject.food() = Food(
        id = getString("id"), name = getString("name"), kind = FoodKind.valueOf(getString("kind")),
        per100g = getJSONArray("per100").nutrients(),
        measures = getJSONArray("measures").let { list -> (0 until list.length()).map { list.getJSONArray(it).measure() } },
        byVolume = optBoolean("byVolume"), brand = text("brand").orEmpty(), barcode = text("barcode").orEmpty(), cite = text("cite").orEmpty(), source = text("source").orEmpty().unnamed(),
        addedFat = text("addedFat")?.let(CookingFat::valueOf), addedFatPer100g = if (isNull("addedFatPer100")) 0.0 else getDouble("addedFatPer100"),
        updatedAt = getLong("updatedAt"),
        recipe = if (isNull("recipe")) null else getJSONObject("recipe").let { recipe ->
            FoodRecipe(recipe.getJSONArray("items").objects().map { it.item() }, recipe.getDouble("cooked"))
        },
    )

    /** 0.17 and 0.18 also wrote down which company's model had read the pack. */
    private fun String.unnamed() = if (startsWith("$PACK_SOURCE by ")) PACK_SOURCE else this

    private fun RecipeItem.json() = JSONObject().put("foodId", foodId).put("name", name).put("per100", per100g.json()).put("grams", grams.stored())
    private fun JSONObject.item() = RecipeItem(text("foodId"), getString("name"), getJSONArray("per100").nutrients(), getDouble("grams"))

    private fun Nutrients.json() = JSONArray(values.map { it?.stored() ?: JSONObject.NULL })

    /** A shorter array is an older record from before a nutrient was tracked: unknown, not zero. */
    private fun JSONArray.nutrients(): Nutrients {
        require(length() in 4..Nutrient.entries.size) { "Invalid nutrition values" }
        return Nutrients(Nutrient.entries.map { if (it.ordinal >= length() || isNull(it.ordinal)) null else getDouble(it.ordinal) })
    }

    private fun FoodMeasure.json() = JSONArray().put(label).put(grams.stored())
    private fun JSONArray.measure() = FoodMeasure(getString(0), getDouble(1))
    private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
    private fun JSONObject.array(key: String) = if (has(key)) getJSONArray(key) else JSONArray()
    private fun JSONObject.text(key: String) = if (isNull(key)) null else getString(key)

    /** Whole numbers without a fraction; anything else at full precision, so decoding is exact. */
    private fun Double.stored(): Number = if (this % 1.0 == 0.0) toLong() else this
}

/** Food entries by month: a month that did not change keeps the same bytes, and so the same archive file. */
fun List<FoodEntry>.byMonth(): Map<YearMonth, List<FoodEntry>> {
    val months = LinkedHashMap<YearMonth, MutableList<FoodEntry>>()
    // The log is in order, so nearly every entry belongs with the one before it.
    var month: YearMonth? = null
    var own: MutableList<FoodEntry> = mutableListOf()
    for (entry in this) {
        if (month == null || entry.date.monthValue != month.monthValue || entry.date.year != month.year) {
            month = YearMonth.from(entry.date)
            own = months.getOrPut(month) { ArrayList() }
        }
        own.add(entry)
    }
    return months
}
