package io.github.xirba13.planclicker.vision

import java.io.File
import kotlin.math.roundToInt
import nu.pattern.OpenCV
import org.junit.Assume.assumeTrue
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfByte
import org.opencv.core.Size
import org.opencv.imgcodecs.Imgcodecs
import org.opencv.imgproc.Imgproc

/** Opens and changes pictures on a PC with OpenCV. The app itself doesn't have it: it's far too big for that. */
object Pictures {
    init {
        OpenCV.loadLocally()
    }

    val references = References()

    /** Not with imread: that can't open every path on Windows. */
    fun open(file: File): Picture = Imgcodecs.imdecode(MatOfByte(*file.readBytes()), Imgcodecs.IMREAD_COLOR).toPicture()

    fun Picture.scaledTo(height: Int): Picture {
        if (height == this.height) return this
        val size = Size((width * height.toDouble() / this.height).roundToInt().toDouble(), height.toDouble())
        val scaled = Mat()
        Imgproc.resize(toMat(), scaled, size, 0.0, 0.0, if (height < this.height) Imgproc.INTER_AREA else Imgproc.INTER_LINEAR)
        return scaled.toPicture()
    }

    /** OpenCV has blue first. */
    fun Mat.toPicture(): Picture {
        val bytes = ByteArray(rows() * cols() * 3).also { get(0, 0, it) }
        fun byte(i: Int) = bytes[i].toInt() and 0xFF
        return Picture(cols(), rows(), IntArray(rows() * cols()) { byte(it * 3 + 2) or (byte(it * 3 + 1) shl 8) or (byte(it * 3) shl 16) or (0xFF shl 24) })
    }

    fun Picture.toMat(): Mat {
        val bytes = ByteArray(pixels.size * 3) { (pixels[it / 3] shr (2 - it % 3) * 8).toByte() }
        return Mat(height, width, CvType.CV_8UC3).also { it.put(0, 0, bytes) }
    }

    /** The path in an environment variable. Without it, the test that needs it is skipped. */
    fun path(variable: String): File {
        val path = System.getenv(variable)
        assumeTrue("$variable is not set", path != null)
        return File(path!!)
    }
}
