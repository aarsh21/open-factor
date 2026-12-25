package org.openfactor.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoPlaceTest {
    private fun photo(width: Int, height: Int) = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(ImageBitmap::class.java)) { _, method, _ ->
        when (method.name) { "getWidth" -> width; "getHeight" -> height; else -> error(method.name) }
    } as ImageBitmap

    private fun PhotoPlace.fills(photo: ImageBitmap, width: Float, height: Float) = within(photo, width, height).let {
        assertTrue("$it", it.left <= .01f && it.top <= .01f && it.right >= width - .01f && it.bottom >= height - .01f)
    }

    @Test fun thePictureIsAlwaysFilledHoweverThePhotoIsPushed() {
        for ((w, h) in listOf(3000 to 1000, 1000 to 3000, 800 to 800)) {
            val photo = photo(w, h)
            var place = PhotoPlace()
            place.fills(photo, 360f, 640f)
            for (push in listOf(Offset(900f, 900f), Offset(-9000f, 40f), Offset(20f, -9000f))) for (zoom in listOf(1f, 1.7f, .2f, 30f)) {
                place = place.moved(photo, 360f, 640f, push, zoom)
                place.fills(photo, 360f, 640f)
                // The other shape shows the same photo without anyone moving it again.
                place.fills(photo, 360f, 450f)
                assertTrue(place.zoom in 1f..4f)
            }
        }
    }

    @Test fun aPhotoIsReadLargeEnoughToFillAndNeverLargerThanThereIsRoomFor() {
        assertEquals("a phone's photo, either way up", listOf(2560, 2560), listOf(sideToRead(4000, 3000), sideToRead(3000, 4000)))
        assertEquals("a small one is not made larger", 900, sideToRead(900, 600))
        for ((width, height) in listOf(12000 to 1920, 1080 to 24000, 20000 to 20000, 40000 to 300)) {
            val side = sideToRead(width, height)
            assertTrue("$width × $height at $side", side * kotlin.math.ceil(side.toDouble() * minOf(width, height) / maxOf(width, height)) <= LARGEST)
        }
        assertTrue("a panorama still fills most of a story by itself", sideToRead(12000, 1920) * 1920 / 12000 > 1300)
        assertTrue(sideToRead(-1, -1) > 0)
    }

    @Test fun aPhotoStandsWhereItWasPutAfterThePhoneIsTurned() {
        for (of in listOf("content://photo/1", null)) {
            val shown = SharePhoto().apply { place = PhotoPlace(2f, .3f, .7f); placed = of }
            val kept = with(SharePhoto.Saver) { androidx.compose.runtime.saveable.SaverScope { true }.save(shown) }!!
            val back = SharePhoto.Saver.restore(kept)!!
            assertEquals(shown.place to of, back.place to back.placed)
        }
    }

    @Test fun aClimbIsWhatIsDrawnAndNotWhatCameBeforeIt() {
        assertEquals(null, (listOf(40.0) + List(16) { 50.0 }).climb())
        assertEquals(null, listOf(40.0, 50.0).climb())
        assertEquals(List(15) { 40.0 } + 50.0, (List(20) { 40.0 } + 50.0).climb())
    }

    @Test fun aPhotoPushedPastItsEdgeComesBackAtOnce() {
        val photo = photo(3000, 1000)
        val atEdge = PhotoPlace().moved(photo, 360f, 640f, Offset(5000f, 0f), 1f)
        assertEquals(0f, atEdge.within(photo, 360f, 640f).left, .01f)
        assertEquals(-10f, atEdge.moved(photo, 360f, 640f, Offset(-10f, 0f), 1f).within(photo, 360f, 640f).left, .01f)
    }
}
