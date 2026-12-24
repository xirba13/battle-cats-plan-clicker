package io.github.xirba13.planclicker.vision

import io.github.xirba13.planclicker.core.Banner
import io.github.xirba13.planclicker.core.Screen
import io.github.xirba13.planclicker.core.Spot
import io.github.xirba13.planclicker.vision.Pictures.scaledTo
import java.util.Random
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenReaderTest {
    private val reader = ScreenReader(Pictures.references)

    /** Needs BC_SCREENSHOTS, the folder with the files named in `screenshots.tsv`. */
    @Test
    fun `reads every screenshot`() = check(null)

    @Test
    fun `reads every screenshot of a 720p screen`() = check(720)

    @Test
    fun `reads every screenshot of a 1080p screen`() = check(1080)

    @Test
    fun `reads every screenshot of a 1440p screen`() = check(1440)

    private fun check(height: Int?) {
        val screenshots = Screenshots(Pictures.path("BC_SCREENSHOTS"), reader, Pictures::open) { if (height == null) it else it.scaledTo(height) }
        val problems = screenshots.problems()
        println("INFO " + screenshots.summary)
        assertEquals(problems.joinToString("\n"), 0, problems.size)
    }

    @Test
    fun `sees nothing in plain colours and noise`() {
        val random = Random(1)
        for (light in listOf(0, 1, 40, 128, 200, 254, 255)) for (noise in listOf(0, 1, 20)) {
            fun colour() = if (noise == 0) light else (light + random.nextGaussian() * noise).roundToInt().coerceIn(0, 255)
            val picture = Picture(2400, 1080, IntArray(2400 * 1080) { colour() or (colour() shl 8) or (colour() shl 16) })
            assertEquals("light $light noise $noise", Reading(Screen.Unknown(false), Spot(1200, 288)), reader.read(picture))
            assertNull(reader.namePicture())
        }
        assertEquals(Screen.Unknown(false), reader.read(Picture(1080, 2400)).screen)
    }

    @Test
    fun `has a picture of every tab and of most names`() {
        assertEquals(Banner.entries.toSet(), TABS.values.toSet())
        val missing = Banner.entries.flatMap { b -> b.pool.filter { !Pictures.references.knows(it.id, b) }.map { "${b.id} ${it.id}" } }
        val fruit = listOf("purple", "red", "blue", "green", "yellow")
        assertEquals(
            (listOf("cf 50k-xp", "cf cat-jobs", "cf 200k-xp", "cf 500k-xp", "cf epic-catfruit", "lt cat-jobs") + fruit.map { "cf $it-catfruit-seed" } + fruit.map { "cf $it-catfruit" }).toSet(),
            missing.toSet(),
        )
    }
}
