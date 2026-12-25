package org.openfactor.app

import com.google.zxing.BarcodeFormat
import com.google.zxing.oned.EAN13Writer
import com.google.zxing.oned.EAN8Writer
import com.google.zxing.oned.UPCAWriter
import java.util.Random
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Camera pictures drawn here instead of taken: upright 960 × 1280, the size the scanner asks a phone for. */
class BarcodeDecoderTest {
    private val decoder = BarcodeDecoder()

    /** Bars [moduleWidth] pixels each in the middle of a grey page, tilted, lit, blurred and grainy as asked. */
    private fun picture(code: String, format: BarcodeFormat = BarcodeFormat.EAN_13, moduleWidth: Double = 4.0, tilt: Double = 0.0,
        dark: Int = 40, light: Int = 200, grain: Int = 0, blur: Int = 0, sideways: Boolean = false) =
        sharp(code, format, moduleWidth, tilt, dark, light, sideways).blurred(blur).grainy(grain)

    private fun sharp(code: String, format: BarcodeFormat = BarcodeFormat.EAN_13, moduleWidth: Double = 4.0, tilt: Double = 0.0,
        dark: Int = 40, light: Int = 200, sideways: Boolean = false): Array<IntArray> {
        val bars = when (format) {
            BarcodeFormat.EAN_8 -> EAN8Writer().encode(code, format, 1, 1)
            BarcodeFormat.UPC_A -> UPCAWriter().encode(code, format, 1, 1)
            else -> EAN13Writer().encode(code, format, 1, 1)
        }
        val width = 960; val height = 1280
        val angle = Math.toRadians(tilt + if (sideways) 90.0 else 0.0)
        val cos = cos(angle); val sin = sin(angle)
        return Array(height) { y ->
            IntArray(width) { x ->
                // Four samples a pixel: a lens never sees a bar edge land exactly on the grid. A plain loop, as there are millions.
                var ink = 0
                for (sample in 0 until 4) {
                    val dx = x + (sample % 2) * .5 - width / 2.0; val dy = y + (sample / 2) * .5 - height / 2.0
                    if (kotlin.math.abs(-dx * sin + dy * cos) >= 150) continue
                    val module = Math.floor((dx * cos + dy * sin) / moduleWidth + bars.width / 2.0).toInt()
                    if (module in 0 until bars.width && bars[module, 0]) ink++
                }
                light - (light - dark) * ink / 4
            }
        }
    }

    /** Each pixel becomes the average of [blur] neighbours either side: a window that slides along the row. */
    private fun Array<IntArray>.blurred(blur: Int) = if (blur == 0) this else Array(size) { y ->
        val row = this[y]
        var sum = (-blur..blur).sumOf { row[it.coerceIn(row.indices)] }
        IntArray(row.size) { x ->
            if (x > 0) sum += row[minOf(x + blur, row.lastIndex)] - row[maxOf(x - blur - 1, 0)]
            sum / (2 * blur + 1)
        }
    }

    /** One roll of the dice a pixel, kept: every picture of a strength has the same grain. */
    private val grains = HashMap<Int, IntArray>()

    private fun Array<IntArray>.grainy(grain: Int): Array<IntArray> {
        if (grain == 0) return this
        val width = this[0].size
        val dice = grains.getOrPut(grain) { Random(7).let { random -> IntArray(size * width) { random.nextInt(2 * grain + 1) - grain } } }
        return Array(size) { y -> val row = this[y]; IntArray(width) { x -> (row[x] + dice[y * width + x]).coerceIn(0, 255) } }
    }

    /** The same picture as a sensor mounted at [rotation] writes it, with padding at the end of each row. */
    private fun Array<IntArray>.sensor(rotation: Int): GreyFrame {
        val upWide = this[0].size; val upHigh = size
        val width = if (rotation % 180 == 0) upWide else upHigh
        val height = if (rotation % 180 == 0) upHigh else upWide
        val stride = width + 32
        val pixels = ByteArray(stride * height)
        for (y in 0 until upHigh) for (x in 0 until upWide) {
            val at = when (rotation) {
                90 -> (height - 1 - x) * stride + y
                180 -> (height - 1 - y) * stride + width - 1 - x
                270 -> x * stride + width - 1 - y
                else -> y * stride + x
            }
            pixels[at] = this[y][x].toByte()
        }
        return GreyFrame(pixels, stride, width, height, rotation)
    }

    private fun read(picture: Array<IntArray>, rotation: Int = 90, sideways: Boolean = false) = decoder.read(picture.sensor(rotation), sideways)

    @Test fun readsAPackWhicheverWayTheSensorIsMounted() {
        val picture = picture("8901058000290")
        for (rotation in listOf(0, 90, 180, 270)) assertEquals("$rotation", "8901058000290", read(picture, rotation))
    }

    @Test fun readsEveryRetailKind() {
        assertEquals("8901491100519", read(picture("8901491100519")))
        assertEquals("96385074", read(picture("96385074", BarcodeFormat.EAN_8, 6.0)))
        assertEquals("036000291452", read(picture("036000291452", BarcodeFormat.UPC_A)))
    }

    @Test fun readsATiltedDimBlurredOrGrainyPicture() {
        val code = "8904083302483"
        for (tilt in listOf(-12.0, -5.0, 5.0, 12.0)) assertEquals("tilt $tilt", code, read(picture(code, tilt = tilt)))
        assertEquals("dim", code, read(picture(code, dark = 30, light = 75)))
        for (blur in 1..2) assertEquals("blurred $blur", code, read(picture(code, blur = blur)))
        assertEquals("grainy", code, read(picture(code, grain = 25)))
        assertEquals("small", code, read(picture(code, moduleWidth = 2.2)))
    }

    /** A wrong food is worse than another moment of looking. */
    @Test fun aPictureTooBlurredToReadIsNotGuessed() {
        val codes = FoodCatalog.parsePackaged(java.io.File("src/main/assets/foods/packaged.tsv").readText()).map { it.barcode }.filter { it.length == 13 && Barcode.isValid(it) }
        var right = 0; var tried = 0; val wrong = ArrayList<String>()
        for ((index, code) in codes.filterIndexed { index, _ -> index % 300 == 0 }.withIndex()) {
            val sharp = sharp(code, moduleWidth = 2.4 + index % 5 * .6, tilt = index % 7 - 3.0)
            for (blur in 1..5) {
                val found = read(sharp.blurred(blur).grainy(12))
                tried++; if (found != null && Barcode.key(found) == Barcode.key(code)) right++ else if (found != null) wrong += "$code read as $found at blur $blur"
            }
        }
        println("Blurred barcodes: $right of $tried read, ${wrong.size} wrong")
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test fun aPackHeldSidewaysIsReadOnTheOtherLook() {
        val picture = picture("8901058000290", sideways = true)
        assertNull(read(picture))
        assertEquals("8901058000290", read(picture, sideways = true))
    }

    /** On a tall phone much of the picture's width is off screen; a pack there was not the one being pointed at. */
    @Test fun aPackOutsideTheScreenIsNotRead() {
        val picture = picture("8901058000290", moduleWidth = 6.0)
        assertEquals("8901058000290", read(picture))
        assertNull(decoder.read(picture.sensor(90), false, visible = .5f))
        assertEquals("8901058000290", decoder.read(picture("8901058000290", moduleWidth = 3.4).sensor(90), false, visible = .5f))
    }

    @Test fun anEmptyOrNoisyPictureIsNeverAFood() {
        val random = Random(3)
        repeat(12) { assertNull(read(Array(1280) { IntArray(960) { random.nextInt(256) } })) }
        assertNull(read(Array(1280) { IntArray(960) { 128 } }))
    }

    @Test fun aNumberCountsOnlyWhenSeenAgain() {
        val votes = ScanVotes()
        assertFalse(votes.agreed("8901058000290", 0)); assertFalse("another number starts over", votes.agreed("8901491100519", 50))
        assertTrue(votes.agreed("8901491100519", 100)); assertFalse("too long ago", votes.agreed("8901491100519", 5_000))
        val short = ScanVotes()
        assertFalse(short.agreed("96385074", 0)); assertFalse(short.agreed("96385074", 40)); assertTrue(short.agreed("96385074", 80))
    }

    @Test fun aFrameIsReadFastEnoughToFeelInstant() {
        val frame = picture("8901058000290", grain = 10).sensor(90)
        repeat(20) { decoder.read(frame, false) }
        val started = System.nanoTime()
        repeat(20) { decoder.read(frame, it % 2 == 0) }
        val average = (System.nanoTime() - started) / 20e6
        println("Barcode frame: %.1f ms".format(average))
        assertTrue("$average ms", average < 60)
    }
}
