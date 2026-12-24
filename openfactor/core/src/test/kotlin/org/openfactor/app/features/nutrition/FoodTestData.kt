package org.openfactor.app

import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers

/** The files the app ships, so these tests judge what people will really search. */
internal object FoodTestData {
    private val folder = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "app/src/main/assets/foods") }.first { it.isDirectory }
    fun text(name: String) = File(folder, name).readText()

    val catalog: List<Food> by lazy { FoodCatalog.parse(text("catalog.tsv")) }
    val products: List<Food> by lazy { FoodCatalog.parseProducts(text("products.tsv")) }
    val packs by lazy { FoodCatalog.mergePacks(products, FoodCatalog.parsePackaged(text("packaged.tsv"))) }
    val packaged: List<Food> get() = packs.foods
    val words by lazy { FoodWords(text("words.txt")) }
    val index by lazy { FoodSearchIndex(catalog, words) }
    /** Shared, as [index] is: neither changes once built, and building this one takes longer than most tests. */
    val packIndex by lazy { FoodSearchIndex(packaged, words) }

    fun food(key: String) = catalog.first { it.id == "of:$key" }
    val today: LocalDate = LocalDate.of(2026, 12, 22)

    fun commands(initial: AppData = AppData(), saved: MutableList<AppData> = mutableListOf(), now: () -> Long = { 1_000L }) =
        WorkoutCommands(initial, CoroutineScope(Dispatchers.Unconfined), { saved += it }, nowMillis = now)
}
