package io.github.xirba13.planclicker.vision

import io.github.xirba13.planclicker.vision.Pictures.toMat
import java.util.Random
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc

/** The reader's thresholds were measured with OpenCV, so what replaces it has to come to the same results. */
class LikeOpenCvTest {
    private val random = Random(5)
    private val marks = Pictures.references.marks.values

    private fun Grey.toMat() = Mat(height, width, CvType.CV_8UC1).also { it.put(0, 0, pixels) }
    private fun Mat.bytes() = ByteArray(rows() * cols()).also { get(0, 0, it) }

    /** Soft shapes in all colours, as a game has them. Pure noise would hide mistakes once it's made smaller. */
    private fun picture(width: Int, height: Int): Picture {
        val (a, b, c) = List(3) { DoubleArray(6) { random.nextDouble() } }
        fun wave(k: DoubleArray, x: Int, y: Int) =
            (127 + 80 * kotlin.math.sin(x * k[0] / 3 + k[1] * 9) * kotlin.math.cos(y * k[2] / 3 + k[3]) + 40 * kotlin.math.sin((x + y) * k[4] / 20) + random.nextInt(8)).roundToInt().coerceIn(0, 255)
        return Picture(width, height, IntArray(width * height) { (it % width to it / width).let { (x, y) -> wave(a, x, y) or (wave(b, x, y) shl 8) or (wave(c, x, y) shl 16) } })
    }

    private fun assertClose(message: String, expected: ByteArray, actual: ByteArray, most: Int) {
        assertEquals(message, expected.size, actual.size)
        val off = expected.indices.maxOf { abs((expected[it].toInt() and 0xFF) - (actual[it].toInt() and 0xFF)) }
        assertTrue("$message: $off off", off <= most)
    }

    @Test
    fun `scales the screen`() {
        for ((width, height) in listOf(1600 to 900, 1280 to 720, 2340 to 1080, 2408 to 1080, 2000 to 1200, 3200 to 1440, 1838 to 1034)) {
            val picture = picture(width, height)
            val shown = Scaled(picture)
            val scaled = Mat()
            Imgproc.resize(picture.toMat(), scaled, Size((width * 900.0 / height).roundToInt().toDouble(), 900.0), 0.0, 0.0, Imgproc.INTER_AREA)
            assertEquals(scaled.cols(), shown.width)
            val grey = Mat().also { Imgproc.cvtColor(scaled, it, Imgproc.COLOR_BGR2GRAY) }
            for ((x, y, w, h) in listOf(listOf(0, 0, 300, 60), listOf(shown.width - 333, 700, 333, 200), listOf(501, 333, 77, 1))) {
                val part = Rect(x, y, w, h)
                assertClose("grey of $width x $height at $part", grey.submat(part).clone().bytes(), shown.grey(x, y, w, h).pixels, 1)
                val pixels = shown.pixels(x until x + w, y until y + h)
                val planes = mutableListOf<Mat>().also { Core.split(scaled.submat(part), it) }
                for ((i, colour) in listOf(pixels::blue, pixels::green, pixels::red).withIndex()) {
                    assertClose("colour $i of $width x $height at $part", planes[i].bytes(), ByteArray(w * h) { colour(it).toByte() }, 1)
                }
                for (size in listOf(2, 4)) {
                    val small = Mat()
                    Imgproc.resize(grey.submat(Rect(0, 0, shown.width / size * size, 900)), small, Size(shown.width / size.toDouble(), 900.0 / size).let { Size(it.width.toInt().toDouble(), it.height) }, 0.0, 0.0, Imgproc.INTER_AREA)
                    val place = Rect(x / size, y / size, w / size, maxOf(1, h / size))
                    assertClose("grey at 1/$size", small.submat(place).clone().bytes(), shown.grey(place.x, place.y, place.width, place.height, size).pixels, 1)
                }
            }
            val rows = shown.quarter(20..60).part(0, 20, shown.width / 4, 41)
            shown.quarter(50..100)
            assertArrayEquals("the same when asked again", rows.pixels, shown.quarter(20..60).part(0, 20, shown.width / 4, 41).pixels)
        }
    }

    @Test
    fun `finds a picture in another`() {
        for ((i, mark) in marks.withIndex()) {
            val part = if (i % 2 == 0) mark.full else mark.half
            // The mark itself, darker and with noise, among others and a part all in one colour.
            val around = Grey(part.width + 60, part.height + 40).also { random.nextBytes(it.pixels) }
            around.pixels.fill(90, 0, around.pixels.size / 3)
            val (x, y) = random.nextInt(60) to random.nextInt(40)
            around.put(x, y, Grey(part.width, part.height, ByteArray(part.pixels.size) { ((part.pixels[it].toInt() and 0xFF) / 2 + random.nextInt(30)).toByte() }))
            val scores = Mat().also { Imgproc.matchTemplate(around.toMat(), part.toMat(), it, Imgproc.TM_CCOEFF_NORMED) }
            val best = around.best(part)
            assertEquals("mark $i", x to y, best.x to best.y)
            for (row in 0..40) for (column in 0..60) {
                val place = around.best(part, column..column, row..row)
                assertEquals("mark $i at $column, $row", scores.get(row, column)[0], place.score, 1e-3)
            }
            assertEquals("another part of the picture", Core.minMaxLoc(scores.submat(Rect(5, 7, 40, 20))).maxVal, around.best(part, 5..44, 7..26).score, 1e-3)
        }
    }

    @Test
    fun `groups pixels`() {
        for (share in listOf(0.02, 0.2, 0.4, 0.6, 0.95)) {
            val mask = BooleanArray(605 * 95) { random.nextDouble() < share }
            val (labels, stats, centres) = List(3) { Mat() }
            val picture = Mat(95, 605, CvType.CV_8UC1).also { it.put(0, 0, ByteArray(mask.size) { i -> if (mask[i]) 1 else 0 }) }
            val n = Imgproc.connectedComponentsWithStats(picture, labels, stats, centres, 8)
            val expected = (1 until n).map { i -> (0..4).map { stats.get(i, it)[0] } + (0..1).map { centres.get(i, it)[0] } }
            val found = blobs(mask, 605).map { listOf(it.x, it.y, it.width, it.height, it.area).map(Int::toDouble) + it.centreX + it.centreY }
            val order = compareBy<List<Double>>({ it[0] }, { it[1] }, { it[2] }, { it[3] }, { it[4] }, { it[5] })
            assertEquals("share $share", expected.sortedWith(order), found.sortedWith(order))
        }
        assertEquals(0, blobs(BooleanArray(600), 60).size)
    }

    @Test
    fun `opens and writes PNG files`() {
        for (mark in marks) {
            val ours = Imgcodecs.imdecode(MatOfByte(*mark.full.toPng()), Imgcodecs.IMREAD_UNCHANGED)
            assertEquals(CvType.CV_8UC1, ours.type())
            assertArrayEquals(mark.full.pixels, ours.bytes())
            assertArrayEquals(mark.full.pixels, greyFromPng(mark.full.toPng()).pixels)
            // The names that users have confirmed so far were written by OpenCV, with all kinds of filters.
            val theirs = MatOfByte().also { Imgcodecs.imencode(".png", mark.full.toMat(), it) }.toArray()
            assertArrayEquals(mark.full.pixels, greyFromPng(theirs).pixels)
        }
    }
}
