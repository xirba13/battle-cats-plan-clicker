package io.github.xirba13.planclicker.vision

/**
 * A picture in colour, row by row. Every number is a pixel the way Android captures the screen: red in the lowest 8
 * bits, then green, blue and opacity.
 */
class Picture(val width: Int, val height: Int, val pixels: IntArray = IntArray(width * height))

/** A picture in grey, row by row, from 0 for black to 255 for white. */
class Grey(val width: Int, val height: Int, val pixels: ByteArray = ByteArray(width * height)) {
    init {
        require(pixels.size == width * height)
    }

    operator fun get(x: Int, y: Int) = pixels[y * width + x].toInt() and 0xFF

    fun part(left: Int, top: Int, width: Int, height: Int) = Grey(width, height).also { it.put(0, 0, this, left, top) }

    /** Copies as much of [other] as fits here, from its pixel at [left], [top] on. */
    fun put(x: Int, y: Int, other: Grey, left: Int = 0, top: Int = 0) {
        for (row in 0 until minOf(height - y, other.height - top)) {
            val from = (top + row) * other.width + left
            other.pixels.copyInto(pixels, (y + row) * width + x, from, from + minOf(width - x, other.width - left))
        }
    }

    /** Several [times] smaller, each pixel being the average of a square. What doesn't fill a square is left out. */
    fun shrunk(times: Int) = Grey(width / times, height / times).also { small ->
        for (y in 0 until small.height) for (x in 0 until small.width) {
            var sum = 0
            for (row in y * times until (y + 1) * times) for (column in x * times until (x + 1) * times) sum += this[column, row]
            small.pixels[y * small.width + x] = ((sum + times * times / 2) / (times * times)).toByte()
        }
    }
}

/** The colours of a part of the screen, which is cut off at its edges. The pixels are counted row by row. */
internal class Pixels(val width: Int, val height: Int, private val reds: ByteArray, private val greens: ByteArray, private val blues: ByteArray) {
    val size get() = reds.size

    fun red(i: Int) = reds[i].toInt() and 0xFF
    fun green(i: Int) = greens[i].toInt() and 0xFF
    fun blue(i: Int) = blues[i].toInt() and 0xFF
    fun brightest(i: Int) = maxOf(red(i), green(i), blue(i))
    fun darkest(i: Int) = minOf(red(i), green(i), blue(i))

    inline fun share(test: Pixels.(i: Int) -> Boolean): Double {
        var count = 0
        for (i in 0 until size) if (test(i)) count++
        return if (count == 0) 0.0 else count.toDouble() / size
    }

    fun toPicture() = Picture(width, height, IntArray(size) { red(it) or (green(it) shl 8) or (blue(it) shl 16) or (0xFF shl 24) })
}
