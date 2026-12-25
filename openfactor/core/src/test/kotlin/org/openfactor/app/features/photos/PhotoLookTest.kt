package org.openfactor.app.features.photos

import org.junit.Assert.*
import org.junit.Test
import org.openfactor.app.PhotoLook

class PhotoLookTest {
    private fun rgb(red: Int, green: Int, blue: Int, alpha: Int = 255) = alpha shl 24 or (red shl 16) or (green shl 8) or blue
    private fun Int.channels() = listOf(this shr 16 and 255, this shr 8 and 255, this and 255)
    private val graded = PhotoLook.entries.filter { it.table != null }

    @Test fun onlyTheOriginalIsLeftAlone() {
        assertNull(PhotoLook.ORIGINAL.table)
        assertEquals(PhotoLook.entries.size - 1, graded.size)
        val skin = rgb(205, 150, 120)
        assertEquals("every look is its own", graded.size, graded.map { it.table!!.grade(skin) }.toSet().size)
    }

    @Test fun lightStaysInOrderAndGreyStaysNearlyGrey() {
        for (look in graded) {
            val greys = (0..255).map { look.table!!.grade(rgb(it, it, it)).channels() }
            greys.zipWithNext { darker, lighter -> for (at in 0..2) assertTrue("$look banded at $darker", lighter[at] >= darker[at] - 1) }
            assertTrue("$look keeps its range", greys.last().average() - greys.first().average() > 190)
            assertTrue("$look tints without staining", greys.all { it.max() - it.min() <= 34 })
            assertTrue("$look leaves black and white clean", (greys.first() + greys.last()).chunked(3).all { it.max() - it.min() <= 2 })
        }
    }

    @Test fun blackAndWhiteHasNoColour() {
        for (look in listOf(PhotoLook.MONO, PhotoLook.NOIR)) for (pixel in listOf(rgb(255, 0, 0), rgb(12, 200, 90), rgb(40, 80, 255)))
            assertEquals("$look", 1, look.table!!.grade(pixel).channels().toSet().size)
    }

    @Test fun aPictureIsGradedInPlaceInPartsAndKeepsItsAlpha() {
        val picture = IntArray(4096) { rgb(it % 256, it / 16, 255 - it % 256, if (it % 2 == 0) 255 else 0) }
        val table = PhotoLook.CINEMA.table!!
        val whole = picture.copyOf().also { table.grade(it) }
        val parts = picture.copyOf().also { table.grade(it, 0, 1000); table.grade(it, 1000, 4096) }
        assertArrayEquals(whole, parts)
        assertTrue(whole.indices.all { whole[it] ushr 24 == picture[it] ushr 24 })
        assertEquals(table.grade(picture[77]), whole[77])
    }
}
