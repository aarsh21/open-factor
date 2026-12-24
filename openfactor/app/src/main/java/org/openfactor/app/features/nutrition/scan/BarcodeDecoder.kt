package org.openfactor.app

import com.google.zxing.BarcodeFormat
import com.google.zxing.DecodeHintType
import com.google.zxing.ReaderException
import com.google.zxing.common.BitArray
import com.google.zxing.oned.MultiFormatUPCEANReader
import com.google.zxing.oned.UPCEReader

/** One grey camera picture as the sensor wrote it; [rotation] clockwise degrees make it upright. */
internal class GreyFrame(val pixels: ByteArray, val rowStride: Int, val width: Int, val height: Int, val rotation: Int)

/**
 * Reads the retail barcodes printed on packs, entirely on the phone. Several lines are read across the bars and
 * have to agree: a wrong food is worse than another moment of looking. Not safe to share between threads.
 */
internal class BarcodeDecoder {
    private val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.EAN_13, BarcodeFormat.UPC_A, BarcodeFormat.EAN_8, BarcodeFormat.UPC_E))
    private val reader = MultiFormatUPCEANReader(hints)
    private var line = FloatArray(0)
    private var low = FloatArray(0)
    private var high = FloatArray(0)

    /**
     * [sideways] looks for a pack held a quarter turn round; callers alternate, so either way reads in a blink.
     * [visible] is the share of the picture's width that fits on the screen: nothing unseen is ever read.
     */
    fun read(frame: GreyFrame, sideways: Boolean, visible: Float = 1f): String? {
        val wide = if (frame.rotation % 180 == 0) frame.width else frame.height
        val tall = if (frame.rotation % 180 == 0) frame.height else frame.width
        // Only the middle of the picture, where the window on screen is: other packs on the shelf stay out of it.
        val across = (wide * visible * .96f).toInt()
        val down = minOf(tall, (wide * visible * .6f).toInt())
        val length = if (sideways) down else across
        val depth = if (sideways) across else down
        val alongStart = ((if (sideways) tall else wide) - length) / 2
        val depthStart = ((if (sideways) wide else tall) - depth) / 2
        if (line.size < length) line = FloatArray(length)
        val votes = HashMap<String, Int>()
        for (index in 1..LINES) {
            val at = depthStart + depth * index / (LINES + 1)
            // Three neighbours averaged: grain fades, bars do not.
            for (i in 0 until length) {
                var sum = 0
                for (side in -1..1) sum += if (sideways) frame.upright(at + side, alongStart + i) else frame.upright(alongStart + i, at + side)
                line[i] = sum / 3f
            }
            decode(bars(length) ?: continue)?.let { votes.merge(it, 1, Int::plus) }
        }
        val best = votes.maxByOrNull { it.value } ?: return null
        return best.key.takeIf { best.value >= AGREE && best.value * 4 >= votes.values.sum() * 3 }
    }

    private fun decode(row: BitArray): String? = once(row) ?: run { row.reverse(); once(row) }

    private fun once(row: BitArray): String? = try {
        val result = reader.decodeRow(0, row, hints)
        (if (result.barcodeFormat == BarcodeFormat.UPC_E) UPCEReader.convertUPCEtoUPCA(result.text) else result.text).takeIf(Barcode::isValid)
    } catch (_: ReaderException) { null } finally { reader.reset() }

    /**
     * Black where the line is darker than halfway between its darkest and lightest nearby. Blur spreads an edge to
     * both sides alike, so halfway stays where the edge was; drawn at twice the width it also keeps half pixels.
     */
    private fun bars(length: Int): BitArray? {
        val blocks = length / BLOCK + 1
        if (low.size < blocks) { low = FloatArray(blocks); high = FloatArray(blocks) }
        java.util.Arrays.fill(low, 255f); java.util.Arrays.fill(high, 0f)
        for (i in 0 until length) { val block = i / BLOCK; if (line[i] < low[block]) low[block] = line[i]; if (line[i] > high[block]) high[block] = line[i] }
        // Grain on plain paper is no bar: what counts must stand out against the strongest part of the line.
        val enough = maxOf(CONTRAST, .4f * (0 until blocks).maxOf { high[it] - low[it] })
        val row = BitArray(length * 2)
        var marks = 0
        for (i in 0 until length - 1) {
            val block = i / BLOCK
            var dark = 255f; var light = 0f
            for (near in maxOf(0, block - 1)..minOf(blocks - 1, block + 1)) { if (low[near] < dark) dark = low[near]; if (high[near] > light) light = high[near] }
            if (light - dark < enough) continue
            val middle = (dark + light) / 2
            if (line[i] < middle) { row.set(i * 2); marks++ }
            if ((line[i] + line[i + 1]) / 2 < middle) row.set(i * 2 + 1)
        }
        return row.takeIf { marks > 30 }
    }

    private fun GreyFrame.upright(x: Int, y: Int): Int = when (rotation) {
        90 -> pixels[(height - 1 - x) * rowStride + y]
        180 -> pixels[(height - 1 - y) * rowStride + width - 1 - x]
        270 -> pixels[x * rowStride + width - 1 - y]
        else -> pixels[y * rowStride + x]
    }.toInt() and 0xFF

    private companion object {
        const val LINES = 24
        const val AGREE = 3
        const val BLOCK = 24
        const val CONTRAST = 24f
    }
}

/** A blurred frame can read as a wrong number that still adds up, so a number counts once it is seen again. */
internal class ScanVotes {
    private data class Candidate(val code: String, val count: Int, val last: Long)
    private var candidate: Candidate? = null

    fun agreed(read: String, now: Long): Boolean {
        val prior = candidate?.takeIf { it.code == read && now >= it.last && now - it.last in 0L until 1_200L }
        val count = (prior?.count ?: 0) + 1
        val needed = if (read.length <= 8) 3 else 2
        candidate = if (count == needed) null else Candidate(read, count, now)
        return count == needed
    }
}
