package org.openfactor.app

import java.lang.ref.WeakReference

/** Navigation reuses the same immutable catalog list; edits receive a new list and a new index. */
object ExerciseSearchIndexes {
    private data class Entry(val source: WeakReference<List<Exercise>>, val index: ExerciseSearchIndex)
    private val recent = ArrayDeque<Entry>()
    /** An index already built for this exact list, without building one; callers build off the main thread. */
    @Synchronized fun cached(exercises: List<Exercise>): ExerciseSearchIndex? =
        recent.firstOrNull { it.source.get() === exercises }?.index

    fun forExercises(exercises: List<Exercise>): ExerciseSearchIndex {
        cached(exercises)?.let { return it }
        // Building an index must never block a UI-thread cache lookup, even for another list.
        return publish(exercises, ExerciseSearchIndex(exercises))
    }

    @Synchronized private fun publish(exercises: List<Exercise>, index: ExerciseSearchIndex): ExerciseSearchIndex {
        recent.removeAll { it.source.get() == null }
        val existing = recent.firstOrNull { it.source.get() === exercises }
        if (existing != null) {
            recent.remove(existing); recent.addFirst(existing)
            return existing.index
        }
        recent.addFirst(Entry(WeakReference(exercises), index))
        while (recent.size > 4) recent.removeLast()
        return index
    }
}
