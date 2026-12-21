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
    val packaged: List<Food>?, private val packagedIndex: FoodSearchIndex?,
) {
    constructor(foods: List<Food>, words: FoodWords) : this(foods, words, FoodSearchIndex(foods, words), null, null)

    private val byId = foods.associateByTo(HashMap((foods.size + (packaged?.size ?: 0)) * 2)) { it.id }
        .also { all -> packaged?.forEach { all[it.id] = it } }

    fun find(id: String): Food? = byId[id]

    fun everyday(query: String, familiar: Map<String, Int>, limit: Int) = index.search(query, familiar, limit)

    /** Eight digits or more is a barcode someone typed from the pack. */
    fun packaged(query: String, familiar: Map<String, Int>, limit: Int): List<Food> {
        val digits = query.filterNot(Char::isWhitespace)
        if (digits.length in 8..14 && digits.all(Char::isDigit)) return listOfNotNull(find("off:$digits") ?: find("off:" + digits.trimStart('0')))
        return packagedIndex?.search(query, familiar, limit).orEmpty()
    }

    fun withPackaged(packs: List<Food>) = FoodLibrary(foods, words, index, packs, FoodSearchIndex(packs, words))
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
                mutable.value = FoodLibraryLoad.Ready(everyday.withPackaged(FoodCatalog.parsePackaged(text("packaged.tsv"))))
                android.util.Log.i("OpenFactorFood", "Everyday foods ready in ${first}ms, packaged foods in ${SystemClock.elapsedRealtime() - started}ms")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                android.util.Log.e("OpenFactorFood", "The food list could not be read", error)
                if (mutable.value !is FoodLibraryLoad.Ready) mutable.value = FoodLibraryLoad.Failed
            }
        }
    }
}
