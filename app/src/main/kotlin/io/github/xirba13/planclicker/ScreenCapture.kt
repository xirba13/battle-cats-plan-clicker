package io.github.xirba13.planclicker

import android.content.Context
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.view.Display
import androidx.core.graphics.createBitmap
import io.github.xirba13.planclicker.vision.Picture
import java.nio.ByteOrder
import java.nio.IntBuffer

/**
 * Pictures of the whole screen, always as wide as it is when the phone lies on its side, like the game. While it stands
 * upright the picture is small and in the middle. The size stays the same because Android can mix up a new one with the
 * turning of the screen, and then the pictures stay too small.
 *
 * [next] and [close] must be called from one thread.
 */
class ScreenCapture(context: Context, private val projection: MediaProjection) {
    private val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    private val density = context.resources.configuration.densityDpi

    // Pictures are collected as soon as they come, on their own thread. If they had to wait until the last one is
    // read, the queue would fill up, and Android would throw away the newest one instead of the oldest.
    private val thread = HandlerThread("pictures").apply { start() }
    private val handler = Handler(thread.looper)
    private val lock = Any()
    private var source: ImageReader? = null
    private var newest: Image? = null

    private var copy: VirtualDisplay? = null
    private val size = Point()
    private var picture = Picture(0, 0)

    /**
     * The newest picture, or null while the screen hasn't changed since the last call. As long as the size stays the
     * same, it's always the same object.
     */
    fun next(): Picture? {
        followSize()
        val image = synchronized(lock) { newest.also { newest = null } } ?: return null
        image.use {
            if (picture.width != it.width || picture.height != it.height) picture = Picture(it.width, it.height)
            val plane = it.planes[0]
            val pixels = plane.buffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
            for (y in 0 until it.height) {
                pixels.position(y * plane.rowStride / 4) // there can be a gap between two rows
                pixels.get(picture.pixels, y * it.width, it.width)
            }
        }
        return picture
    }

    /** The size only changes when the screen really has another one, as when a phone unfolds. */
    private fun followSize() {
        val now = Point()
        @Suppress("DEPRECATION") // its replacement needs Android 11, and gives the same
        display.getRealSize(now)
        now.set(maxOf(now.x, now.y), minOf(now.x, now.y))
        if (now == size) return
        size.set(now.x, now.y)

        // One picture is being read, one is waiting, and taking the newest needs two more.
        val fresh = ImageReader.newInstance(now.x, now.y, PixelFormat.RGBA_8888, 4)
        fresh.setOnImageAvailableListener(::collect, handler)
        val old = synchronized(lock) {
            newest?.close()
            newest = null
            source.also { source = fresh }
        }
        val screen = copy
        if (screen == null) {
            copy = projection.createVirtualDisplay(
                "plan-clicker", now.x, now.y, density, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, fresh.surface, null, null,
            )
        } else {
            screen.surface = fresh.surface
            screen.resize(now.x, now.y, density)
        }
        old?.close()
    }

    private fun collect(from: ImageReader) = synchronized(lock) {
        if (from !== source) return
        val image = from.acquireLatestImage() ?: return
        newest?.close()
        newest = image
    }

    fun close() {
        copy?.release()
        synchronized(lock) {
            newest?.close()
            newest = null
            source?.close()
            source = null
        }
        thread.quitSafely()
    }
}

fun Picture.toBitmap(): Bitmap = createBitmap(width, height).also { it.copyPixelsFromBuffer(IntBuffer.wrap(pixels)) }
