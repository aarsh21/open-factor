package org.openfactor.app

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Bundled foods, ready to search. [packaged] arrives a moment after the everyday foods. */
internal class FoodLibrary private constructor(
    val foods: List<Food>, val words: FoodWords, private val index: FoodSearchIndex,
    private val packs: FoodCatalog.Packs?, private val packagedIndex: FoodSearchIndex?,
) {
    val packaged: List<Food>? get() = packs?.foods

    constructor(foods: List<Food>, words: FoodWords) : this(foods, words, FoodSearchIndex(foods, words), null, null)

    private val byId = foods.associateByTo(HashMap((foods.size + (packs?.foods?.size ?: 0)) * 2)) { it.id }
        .also { all -> packs?.foods?.forEach { all[it.id] = it } }

    /** A pack logged earlier may since have been replaced by the maker's own label; its barcode still leads there. */
    fun find(id: String): Food? = byId[id] ?: if (id.startsWith("off:")) withBarcode(id.removePrefix("off:")) else null

    fun withBarcode(digits: String): Food? = packs?.byBarcode?.get(Barcode.key(digits))

    fun everyday(query: String, familiar: Map<String, Int>, limit: Int) = index.search(query, familiar, limit)

    fun packaged(query: String, familiar: Map<String, Int>, limit: Int) = packagedIndex?.search(query, familiar, limit).orEmpty()

    fun withPackaged(packs: FoodCatalog.Packs) = FoodLibrary(foods, words, index, packs, FoodSearchIndex(packs.foods, words))
}

internal sealed interface FoodLibraryLoad {
    data object Loading : FoodLibraryLoad
    data class Ready(val value: FoodLibrary) : FoodLibraryLoad
    data object Failed : FoodLibraryLoad
}

/** Read once per process, and only when a food page asks: people who never log food never pay for it. */
internal class FoodLibraryRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutable = MutableStateFlow<FoodLibraryLoad>(FoodLibraryLoad.Loading)
    val state = mutable.asStateFlow()
    private var job: Job? = null

    @Synchronized fun load(context: Context) {
        val complete = (mutable.value as? FoodLibraryLoad.Ready)?.value?.packaged != null
        if (job?.isActive == true || complete) return
        val assets = context.applicationContext.assets
        fun text(name: String) = assets.open("foods/$name").bufferedReader().use { it.readText() }
        if (mutable.value == FoodLibraryLoad.Failed) mutable.value = FoodLibraryLoad.Loading
        job = scope.launch {
            val started = SystemClock.elapsedRealtime()
            try {
                val everyday = FoodLibrary(FoodCatalog.parse(text("catalog.tsv")), FoodWords(text("words.txt")))
                mutable.value = FoodLibraryLoad.Ready(everyday)
                val first = SystemClock.elapsedRealtime() - started
                mutable.value = FoodLibraryLoad.Ready(everyday.withPackaged(
                    FoodCatalog.mergePacks(FoodCatalog.parseProducts(text("products.tsv")), FoodCatalog.parsePackaged(text("packaged.tsv"))),
                ))
                android.util.Log.i("OpenFactorFood", "Everyday foods ready in ${first}ms, packaged foods in ${SystemClock.elapsedRealtime() - started}ms")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                android.util.Log.e("OpenFactorFood", "The food list could not be read", error)
                if (mutable.value !is FoodLibraryLoad.Ready) mutable.value = FoodLibraryLoad.Failed
            }
        }
    }
}
