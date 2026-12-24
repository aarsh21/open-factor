package org.openfactor.app

/**
 * How a long history, newest first, is divided into files: a finished workout is written with the few before it, and
 * the years behind them stay as they are on disk.
 */
object HistoryPieces {
    const val SIZE = 32

    /**
     * Every record of [all] in order. What did not change is returned as the very same piece of [stored], whatever its
     * size, so a history kept in one file by an earlier version needs no rewriting until one of its workouts is edited.
     */
    fun <T> divide(all: List<T>, stored: List<List<T>>): List<List<T>> {
        var start = 0
        var newer = 0
        while (newer < stored.size && all.holds(stored[newer], start)) start += stored[newer++].size
        var end = all.size
        var older = stored.size
        while (older > newer && end - stored[older - 1].size >= start && all.holds(stored[older - 1], end - stored[older - 1].size))
            end -= stored[--older].size
        if (start == end) return stored.take(newer) + stored.drop(older)
        // Small neighbours join in: a piece fills up with one workout after another, and never leaves crumbs behind.
        while (newer > 0 && stored[newer - 1].size < SIZE) start -= stored[--newer].size
        while (older < stored.size && stored[older].size < SIZE) end += stored[older++].size
        val changed = all.subList(start, end).toList()
        val newest = changed.size % SIZE
        return stored.take(newer) + listOf(changed.take(newest)).filter { it.isNotEmpty() } + changed.drop(newest).chunked(SIZE) + stored.drop(older)
    }

    private fun <T> List<T>.holds(piece: List<T>, at: Int): Boolean =
        piece.isNotEmpty() && at + piece.size <= size && piece.indices.all { this[at + it] == piece[it] }
}
