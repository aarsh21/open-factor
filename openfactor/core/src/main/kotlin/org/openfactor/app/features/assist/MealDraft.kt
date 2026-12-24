package org.openfactor.app

import org.json.JSONArray
import org.json.JSONObject

enum class MealReview { READING, RETRYING, FAILED, FALLBACK, EMPTY, PARTIAL, COMPLETE }

enum class MealPhase { READING, DONE, FAILED }

/**
 * A meal between being shown or described and being logged. It is kept on the phone, apart from the log, so a call, a
 * failure or Android ending the app loses nothing. None of it counts as eaten.
 */
data class MealDraft(
    /** Also names the one request, so the provider can tell a repeat from a new meal. It says nothing about the person. */
    val id: String, val day: Long, val meal: Meal, val words: String, val photo: Boolean,
    val phase: MealPhase = MealPhase.READING, val problem: AiProblem? = null, val items: List<MealItem> = emptyList(),
    /** The answer broke off, so something may be missing from it. */
    val cut: Boolean = false,
    /** Which provider answered, for the line that says so. */
    val by: String = "", val startedAt: Long = 0,
    /** What an earlier reading found, while the same photo is being read again with more to go on. */
    val before: List<MealItem> = emptyList(),
    val beforeBy: String? = null,
) {
    fun retention(now: Long): MealRetention {
        val age = now - startedAt
        return when {
            now < startedAt || age < 0 -> MealRetention.InvalidTime
            age >= 86_400_000L -> MealRetention.Expired
            else -> MealRetention.Available(86_400_000L - age)
        }
    }

    fun expiresIn(now: Long): Long = (retention(now) as? MealRetention.Available)?.remainingMs ?: 0L

    val review: MealReview get() = when (phase) {
        MealPhase.READING -> if (before.isEmpty()) MealReview.READING else MealReview.RETRYING
        MealPhase.FAILED -> MealReview.FAILED
        MealPhase.DONE -> when {
            items.isEmpty() -> MealReview.EMPTY
            problem != null -> MealReview.FALLBACK
            cut -> MealReview.PARTIAL
            else -> MealReview.COMPLETE
        }
    }
    val canLog get() = phase == MealPhase.DONE && items.any { it.serving != null }
    val ready: List<FoodServing> get() = items.mapNotNull { it.serving }
    val kcal: Double get() = ready.sumOf { it.nutrients.kcal }

    fun with(item: MealItem) = copy(items = if (items.any { it.id == item.id }) items.map { if (it.id == item.id) item else it } else items + item)
    fun without(id: String) = copy(items = items.filter { it.id != id })

    /** Read back after the app was closed: a request that was under way is over, and is never sent again by itself. */
    fun reopened() = if (phase == MealPhase.READING) copy(items = emptyList()).failed(AiProblem.STOPPED) else this

    /** What was read, and whatever the person had put right or added by hand before asking again. */
    fun answered(cut: Boolean) = copy(phase = MealPhase.DONE, problem = null, items = kept() + before.filter { it.added }, before = emptyList(), beforeBy = null, cut = cut)

    /** A food they chose themselves stays, unless what they wrote about it has changed since. Each is used once. */
    private fun kept(): List<MealItem> {
        val left = before.filter { it.settled }.toMutableList()
        fun MealItem.saidAlike(item: MealItem) = guess.said == item.guess.said && guess.each == item.guess.each && guess.total == item.guess.total
        fun take(item: MealItem, same: (MealItem) -> Boolean) = left.firstOrNull { it.saidAlike(item) && same(it) }?.also { left -= it }
        val byName = items.map { item -> take(item) { it.guess.name.equals(item.guess.name, true) } }
        // "Roti" may be called "Chapati" the next time. It is still the food they changed, unless that one was there as well.
        return items.mapIndexed { at, item ->
            byName[at] ?: item.serving?.foodId?.takeIf { food -> before.none { !it.settled && it.serving?.foodId == food } }?.let { food -> take(item) { it.serving?.foodId == food || it.options.firstOrNull() == food } } ?: item
        }
    }

    /** Nothing new came. An earlier reading was paid for and is still there. */
    fun failed(why: AiProblem) = if (before.isEmpty()) copy(phase = MealPhase.FAILED, problem = why) else copy(phase = MealPhase.DONE, problem = why.takeIf { it != AiProblem.STOPPED }, items = before, by = beforeBy ?: by, before = emptyList(), beforeBy = null, cut = false)

    fun json(): JSONObject = JSONObject().put("id", id).put("day", day).put("meal", meal.name).put("words", words).put("photo", photo)
        .put("phase", phase.name).put("problem", problem?.name).put("cut", cut).put("by", by).put("startedAt", startedAt)
        .put("beforeBy", beforeBy).put("items", items.json()).put("before", before.json())

    private fun List<MealItem>.json() = JSONArray(map { item ->
        JSONObject().put("id", item.id).put("guess", item.guess.json()).put("serving", item.serving?.let(NutritionCodec::encodeServing))
            .put("options", JSONArray(item.options)).put("doubtful", item.doubtful).put("added", item.added).put("settled", item.settled)
    })

    companion object {
        fun fromJson(json: JSONObject) = MealDraft(
            json.getString("id"), json.getLong("day"), Meal.valueOf(json.getString("meal")), json.getString("words"), json.getBoolean("photo"),
            MealPhase.valueOf(json.getString("phase")), json.optString("problem").let { name -> AiProblem.entries.find { it.name == name } },
            json.getJSONArray("items").items(), json.getBoolean("cut"), json.getString("by"), json.getLong("startedAt"),
            json.optJSONArray("before")?.items().orEmpty(), if (json.isNull("beforeBy")) null else json.getString("beforeBy"),
        )

        private fun JSONArray.items() = (0 until length()).map { getJSONObject(it).item() }

        private fun JSONObject.item() = MealItem(getString("id"), getJSONObject("guess").guess(),
            optJSONObject("serving")?.let(NutritionCodec::decodeServing), getJSONArray("options").strings(), getBoolean("doubtful"), optBoolean("added"), optBoolean("settled"))

        private fun MealGuess.json() = JSONObject().put("name", name).put("others", JSONArray(others)).put("amount", amount).put("unit", unit)
            .put("grams", grams).put("per100", per100g?.let(NutritionCodec::encodeNutrients)).put("sure", sure)
            .put("said", said.ifEmpty { null }).put("each", each).put("total", total)

        private fun JSONObject.guess() = MealGuess(getString("name"), getJSONArray("others").strings(), getDouble("amount"), getString("unit"),
            getDouble("grams"), optJSONArray("per100")?.let(NutritionCodec::decodeNutrients), getBoolean("sure"),
            optString("said"), if (isNull("each")) null else getDouble("each"), if (isNull("total")) null else getDouble("total"))

        private fun JSONArray.strings() = (0 until length()).map(::getString)
    }
}

/** What someone picked by hand to add beside the foods that were read. */
fun Food.pickedItem(id: String, amount: FoodAmount) = MealItem(id, MealGuess(name.take(MAX_FOOD_NAME), emptyList(), 1.0, "g", amount.grams, per100g, true), amount.serving(), added = true)

sealed interface MealRetention {
    data object InvalidTime : MealRetention
    data object Expired : MealRetention
    data class Available(val remainingMs: Long) : MealRetention
}
