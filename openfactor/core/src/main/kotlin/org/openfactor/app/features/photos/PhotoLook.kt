package org.openfactor.app

import kotlin.math.pow

/** How a shared photo is graded. Each is a colour table worked out once: the same photo comes out the same on every phone. */
enum class PhotoLook(val label: String, private val grade: Grade?) {
    ORIGINAL("Original", null),
    /** Print film: lifted blacks, soft shoulders, a little green in the shadows and warmth in the skin. */
    FILM("Film", Grade(contrast = 1.08, black = .045, white = .965, saturation = .86, shadows = Tint(-.012, .014, .004), lights = Tint(.028, .008, -.03))),
    /** The last hour of sun. */
    GOLDEN("Golden", Grade(contrast = 1.06, black = .02, white = .985, saturation = 1.04, shadows = Tint(.02, -.002, -.022), lights = Tint(.05, .018, -.075))),
    /** Skin against steel, as in the cinema: teal below, orange above. */
    CINEMA("Cinema", Grade(contrast = 1.2, black = .012, white = .985, saturation = .9, shadows = Tint(-.066, .016, .05), lights = Tint(.056, .006, -.056))),
    /** Cold light on iron. */
    STEEL("Steel", Grade(contrast = 1.24, black = .018, white = .98, saturation = .52, shadows = Tint(-.022, -.002, .03), lights = Tint(-.02, .004, .022))),
    /** A picture that has been on a wall for years. */
    FADED("Faded", Grade(contrast = .9, black = .1, white = .94, saturation = .7, shadows = Tint(.004, .0, .026), lights = Tint(.026, .004, -.012))),
    MONO("Mono", Grade(contrast = 1.12, black = .03, white = .975, saturation = 0.0)),
    /** One lamp and nothing else. */
    NOIR("Noir", Grade(contrast = 1.7, black = .0, white = 1.0, saturation = 0.0, gamma = 1.18));

    val table: ColourTable? by lazy(LazyThreadSafetyMode.PUBLICATION) { grade?.let { ColourTable(it::of) } }
}

/** Added to red, green and blue, most where its half of the picture is. */
private data class Tint(val red: Double, val green: Double, val blue: Double)

private val Neutral = Tint(.0, .0, .0)

private data class Grade(
    val contrast: Double, val black: Double, val white: Double, val saturation: Double,
    val shadows: Tint = Neutral, val lights: Tint = Neutral, val gamma: Double = 1.0,
) {
    /** Around a middle grey, with a shoulder and a toe instead of a hard end. */
    private fun curve(value: Double): Double {
        val x = value.coerceIn(.0, 1.0).pow(gamma)
        return if (x < PIVOT) PIVOT * (x / PIVOT).pow(contrast) else 1 - (1 - PIVOT) * ((1 - x) / (1 - PIVOT)).pow(contrast)
    }

    fun of(red: Double, green: Double, blue: Double): DoubleArray {
        val light = RED * red + GREEN * green + BLUE * blue
        // Tone follows the light and the colour stays with it, so contrast does not turn skin orange.
        val toned = curve(light)
        val lights = toned * toned * (3 - 2 * toned)
        val shadows = 1 - lights
        fun channel(value: Double, low: Double, high: Double): Double {
            val coloured = (curve(value) + (value - light + toned)) / 2
            val mixed = toned + (coloured - toned) * saturation
            // Pure black and pure white take no tint: a tinted white looks like a mistake.
            val tint = (low * shadows + high * lights) * 4 * toned * (1 - toned)
            return (black + (mixed + tint).coerceIn(.0, 1.0) * (white - black)).coerceIn(.0, 1.0)
        }
        return doubleArrayOf(channel(red, this.shadows.red, this.lights.red), channel(green, this.shadows.green, this.lights.green), channel(blue, this.shadows.blue, this.lights.blue))
    }

    private companion object { const val PIVOT = .45; const val RED = .2126; const val GREEN = .7152; const val BLUE = .0722 }
}

/** A three-dimensional look-up table, [SIZE] steps a side, read between its points. */
class ColourTable internal constructor(of: (Double, Double, Double) -> DoubleArray) {
    private val points = FloatArray(SIZE * SIZE * SIZE * 3).also { table ->
        var at = 0
        for (red in 0 until SIZE) for (green in 0 until SIZE) for (blue in 0 until SIZE)
            for (value in of(red / LAST, green / LAST, blue / LAST)) table[at++] = (value * 255).toFloat()
    }

    /** Grades [pixels] in place, from [from] until [until], so several workers can share one picture. The alpha stays. */
    fun grade(pixels: IntArray, from: Int = 0, until: Int = pixels.size) {
        for (index in from until until) pixels[index] = grade(pixels[index])
    }

    fun grade(pixel: Int): Int {
        val red = pixel shr 16 and 0xFF
        val green = pixel shr 8 and 0xFF
        val blue = pixel and 0xFF
        val r = BASE[red]; val g = BASE[green]; val b = BASE[blue]
        val fr = PART[red]; val fg = PART[green]; val fb = PART[blue]
        var graded = pixel and ALPHA
        val corner = ((r * SIZE + g) * SIZE + b) * 3
        for (channel in 0..2) {
            val at = corner + channel
            val near = mix(mix(points[at], points[at + 3], fb), mix(points[at + GREEN_STEP], points[at + GREEN_STEP + 3], fb), fg)
            val far = mix(mix(points[at + RED_STEP], points[at + RED_STEP + 3], fb), mix(points[at + RED_STEP + GREEN_STEP], points[at + RED_STEP + GREEN_STEP + 3], fb), fg)
            graded = graded or ((mix(near, far, fr) + .5f).toInt().coerceIn(0, 255) shl (16 - 8 * channel))
        }
        return graded
    }

    private fun mix(from: Float, to: Float, part: Float) = from + (to - from) * part

    private companion object {
        const val SIZE = 33
        const val LAST = (SIZE - 1).toDouble()
        const val GREEN_STEP = SIZE * 3
        const val RED_STEP = SIZE * SIZE * 3
        const val ALPHA = 0xFF shl 24
        /** The last point has no neighbour, so white is the far end of the last step. */
        val BASE = IntArray(256) { (it / 255.0 * LAST).toInt().coerceAtMost(SIZE - 2) }
        val PART = FloatArray(256) { (it / 255.0 * LAST - BASE[it]).toFloat() }
    }
}
