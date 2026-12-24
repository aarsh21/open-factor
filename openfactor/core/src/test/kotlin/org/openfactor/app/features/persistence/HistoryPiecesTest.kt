package org.openfactor.app

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class HistoryPiecesTest {
    private fun newestFirst(count: Int) = (count downTo 1).toList()
    /** The pieces of [now] that are not the very same list as before: what has to be written again. */
    private fun <T> written(now: List<List<T>>, before: List<List<T>>) = now.filter { own -> before.none { it === own } }

    @Test fun aFinishedWorkoutIsWrittenWithOnlyTheFewBeforeIt() {
        var pieces = HistoryPieces.divide(newestFirst(1_000), emptyList())
        assertEquals(newestFirst(1_000), pieces.flatten())
        for (count in 1_001..1_100) {
            val next = HistoryPieces.divide(newestFirst(count), pieces)
            assertEquals(newestFirst(count), next.flatten())
            assertTrue(written(next, pieces).single().size <= HistoryPieces.SIZE)
            pieces = next
        }
        assertTrue("one at a time or all at once, the pieces are full", pieces.drop(1).all { it.size == HistoryPieces.SIZE })
    }

    @Test fun anEditOrADeletionLongAgoCostsOneOrTwoPieces() {
        val all = newestFirst(1_000)
        val pieces = HistoryPieces.divide(all, emptyList())
        val edited = all.map { if (it == 500) -500 else it }
        assertEquals(1, HistoryPieces.divide(edited, pieces).let { assertEquals(edited, it.flatten()); written(it, pieces).size })
        val without = all - 500
        assertEquals(1, HistoryPieces.divide(without, pieces).let { assertEquals(without, it.flatten()); written(it, pieces).size })
        val added = all.take(500) + 0 + all.drop(500)
        assertTrue(HistoryPieces.divide(added, pieces).let { assertEquals(added, it.flatten()); written(it, pieces).size } <= 2)
    }

    @Test fun aHistoryInOneFileStaysThereUntilOneOfItsWorkoutsChanges() {
        val file = listOf(newestFirst(2_000))
        val next = HistoryPieces.divide(newestFirst(2_001), file)
        assertEquals(listOf(listOf(2_001)), written(next, file))
        assertSame(file.single(), next.last())
        val edited = newestFirst(2_001).map { if (it == 7) -7 else it }
        assertEquals(edited, HistoryPieces.divide(edited, next).flatten())
        assertTrue(HistoryPieces.divide(edited, next).all { it.size <= HistoryPieces.SIZE })
    }

    @Test fun nothingIsLostRepeatedOrMovedWhateverChanges() {
        val random = Random(7)
        repeat(300) {
            var all = List(random.nextInt(0, 200)) { random.nextInt(40) }
            var pieces = HistoryPieces.divide(all, emptyList())
            repeat(12) {
                all = when (random.nextInt(6)) {
                    0 -> listOf(random.nextInt(40)) + all
                    1 -> random.nextInt(all.size + 1).let { all.take(it) + random.nextInt(40) + all.drop(it) }
                    2 -> if (all.isEmpty()) all else random.nextInt(all.size).let { gone -> all.filterIndexed { index, _ -> index != gone } }
                    3 -> if (all.isEmpty()) all else random.nextInt(all.size).let { one -> all.mapIndexed { index, value -> if (index == one) -value else value } }
                    4 -> all.drop(random.nextInt(all.size + 1))
                    else -> if (random.nextInt(10) == 0) all.shuffled(random) else all
                }
                pieces = HistoryPieces.divide(all, pieces)
                assertEquals(all, pieces.flatten())
                assertTrue(pieces.none { it.isEmpty() })
            }
        }
    }
}
