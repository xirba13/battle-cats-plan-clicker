package io.github.xirba13.planclicker

import android.graphics.BitmapFactory
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.xirba13.planclicker.vision.Picture
import io.github.xirba13.planclicker.vision.References
import io.github.xirba13.planclicker.vision.ScreenReader
import io.github.xirba13.planclicker.vision.Screenshots
import java.io.File
import java.nio.IntBuffer
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Reads the screenshots once more where it matters, and says how long that takes. Copy them to the phone, and run with
 * `-e screenshots <folder>`.
 */
@RunWith(AndroidJUnit4::class)
class ReaderOnDeviceTest {
    @Test
    fun readsEveryScreenshot() {
        val folder = InstrumentationRegistry.getArguments().getString("screenshots")
        assumeTrue("no screenshots", folder != null)
        val screenshots = Screenshots(File(folder!!), ScreenReader(References()), ::open)
        val problems = screenshots.problems()
        Log.i("PlanClicker", "test: " + screenshots.summary)
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }

    private fun open(file: File): Picture {
        val bitmap = BitmapFactory.decodeFile(file.path)
        return Picture(bitmap.width, bitmap.height).also { bitmap.copyPixelsToBuffer(IntBuffer.wrap(it.pixels)) }
    }
}
