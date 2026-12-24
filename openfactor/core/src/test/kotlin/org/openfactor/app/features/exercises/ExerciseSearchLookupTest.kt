package org.openfactor.app

import java.io.File
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

/** Typing only scores the exercises that share a word with it, so none that matches may be left out. */
class ExerciseSearchLookupTest {
    private val catalog = DataCodec.catalog(File("../app/src/main/assets/catalog.json").readBytes())
    private val index = ExerciseSearchIndex(catalog)

    @Test fun everyBeginningOfANameFindsTheExercise() {
        catalog.forEachIndexed { at, exercise ->
            val name = exercise.name.take(1 + at % exercise.name.length)
            // Half an abbreviation or a joined word is another word: "db", "pull u".
            val words = ExerciseSearchIndex.normalizedTokens(name)
            if (words.isNotEmpty() && ExerciseSearchIndex.normalizedTokens(exercise.name).joinToString(" ").startsWith(words.joinToString(" ")))
                assertTrue("$name finds ${exercise.name}", index.search(name).any { it.id == exercise.id })
        }
    }

    @Test fun aSlipOfTheFingerStillFindsTheExercise() {
        val random = Random(5)
        for (exercise in catalog) {
            val words = ExerciseSearchIndex.normalizedTokens(exercise.name)
            val at = words.indexOfFirst { it.length > 4 }
            if (at < 0) continue
            val typed = words.toMutableList().also { it[at] = StringBuilder(it[at]).deleteCharAt(random.nextInt(1, it[at].length)).toString() }.joinToString(" ")
            if (ExerciseSearchIndex.normalizedTokens(typed).size == words.size) assertTrue("$typed finds ${exercise.name}", index.search(typed).any { it.id == exercise.id })
        }
    }

    @Test fun wordsReadTheSameWithAndWithoutAccents() {
        // An accent anywhere takes the way that handles every script.
        for (name in catalog.flatMap { listOf(it.name) + it.aliases }.distinct() + listOf("Push  UPS!", "pull downs, dead lifts", "sit up up", "DB/BB rows 45°"))
            if (name.all { it.code < 128 }) assertEquals(name, ExerciseSearchIndex.normalizedTokens(name), ExerciseSearchIndex.normalizedTokens("$name \u0301"))
    }
}
