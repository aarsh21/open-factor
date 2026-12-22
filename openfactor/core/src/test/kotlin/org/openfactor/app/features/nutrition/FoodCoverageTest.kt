package org.openfactor.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Asks the real search for every food in openfactor/foods/coverage: lists of what people eat in each state and union
 * territory, compiled from public lists by someone who had not seen the catalogue. A food counts as found only when the first result is right.
 */
class FoodCoverageTest {
    private class Wanted(val place: String, val names: List<String>, val accepted: Set<String>, val missing: String)

    private val folder = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "foods/coverage") }.first { it.isDirectory }
    private val wanted = folder.listFiles { file -> file.extension == "txt" }!!.sorted().flatMap { file ->
        var place = ""
        file.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.mapNotNull { line ->
            if (line.startsWith("[")) { place = line.trim('[', ']'); return@mapNotNull null }
            val (names, answer) = line.split('|', limit = 2)
            Wanted(place, names.split(';').map(String::trim), if (answer.startsWith("?")) emptySet() else answer.split(',').map { "of:$it" }.toSet(),
                if (answer.startsWith("?")) answer.drop(1).trim() else "")
        }
    }

    private fun Wanted.finds(name: String) = FoodTestData.index.search(name, limit = 1).firstOrNull()?.id in accepted

    @Test fun everyPlaceFindsItsFood() {
        val lines = wanted.groupBy { it.place }.map { (place, foods) ->
            val found = foods.count { it.finds(it.names[0]) }
            val names = foods.sumOf { it.names.size }
            val known = foods.sumOf { food -> food.names.count { food.finds(it) } }
            val gone = foods.filterNot { it.finds(it.names[0]) }.joinToString { it.names[0] }
            assertTrue("$place finds $found of ${foods.size}: $gone", found * 100 >= foods.size * 85)
            "$place\t${foods.size}\t$found\t$names\t$known\t$gone"
        }
        File("build").mkdirs()
        File("build/food-coverage.tsv").writeText("place\tfoods\tfound\tnames\tnames found\tnot found\n" + lines.joinToString("\n") + "\n")
    }

    @Test fun theChecklistIsHonest() {
        val ids = FoodTestData.catalog.map { it.id }.toSet()
        assertEquals("answers that are not in the catalogue", emptyList<String>(), wanted.flatMap { it.accepted - ids })
        assertTrue("a missing food says why", wanted.all { it.accepted.isNotEmpty() || it.missing.isNotEmpty() })
        assertEquals("states and union territories, with the categories", 36, wanted.map { it.place }.distinct().count { "," !in it && " and " !in it.lowercase() || it in joined })
        for ((place, foods) in wanted.groupBy { it.place }) assertEquals(place, foods.size, foods.distinctBy { it.names[0].lowercase() }.size)
    }

    private val joined = setOf("Jammu and Kashmir", "Dadra and Nagar Haveli and Daman and Diu", "Andaman and Nicobar Islands")
}
