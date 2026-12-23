package org.openfactor.app

/** Where the numbers of a food came from when a photo was read, for good. */
const val PACK_SOURCE = "Copied from a photo of the pack"

/** A pack label as typed. Text stays text until saving, so a blank can stay "not stated". */
data class LabelDraft(
    val name: String = "",
    val perServing: Boolean = false,
    val servingName: String = "",
    val servingGrams: String = "",
    /** In [Nutrient] order. */
    val values: List<String> = List(Nutrient.entries.size) { "" },
    val barcode: String = "",
    /** Drinks are labelled per 100 ml, and stay in millilitres. */
    val byVolume: Boolean = false,
    val brand: String = "",
) {
    fun with(nutrient: Nutrient, text: String) = copy(values = values.mapIndexed { index, old -> if (index == nutrient.ordinal) text else old })
    fun number(nutrient: Nutrient): Double? = parse(values[nutrient.ordinal])
    fun wrong(nutrient: Nutrient): Boolean = values[nutrient.ordinal].let { if (it.isBlank()) nutrient.required else parse(it) == null }

    val grams: Double? get() = parse(servingGrams)?.takeIf { it > 0 && it <= MAX_FOOD_GRAMS }
    val gramsWrong: Boolean get() = if (servingGrams.isBlank()) perServing else grams == null

    /** Optional. A slip would leave the food unfindable by its own bars, so the check digit has to agree. */
    val barcodeWrong: Boolean get() = barcode.isNotBlank() && Barcode.digits(barcode)?.let(Barcode::isValid) != true

    private val typed: Nutrients? get() = if (Nutrient.entries.any(::wrong)) null else Nutrients(Nutrient.entries.map(::number))
    val per100g: Nutrients? get() = typed?.let { if (!perServing) it else grams?.let { weight -> it.scaledOrNull(100 / weight) } }

    val reservedName: Boolean get() = servingName.trim().lowercase() in setOf("g", "ml")

    /** Stops the save before any out-of-range conversion can reach a preview. */
    val impossible: String? get() {
        if (reservedName) return "Name the serving, or leave its name blank. Grams and millilitres are units."
        val values = per100g
        val weight = grams
        return when {
            typed != null && weight != null && values?.scaledOrNull(weight / 100) == null -> "Check the numbers and the serving weight."
            values == null -> null
            values.protein + values.carbs + values.fat > (if (byVolume) 145 else 105) -> "Protein, carbs and fat come to more than the food weighs. Check the numbers and the serving weight."
            values.kcal > 910 -> "That is more energy than pure fat has. Check the calories and the serving weight."
            else -> null
        }
    }

    /** Only asks: alcohol, rounding and sugar alcohols can be real reasons. */
    val doubtful: String? get() = typed?.takeIf { impossible == null && it.energyLooksWrong() }?.let {
        "Protein, carbs and fat here usually come to about ${(4 * it.protein + 4 * it.carbs + 9 * it.fat).foodNumber(0)} kcal. Check for a slip, or save it as printed."
    }

    val ready: Boolean get() = name.isNotBlank() && name.length <= MAX_FOOD_NAME && !gramsWrong && !barcodeWrong && per100g != null && impossible == null

    fun build(id: String, base: Food?): Food = Food(id, name.trim(), requireNotNull(per100g),
        // The first measure is the one this page shows, so what it says now replaces it: a renamed serving is not two.
        measures = (listOfNotNull(grams?.let { FoodMeasure(servingName.trim().ifEmpty { "serving" }, it) }) + base?.measures.orEmpty().drop(1)).distinctBy { it.called },
        addedFat = base?.addedFat, addedFatPer100g = base?.addedFatPer100g ?: 0.0, byVolume = byVolume, brand = brand.trim(), barcode = Barcode.digits(barcode).orEmpty(),
        source = base?.takeIf { it.kind == FoodKind.CUSTOM }?.source.orEmpty())

    companion object {
        fun from(food: Food) = LabelDraft(food.name, false, food.measures.firstOrNull()?.label.orEmpty(), food.measures.firstOrNull()?.grams?.foodNumber(1).orEmpty(),
            food.per100g.values.map { it?.foodNumber(2).orEmpty() }, food.barcode, food.byVolume, food.brand)

        private fun parse(text: String): Double? = text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..100_000.0 }
    }
}
