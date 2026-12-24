package io.github.xirba13.planclicker.vision

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The screen as if it were [HEIGHT] px high. Only the parts asked for are worked out: all of it would take longer than
 * everything else that the reader does.
 */
internal class Scaled(private val picture: Picture) {
    val width = (picture.width * HEIGHT.toDouble() / picture.height).roundToInt()

    private val quarter = Grey(width / 4, HEIGHT / 4)
    private val hasRow = BooleanArray(quarter.height)

    /** The whole width in grey at a quarter of the size, of which only [rows] can be used. */
    fun quarter(rows: IntRange): Grey {
        val missing = rows.filterNot { hasRow[it] }
        if (missing.isNotEmpty()) {
            val first = missing.first()
            quarter.put(0, first, grey(0, first, quarter.width, missing.last() + 1 - first, size = 4))
            hasRow.fill(true, first, missing.last() + 1)
        }
        return quarter
    }

    /** A part in grey. Each of its pixels is as big as [size] px of the scaled screen, also in [left] and [top]. */
    fun grey(left: Int, top: Int, width: Int, height: Int, size: Int = 1) = Grey(
        width, height,
        // What the eye sees of each colour, in 1/32768, as OpenCV does it.
        averages(left, top, width, height, size) { (red(it) * 9798 + green(it) * 19235 + blue(it) * 3735 + 16384) shr 15 },
    )

    fun pixels(columns: IntRange, rows: IntRange): Pixels {
        val left = columns.first.coerceIn(0, width)
        val top = rows.first.coerceIn(0, HEIGHT)
        val w = (columns.last + 1).coerceIn(left, width) - left
        val h = (rows.last + 1).coerceIn(top, HEIGHT) - top
        return Pixels(w, h, averages(left, top, w, h, 1, ::red), averages(left, top, w, h, 1, ::green), averages(left, top, w, h, 1, ::blue))
    }

    /** The average [value] of the real pixels that each pixel of a part covers. One at its edge counts in part. */
    private inline fun averages(left: Int, top: Int, width: Int, height: Int, size: Int, value: (Int) -> Int): ByteArray {
        val result = ByteArray(width * height)
        if (result.isEmpty()) return result
        // Where the columns and rows begin on the real screen, in 1/256 px.
        val xs = IntArray(width + 1) { ((left + it) * size * 256.0 * picture.width / this.width).roundToInt() }
        val ys = IntArray(height + 1) { ((top + it) * size * 256.0 * picture.height / HEIGHT).roundToInt() }
        val line = IntArray(width)
        var lineRow = -1
        val sums = FloatArray(width)
        for (y in 0 until height) {
            sums.fill(0f)
            var from = ys[y]
            while (from < ys[y + 1]) {
                val row = from shr 8
                val to = min((row + 1) shl 8, ys[y + 1])
                // A row across an edge is needed twice.
                if (row != lineRow) shrink(row, xs, line, value)
                lineRow = row
                val share = (to - from).toFloat()
                for (x in 0 until width) sums[x] += line[x] * share
                from = to
            }
            val tall = (ys[y + 1] - ys[y]).toFloat()
            for (x in 0 until width) result[y * width + x] = (sums[x] / (tall * (xs[x + 1] - xs[x])) + 0.5f).toInt().toByte()
        }
        return result
    }

    /** Sums up what lies between every two of [edges] in one [row], in 1/256 px. */
    private inline fun shrink(row: Int, edges: IntArray, sums: IntArray, value: (Int) -> Int) {
        val end = (row + 1) * picture.width
        val pixels = picture.pixels
        var column = edges[0] shr 8
        var at = row * picture.width + column
        var pixel = value(pixels[at])
        var before = 0 // of all the whole pixels so far
        var last = (edges[0] and 255) * pixel
        for (i in sums.indices) {
            val edge = edges[i + 1]
            while (column < edge shr 8) {
                before += pixel
                column++
                if (++at < end) pixel = value(pixels[at])
            }
            val now = (before shl 8) + (edge and 255) * pixel
            sums[i] = now - last
            last = now
        }
    }

    companion object {
        const val HEIGHT = 900

        private fun red(pixel: Int) = pixel and 0xFF
        private fun green(pixel: Int) = pixel shr 8 and 0xFF
        private fun blue(pixel: Int) = pixel shr 16 and 0xFF
    }
}
