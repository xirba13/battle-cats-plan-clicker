package io.github.xirba13.planclicker.vision

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import kotlin.math.abs

// Only for pictures in grey with 8 bits per pixel, like all in the `reference` folder. Java and Android have nothing in
// common that opens a PNG file, and this way the tests on a PC read them exactly as the app does.

private const val SIGNATURE = -0x76afb1b8f2f5e5f6L // 89 50 4E 47 0D 0A 1A 0A

internal fun Grey.toPng(): ByteArray {
    val rows = ByteArrayOutputStream()
    DeflaterOutputStream(rows).use {
        for (y in 0 until height) {
            it.write(0) // not filtered
            it.write(pixels, y * width, width)
        }
    }
    val file = ByteArrayOutputStream()
    val out = DataOutputStream(file)
    fun chunk(type: String, data: ByteArray) {
        val content = type.toByteArray() + data
        out.writeInt(data.size)
        out.write(content)
        out.writeInt(CRC32().apply { update(content) }.value.toInt())
    }
    out.writeLong(SIGNATURE)
    chunk("IHDR", ByteBuffer.allocate(13).putInt(width).putInt(height).put(8).array()) // 8 bits, the rest are zeros
    chunk("IDAT", rows.toByteArray())
    chunk("IEND", ByteArray(0))
    return file.toByteArray()
}

internal fun greyFromPng(png: ByteArray): Grey {
    val file = ByteBuffer.wrap(png)
    require(file.long == SIGNATURE) { "not a PNG file" }
    var picture: Grey? = null
    val packed = ByteArrayOutputStream()
    while (file.hasRemaining()) {
        val length = file.int
        val type = String(png, file.position(), 4)
        val data = file.position() + 4
        when (type) {
            "IHDR" -> {
                file.position(data)
                picture = Grey(file.int, file.int)
                require(file.get().toInt() == 8 && List(4) { file.get().toInt() }.all { it == 0 }) { "not in grey with 8 bits, or interlaced" }
            }
            "IDAT" -> packed.write(png, data, length)
        }
        file.position(data + length + 4)
    }
    val rows = InflaterInputStream(packed.toByteArray().inputStream()).use { it.readBytes() }
    return checkNotNull(picture).also { it.unfilter(rows) }
}

/** Every row begins with how its pixels were guessed from their neighbours, and has only the differences. */
private fun Grey.unfilter(rows: ByteArray) {
    for (y in 0 until height) {
        val start = y * (width + 1)
        for (x in 0 until width) {
            val left = if (x > 0) this[x - 1, y] else 0
            val up = if (y > 0) this[x, y - 1] else 0
            val corner = if (x > 0 && y > 0) this[x - 1, y - 1] else 0
            val guess = when (val filter = rows[start].toInt()) {
                0 -> 0
                1 -> left
                2 -> up
                3 -> (left + up) / 2
                4 -> listOf(left, up, corner).minBy { abs(left + up - corner - it) }
                else -> error("filter $filter")
            }
            pixels[y * width + x] = (rows[start + 1 + x] + guess).toByte()
        }
    }
}
