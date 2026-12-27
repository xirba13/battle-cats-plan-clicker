package io.github.xirba13.planclicker.vision

import io.github.xirba13.planclicker.core.Action
import io.github.xirba13.planclicker.core.Banner
import io.github.xirba13.planclicker.core.Draw
import io.github.xirba13.planclicker.core.Look
import io.github.xirba13.planclicker.core.Plan
import io.github.xirba13.planclicker.core.PlanRunner
import io.github.xirba13.planclicker.core.Screen
import io.github.xirba13.planclicker.core.Target
import io.github.xirba13.planclicker.core.TenWatcher
import io.github.xirba13.planclicker.core.Ticket
import io.github.xirba13.planclicker.core.Timing
import io.github.xirba13.planclicker.vision.Pictures.toPicture
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.videoio.VideoCapture
import org.opencv.videoio.Videoio

/**
 * Follows a recording of five draws made by hand: BC_RECORDING is a 1920x1080 video of the emulator's window at 30
 * frames per second. Whatever the app would have suggested must be what the player then did.
 */
class RecordingTest {
    private val fps = 30

    /** What every frame shows. Each thread reads its own stretch of the video. */
    private fun read(path: String): List<Reading> {
        Pictures.references
        fun open() = VideoCapture(path).also { assertTrue(it.isOpened) }
        val frames = open().get(Videoio.CAP_PROP_FRAME_COUNT).toInt()
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
        val pool = Executors.newFixedThreadPool(threads)
        val stretches = (0 until frames).chunked(frames / threads + 1).map { stretch ->
            pool.submit(Callable {
                val video = open()
                video.set(Videoio.CAP_PROP_POS_FRAMES, stretch.first().toDouble())
                val reader = ScreenReader(Pictures.references)
                val frame = Mat()
                stretch.map {
                    assertTrue(video.read(frame))
                    reader.read(frame.submat(Rect(41, 46, 1838, 1034)).toPicture())
                }
            })
        }
        pool.shutdown()
        return stretches.flatMap { it.get() }
    }

    @Test
    fun `suggests what the player did`() {
        val readings = read(Pictures.path("BC_RECORDING").path)
        val draws = listOf(
            Banner.NORMAL_PLUS to "bird-cat", Banner.NORMAL_PLUS to "axe-cat", Banner.NORMAL_PLUS to "research",
            Banner.CATSEYE to "30k-xp", Banner.LUCKY_G to "100k-xp-beta",
        ).mapIndexed { i, (banner, item) -> Draw("${i + 1}A", banner, banner.item(item)!!, i.toLong(), false) }
        val plan = Plan("", 0, "", Ticket.entries.associateWith { 400 }, draws)
        val cat = listOf(Target.TRY_ONCE, Target.SKIP, Target.EXCHANGE, Target.EXCHANGE_NP, Target.CONFIRM_NP)
        val expected = cat + cat + listOf(Target.TRY_ONCE, Target.SKIP, Target.TRADE, Target.CONFIRM_TRADE, Target.CLOSE_TRADED) +
            listOf(Target.TAB, Target.TRY_ONCE, Target.SKIP, Target.OK) + listOf(Target.TAB, Target.TRY_ONCE, Target.SKIP, Target.OK)

        // From 30 looks a second down to less than 4, starting at every possible moment. With fewer the player is too
        // fast to follow: between two draws, the banner screen was there for 0.6 s.
        for (every in listOf(1, 3, 5, 8)) for (first in 0 until every) {
            val runner = PlanRunner(plan, timing = Timing.WATCHING)
            val shown = mutableListOf<Pair<Int, Target>>()
            var end: Action = Action.Wait
            for (i in first until readings.size step every) {
                end = runner.look(Look(i * 1000L / fps, readings[i].screen, readings[i].blank))
                assertTrue("every $every from $first, ${i / fps.toDouble()} s: $end", end !is Action.Stop && end !is Action.AskName)
                val due = runner.due?.target
                if (due != null && due != shown.lastOrNull()?.second) shown += i to due
            }
            assertEquals("every $every from $first: done", 5, runner.done)
            assertEquals(Action.Done, end)
            // When looks are rare, the player can be quicker than the suggestion to skip the animation.
            val order = shown.map { it.second }
            assertEquals("every $every from $first", expected.filter { it != Target.SKIP }, order.filter { it != Target.SKIP })
            order.forEachIndexed { i, target -> if (target == Target.SKIP) assertEquals(Target.TRY_ONCE, order[i - 1]) }
            if (every <= 5) assertEquals(expected, order)
            if (every == 5 && first == 0) println("INFO suggested " + shown.joinToString { (i, t) -> "%.1f s %s".format(i / fps.toDouble(), t) })

            // With ten by ten it would suggest something else for the prizes. But it can follow this player, too.
            val watcher = TenWatcher(plan)
            end = Action.Wait
            for (i in first until readings.size step every) {
                end = watcher.look(Look(i * 1000L / fps, readings[i].screen, readings[i].blank))
                if (end != Action.Wait) break
            }
            assertEquals("every $every from $first, ten by ten", Action.Done, end)
            assertEquals(5, watcher.done)
        }
        val rolls = readings.map { it.screen }.filterIsInstance<Screen.Roll>()
        println("INFO ${readings.size} frames, tickets seen " + rolls.map { "${it.banner.id} ${it.tickets}" }.distinct())
        println("INFO gaps seen " + rolls.map { it.gapX }.groupingBy { it }.eachCount() + " popup-like frames " + readings.count { it.screen == Screen.Unknown(false) })
    }
}
