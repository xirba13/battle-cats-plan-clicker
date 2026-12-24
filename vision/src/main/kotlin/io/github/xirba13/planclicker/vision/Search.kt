package io.github.xirba13.planclicker.vision

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Where a smaller picture fits best, by its top left corner, and how well: 1 is a perfect match. */
internal class Place(val x: Int, val y: Int, val score: Double)

internal fun Grey.best(part: Grey, columns: IntRange = 0..width - part.width, rows: IntRange = 0..height - part.height): Place {
    var best = Place(0, 0, -1.0)
    compare(part, columns, rows) { x, y, score -> if (score > best.score) best = Place(x, y, score) }
    return best
}

/** The columns of the [count] best places that score [least] or more. Neighbours of a better one don't count. */
internal fun Grey.candidates(part: Grey, rows: IntRange, least: Double, count: Int): List<Int> {
    val scores = DoubleArray(max(0, width - part.width + 1))
    compare(part, scores.indices, rows) { x, _, score -> scores[x] = max(scores[x], score) }
    val found = mutableListOf<Int>()
    while (found.size < count) {
        val x = scores.indices.maxByOrNull { scores[it] }?.takeIf { scores[it] >= least } ?: break
        found += x
        scores.fill(0.0, max(0, x - 2), min(scores.size, x + 3))
    }
    return found
}

/**
 * Tells [result] how well [part] fits at every place whose top left corner is in [columns] and [rows]. Neither
 * brightness nor contrast count. It's the correlation coefficient, which OpenCV calls TM_CCOEFF_NORMED.
 */
private inline fun Grey.compare(part: Grey, columns: IntRange, rows: IntRange, result: (x: Int, y: Int, score: Double) -> Unit) {
    if (columns.isEmpty() || rows.isEmpty()) return
    val size = (part.width * part.height).toLong()
    val partSum = part.pixels.sumOf { (it.toInt() and 0xFF).toLong() }
    val partSpread = size * part.pixels.sumOf { (it.toInt() and 0xFF).let { v -> (v * v).toLong() } } - partSum * partSum
    // Of the pixels that the part would cover in each column, so that only the products have to be worked out anew.
    val sums = IntArray(columns.last - columns.first + part.width)
    val squares = IntArray(sums.size)
    for (row in rows.first until rows.first + part.height) count(row, columns.first, 1, sums, squares)
    for (y in rows) {
        if (y > rows.first) {
            count(y - 1, columns.first, -1, sums, squares)
            count(y - 1 + part.height, columns.first, 1, sums, squares)
        }
        var sum = 0
        var square = 0
        for (i in 0 until part.width - 1) {
            sum += sums[i]
            square += squares[i]
        }
        for (x in columns) {
            val first = x - columns.first
            sum += sums[first + part.width - 1]
            square += squares[first + part.width - 1]
            var products = 0
            for (row in 0 until part.height) products += product(part.pixels, row * part.width, pixels, (y + row) * width + x, part.width)
            val spread = size * square - sum.toLong() * sum
            // A place all in one colour fits nothing.
            result(x, y, if (spread == 0L) 0.0 else (size * products - partSum * sum) / sqrt(partSpread.toDouble() * spread))
            sum -= sums[first]
            square -= squares[first]
        }
    }
}

private fun Grey.count(row: Int, left: Int, times: Int, sums: IntArray, squares: IntArray) {
    val from = row * width + left
    for (i in sums.indices) {
        val value = pixels[from + i].toInt() and 0xFF
        sums[i] += times * value
        squares[i] += times * value * value
    }
}

/** Nearly all the work is done here. Android's compiler can take several pixels at a time, but only in simple loops. */
private fun product(a: ByteArray, aFrom: Int, b: ByteArray, bFrom: Int, count: Int): Int {
    var sum = 0
    for (i in 0 until count) sum += (a[aFrom + i].toInt() and 0xFF) * (b[bFrom + i].toInt() and 0xFF)
    return sum
}

/** Pixels that touch, also at a corner, and the middle of all of them. */
internal class Blob(val x: Int, val y: Int, val width: Int, val height: Int, val area: Int, val centreX: Double, val centreY: Double)

/** The groups that the true ones in [mask] form, which is [width] wide. */
internal fun blobs(mask: BooleanArray, width: Int): List<Blob> {
    val height = mask.size / width
    val free = mask.copyOf() // not in any group yet
    val group = IntArray(mask.size)
    val found = mutableListOf<Blob>()
    for (start in mask.indices) {
        if (!free[start]) continue
        free[start] = false
        group[0] = start
        var size = 1
        var left = width
        var right = 0
        var top = height
        var bottom = 0
        var sumX = 0L
        var sumY = 0L
        var next = 0
        while (next < size) {
            val x = group[next] % width
            val y = group[next++] / width
            left = min(left, x)
            right = max(right, x)
            top = min(top, y)
            bottom = max(bottom, y)
            sumX += x
            sumY += y
            for (row in max(0, y - 1)..min(height - 1, y + 1)) for (column in max(0, x - 1)..min(width - 1, x + 1)) {
                val neighbour = row * width + column
                if (!free[neighbour]) continue
                free[neighbour] = false
                group[size++] = neighbour
            }
        }
        found += Blob(left, top, right - left + 1, bottom - top + 1, size, sumX.toDouble() / size, sumY.toDouble() / size)
    }
    return found
}
