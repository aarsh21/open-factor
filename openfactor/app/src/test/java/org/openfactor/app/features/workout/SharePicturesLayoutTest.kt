package org.openfactor.app

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import kotlin.math.hypot
import org.junit.Assert.*
import org.junit.Test

/** Where things stand on a picture, for one exercise and for more than fit. */
class SharePicturesLayoutTest {
    @Test fun noFlowerStandsOnAnotherOrOverTheWords() {
        for (count in listOf(1, 2, 7, 22, 40)) {
            val flowers = packed(List(count) { (it % 5) / 4f }, 1080f, 1500f)
            assertEquals(count, flowers.size)
            flowers.forEachIndexed { at, (place, radius) ->
                assertTrue("$count: heart $place outside", place.x in 0f..1080f && place.y in 0f..1500f)
                assertTrue("$count: over the words", place.y - radius >= -1f)
                flowers.drop(at + 1).forEach { (other, its) ->
                    val apart = hypot(other.x - place.x, other.y - place.y)
                    assertTrue("$count: ${apart / (radius + its)}", apart > (radius + its) * .84f)
                }
            }
        }
        assertEquals("the same workout grows the same way", packed(listOf(1f, .5f), 1080f, 1500f), packed(listOf(1f, .5f), 1080f, 1500f))
    }

    @Test fun everyLineOfALiftCanBeSeenAndTheFirstIsTheTallest() {
        for (lines in listOf(1, 2, 8, 30)) taper(lines, 1400f, 15f).let { heights ->
            assertEquals(1400f, heights.sum(), 1f)
            assertEquals(heights.sortedDescending(), heights)
            assertTrue("$lines", heights.last() >= 14.9f)
        }
    }

    @Test fun aLineUpFitsAndNamesEveryoneItHasRoomFor() {
        val names = List(40) { "Overhand Grip Plate-Loaded Machine Row $it" }
        fun wide(text: String) = text.length * .45f
        for (count in listOf(3, 7, 22)) {
            val lines = lineUp(names.take(count), 328f, 330f, ::wide)
            assertTrue("$count", lines.sumOf { (it.size * 1.02 + if (it.ends) it.size * .3 else .0) } <= 330.5)
            lines.forEach { assertTrue("${it.text} is ${wide(it.text) * it.size} wide", wide(it.text) * it.size <= 328.5f) }
            assertEquals("the first is the largest", lines.maxOf { it.size }, lines.first().size, .001f)
            val said = lines.joinToString(" ") { it.text }
            val rest = Regex("and (\\d+) more").find(said)?.groupValues?.get(1)?.toInt() ?: 0
            assertEquals("nobody is dropped without a word", count, names.count { Regex("${Regex.escape(it)}(?!\\d)").containsMatchIn(said) } + rest)
        }
    }

    @Test fun aCloseUpShowsAllThatWasTrainedAndNothingBesideTheBody() {
        val body = Size(907f, 1876f)
        for (seen in listOf(Rect(200f, 250f, 700f, 600f), Rect(150f, 900f, 750f, 1750f), Rect(20f, 200f, 890f, 1800f))) for (frame in listOf(Size(1080f, 1590f), Size(1080f, 1180f))) {
            val view = closeUp(body, seen, frame)
            assertEquals("not stretched", frame.width / frame.height, view.width / view.height, .001f)
            assertTrue("$seen in $view", view.top <= seen.top && view.bottom >= seen.bottom)
        }
    }

    @Test fun aRibIsAsWideAsWhatWasLiftedInItsSet() {
        assertEquals(listOf(.75f, .25f), flutes(listOf(PostedSet(10, 0, 60.0), PostedSet(8, 2, 20.0))))
        assertEquals("a pull-up has no weight, so only reps compare", listOf(.5f, .5f), flutes(listOf(PostedSet(10, 0, 60.0), PostedSet(10))))
        assertEquals("nobody counted a plank", listOf(.5f, .25f, .25f).sum(), flutes(listOf(PostedSet(null), PostedSet(12), PostedSet(4))).sum(), .001f)
        assertEquals(1f / 3, flutes(listOf(PostedSet(null), PostedSet(12), PostedSet(4))).first(), .001f)
    }

    @Test fun cutsStandInAsFewRowsAsLeaveThemRoom() {
        cutRows(7, 312f, 380f).let { assertEquals(1 to 7, it.rows to it.perRow); assertTrue(it.longest <= 380f * .9f) }
        cutRows(22, 312f, 380f).let { assertEquals(2 to 11, it.rows to it.perRow); assertTrue(it.apart * it.perRow <= 312f) }
        for (count in 1..60) cutRows(count, 312f, 330f).let { assertTrue("$count", it.rows * it.perRow >= count && it.longest * it.rows <= 330f) }
    }

    @Test fun aBlockOfTypeFillsItsRoomAndStaysInIt() {
        for (count in listOf(1, 3, 40, 140)) {
            val widths = List(count) { 1.2f + it % 5 }
            val size = flowSize(widths, 324f, 400f)
            val words = flowed(widths, size, 324f)
            words.forEachIndexed { at, place -> assertTrue("$count: word $at", place.x + widths[at] * size <= 324.1f && place.y + size <= 400.1f) }
            assertTrue("$count is $size", flowed(widths, size * 1.1f, 324f).last().y + size * 1.1f > 400f || widths.max() * size * 1.1f > 324f || size > 90f)
        }
    }

    @Test fun noRoofInTheCityIsCutOff() {
        for (streets in listOf(List(4) { List(3) { 12 } }, List(5) { List(4) { 10 } }, listOf(listOf(3, 20), listOf(0)), listOf(listOf(0)))) {
            val height = cityHeight(streets, 100f, 20f)
            val most = streets.maxOf { it.max() }
            streets.forEachIndexed { y, sets -> sets.forEachIndexed { x, reps -> assertTrue("$streets", height * (if (reps == 0) .45f else reps / most.toFloat()) <= 100.1f + (x + y) * 20f) } }
        }
    }

    @Test fun onlyWhatAWorkoutCanBeIsOffered() {
        fun of(vararg exercises: PostedExercise) = PostedWorkout("Push", null, Headline("30", "reps"), 30, 0, 4, emptyList(), exercises.toList(), 40, PostedMonth(java.time.YearMonth.of(2026, 12), mapOf(4 to null), 4, 1)).styles(emptyMap(), true)
        val dips = PostedExercise("Dips", "12 reps", false, List(4) { PostedSet(12) })
        val press = PostedExercise("Press", "60 × 5", false, List(2) { PostedSet(5, 0, 60.0) }, heaviestKg = 60.0, heaviest = "60")
        assertEquals("without a weight there is no plate, no cut and nothing bold", emptySet<ShareStyle>(), of(dips).toSet() intersect setOf(ShareStyle.PLATES, ShareStyle.CUTS, ShareStyle.BOLD))
        assertTrue(ShareStyle.GLASS in of(dips) && ShareStyle.GLASS !in of(press))
        assertTrue(of(press, dips).containsAll(listOf(ShareStyle.PLATES, ShareStyle.CUTS, ShareStyle.BOLD)))
        assertFalse("all as heavy, all as bold", ShareStyle.BOLD in of(press, press.copy(name = "Row")))
    }
}
