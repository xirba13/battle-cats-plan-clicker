package io.github.xirba13.planclicker.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The mode that makes ten draws at once and leaves all prizes in the storage. */
class TenByTenTest {
    private val runs = (System.getenv("RANDOM_RUNS") ?: "0-4000").split("-").let { (from, to) -> from.toInt() until to.toInt() }

    private val cat = Banner.NORMAL_PLUS.item("cat")!!
    private val study = Banner.NORMAL_PLUS.item("study")!!

    private fun plan(draws: List<Pair<Banner, Item>>, tickets: Int = 500) = Plan(
        "https://example.test/#s=1&t=$tickets.$tickets.$tickets", 1, "", Ticket.entries.associateWith { tickets },
        draws.mapIndexed { i, (banner, item) -> Draw("${i + 1}A", banner, item, 100L + i, false) },
    )

    /** So many draws in a row on each banner, with any prizes. */
    private fun plan(vararg rows: Pair<Banner, Int>, tickets: Int = 500, random: Random = Random(1)) =
        plan(rows.flatMap { (banner, n) -> List(n) { banner to banner.pool.random(random) } }, tickets)

    /**
     * Goes on after another runner, like the app does. After one by one, the app asks about a draw that wasn't confirmed:
     * [isMade] tells whether it was made, and with the right prize.
     */
    private fun runner(plan: Plan, after: PlanRunner? = null, mode: Mode = Mode.TEN_BY_TEN, isMade: () -> Boolean = { error("not asked") }): PlanRunner {
        if (after == null) return PlanRunner(plan, mode = mode)
        val isAsked = after.unchecked == 0 && (after.unconfirmed || after.inDoubt)
        val more = if (isAsked && isMade()) 1 else 0
        val kind = after.draw?.banner?.ticket
        return PlanRunner(plan, after.done + more, tickets = after.tickets.mapValues { (k, n) -> if (k == kind) n - more else n }, mode = mode, unchecked = after.unchecked)
    }

    private fun FakeGame.assertNothingForbidden(story: String = "") =
        assertEquals(story, emptyList<String>(), pressed.filter { FakeGame.isForbidden(it, Mode.TEN_BY_TEN) })

    @Test
    fun `makes ten draws at once wherever the plan has ten in a row`() {
        val plan = plan(Banner.NORMAL_PLUS to 25, Banner.CATSEYE to 1, Banner.LUCKY_G to 12, Banner.NORMAL_PLUS to 9)
        assertEquals(listOf(3, 2, 2, 1, 1, 0), listOf(0, 6, 15, 16, 28, 29).map(plan::tensAfter))
        for (layout in Layout.ALL) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, layout)
            val phone = FakePhone(game, runner(plan))
            assertEquals(layout.name, Action.Done, phone.run())
            assertEquals(listOf(10, 10) + List(6) { 1 } + 10 + List(11) { 1 }, game.pulls)
            assertEquals(plan.draws.map { it.banner }, game.rolls)
            assertEquals(plan.draws.map { "${it.item.id} ok" }, game.putAway)
            assertEquals(mapOf(Ticket.NORMAL to 465, Ticket.LUCKY to 500, Ticket.LUCKY_G to 488), game.tickets)
            game.assertNothingForbidden()
        }
    }

    @Test
    fun `is several times faster`() {
        val plan = plan(Banner.NORMAL_PLUS to 50)
        fun seconds(mode: Mode) = FakePhone(FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS), PlanRunner(plan, mode = mode))
            .also { assertEquals(Action.Done, it.run()) }.t / 1_000
        val (one, ten) = seconds(Mode.ONE_BY_ONE) to seconds(Mode.TEN_BY_TEN)
        println("INFO 50 draws: $one s one by one, $ten s ten by ten")
        assertTrue("$one $ten", ten * 3 < one)
    }

    /** Between two equal prizes, only the moment without any tells that it's the next one. */
    @Test
    fun `counts ten equal prizes`() {
        for (item in listOf(cat, study)) {
            val plan = plan(List(30) { Banner.NORMAL_PLUS to item })
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            assertEquals(Action.Done, FakePhone(game, runner(plan)).run())
            assertEquals(listOf(10, 10, 10), game.pulls)
            assertEquals(List(30) { "${item.id} ok" }, game.putAway)
        }
    }

    @Test
    fun `without ten tickets it goes one by one`() {
        val plan = plan(Banner.NORMAL_PLUS to 14, tickets = 14)
        val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
        assertEquals(Action.Done, FakePhone(game, runner(plan)).run())
        assertEquals(listOf(10, 1, 1, 1, 1), game.pulls)

        val few = FakeGame(plan, mutableMapOf(Ticket.NORMAL to 9, Ticket.LUCKY to 0, Ticket.LUCKY_G to 0), Banner.NORMAL_PLUS)
        assertEquals(Why.NO_TICKETS, (FakePhone(few, runner(plan)).run() as Action.Stop).why)
        assertEquals(List(9) { 1 }, few.pulls)
        few.assertNothingForbidden()
    }

    @Test
    fun `a wrong prize costs all ten tickets, and it says so`() {
        val plan = plan(List(12) { Banner.NORMAL_PLUS to cat })
        for (at in 0..9) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, surprises = mapOf(at to study))
            val runner = runner(plan)
            val end = FakePhone(game, runner).run() as Action.Stop
            assertEquals(Why.WRONG_ITEM, end.why)
            assertEquals("Draw ${at + 1} (${at + 1}A) should be Cat, but the game gave Study. \"Try 10 times!\" makes 10 draws at once, so the 10 tickets are gone.", end.message)
            assertEquals(at, runner.done)
            assertEquals(10 - at, runner.unchecked)
            assertTrue(runner.unconfirmed)
            assertEquals(study, game.prizeOnScreen)
            assertEquals(at, game.putAway.size)
        }
        // Alone, it's only one.
        val single = FakeGame(plan, mutableMapOf(Ticket.NORMAL to 5, Ticket.LUCKY to 0, Ticket.LUCKY_G to 0), Banner.NORMAL_PLUS, surprises = mapOf(0 to study))
        assertEquals("Draw 1 (1A) should be Cat, but the game gave Study.", (FakePhone(single, runner(plan)).run() as Action.Stop).message)
    }

    @Test
    fun `asks about an unknown name in the middle of ten`() {
        val jobs = Banner.LUCKY.item("cat-jobs")!!
        val plan = plan(List(10) { Banner.LUCKY to if (it == 4 || it == 5) jobs else Banner.LUCKY.item("speed-up")!! })
        val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.LUCKY, noReference = setOf("cat-jobs"))
        val phone = FakePhone(game, runner(plan))
        assertEquals(Action.Done, phone.run())
        assertEquals(listOf(jobs, jobs), phone.questions)
        assertEquals(listOf(10), game.pulls)
    }

    @Test
    fun `empties the storage when it's full, and goes on`() {
        val plan = plan(Banner.NORMAL_PLUS to 60, Banner.CATSEYE to 2, Banner.NORMAL_PLUS to 3)
        for (layout in Layout.ALL) for (space in listOf(10, 16, 31)) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, layout, space = space, stored = listOf(cat, study, cat))
            val end = FakePhone(game, runner(plan)).run()
            assertEquals("${layout.name}, $space: ${game.pressed.takeLast(20)}", Action.Done, end)
            assertEquals(plan.draws.map { it.banner }, game.rolls)
            assertEquals(List(6) { 10 } + List(5) { 1 }, game.pulls)
            assertTrue("${game.emptyings}", game.emptyings >= 65 / space - 2)
            game.assertNothingForbidden()
        }
    }

    /** Before a single draw, one free space is enough. */
    @Test
    fun `empties the storage only when the game asks for it`() {
        val plan = plan(List(3) { Banner.NORMAL_PLUS to cat })
        for ((stored, times) in listOf(5 to 0, 8 to 1)) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, space = 10, stored = List(stored) { cat })
            assertEquals(Action.Done, FakePhone(game, runner(plan)).run())
            assertEquals(times, game.emptyings)
        }
    }

    @Test
    fun `can empty a storage with only one kind of things`() {
        val plan = plan(Banner.NORMAL_PLUS to 10)
        for (stored in listOf(List(12) { cat }, List(12) { study })) for (isGrey in listOf(true, false)) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, space = 12, stored = stored, greysUseAll = isGrey)
            assertEquals("${stored[0].id}, $isGrey: ${game.pressed}", Action.Done, FakePhone(game, runner(plan)).run())
            game.assertNothingForbidden()
        }
    }

    @Test
    fun `stops when the storage stays full`() {
        val plan = plan(Banner.NORMAL_PLUS to 10)
        val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, space = 20, stuck = 15, stored = listOf(cat, study))
        val runner = runner(plan)
        val end = FakePhone(game, runner).run() as Action.Stop
        assertEquals(Why.STORAGE_FULL, end.why)
        assertEquals("The Cat Storage is still full, though I emptied it. Leave at least 10 empty spaces in it and start again.", end.message)
        assertEquals(0, game.rolls.size)
        assertEquals(0, runner.unchecked)
        assertFalse(runner.unconfirmed || runner.inDoubt)
        game.assertNothingForbidden()
    }

    /** What the other mode mustn't touch isn't even asked for there. */
    @Test
    fun `one by one never opens the storage`() {
        val plan = plan(Banner.NORMAL_PLUS to 12)
        val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, space = 5, stored = List(5) { cat })
        val phone = FakePhone(game, PlanRunner(plan))
        assertEquals(Why.STORAGE_FULL, (phone.run() as Action.Stop).why)
        assertTrue(phone.asked.none { it.target.isForTen })
        assertEquals(5, game.storage.size)
    }

    /**
     * The user stops the app at any moment and starts it again, with the prizes still there, or after closing them all.
     * No draw may be made twice, and no prize may be skipped without asking.
     */
    @Test
    fun `can be stopped and started again at any moment`() {
        val same = List(10) { Banner.NORMAL_PLUS to cat }
        val mixed = plan(Banner.NORMAL_PLUS to 11, Banner.LUCKY_G to 1, Banner.NORMAL_PLUS to 1).draws.map { it.banner to it.item }
        var told = 0
        for ((which, draws) in listOf(mixed, same + mixed.takeLast(2)).withIndex()) for (at in 0L..52_000L step 50) for (isClosed in listOf(false, true)) {
            val plan = plan(draws)
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, space = 14, stored = List(6) { cat })
            val first = runner(plan)
            val before = FakePhone(game, first, Random(at))
            before.play(at)
            val story = "plan $which, $at, $isClosed: ${first.done} done, ${first.unchecked} unchecked after ${game.pressed.takeLast(12)}"
            if (first.unconfirmed) assertEquals(story, game.rolls.size, first.done + first.unchecked)
            else assertTrue(story, game.rolls.size - first.done in setOf(0, first.unchecked))
            // The way out of the storage is up to the user.
            if (isClosed || game.isInStorage) game.backToBanners()
            val second = runner(plan, after = first)
            val phone = FakePhone(game, second, Random(at), startAt = before.t + 2_000)
            assertEquals(story, Action.Done, phone.run())
            assertEquals(story, plan.draws.map { it.banner }, game.rolls)
            if (!isClosed) assertEquals(story, plan.draws.map { "${it.item.id} ok" }, game.putAway).also { assertEquals(story, 0, phone.told.size) }
            told += phone.told.size
            game.assertNothingForbidden(story)
        }
        assertTrue("$told", told > 1_000)
    }

    /** The user puts some prizes away before starting again. So the next one on screen isn't the next one to check. */
    @Test
    fun `asks about prizes that were closed by hand`() {
        val pool = Banner.NORMAL_PLUS.pool
        val (axe, tank) = pool.filter { it.kind == ItemKind.CAT && it != cat }
        // In the second one, nearly every prize could also be another one of these ten.
        val prizes = listOf(pool.take(10), listOf(cat, cat, study, axe, cat, study, study, tank, cat, cat))
        for (ten in prizes) for (closed in 0..12) {
            val plan = plan((ten + cat + cat).map { Banner.NORMAL_PLUS to it })
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            val first = runner(plan)
            val before = FakePhone(game, first)
            while (first.done < 3) before.play(before.t + 100)
            val atScreen = game.putAway.size
            game.closePrizes(closed)
            val phone = FakePhone(game, runner(plan, after = first), startAt = before.t + 2_000)
            assertEquals("$closed", Action.Done, phone.run())
            assertEquals(plan.draws.map { it.banner }, game.rolls)
            // The ones between the last that was checked and the one on screen.
            assertEquals("$closed", plan.draws.subList(3, maxOf(3, minOf(10, atScreen + closed))), phone.told)
            game.assertNothingForbidden()
        }
    }

    /**
     * A run that begins with a prize on screen hasn't seen the roll buttons yet. "Try 10 times!" sits right where "Ok" of
     * the last prize was, so there it may tap only once, also when it doesn't know yet which prize that is.
     */
    @Test
    fun `never taps twice where a late tap could draw`() {
        val plan = plan(List(12) { Banner.NORMAL_PLUS to if (it == 8) study else cat })
        for (closed in 0..6) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            val first = runner(plan)
            val before = FakePhone(game, first)
            while (first.done < 3) before.play(before.t + 100)
            game.closePrizes(closed)
            val phone = FakePhone(game, runner(plan, after = first), lostTaps = 1.0, startAt = before.t + 2_000)
            val end = phone.run() as Action.Stop
            assertEquals("$closed closed: ${end.message}", Why.NO_REACTION, end.why)
            // The last one is a cat, so only a "Study" surely isn't it.
            assertEquals("$closed closed", if (game.prizeOnScreen == study) 5 else 1, phone.asked.size)
            assertEquals(setOf(game.layout.middle + 483), phone.asked.map { it.spot.x }.toSet())
        }
    }

    @Test
    fun `one by one goes on with what's left of ten`() {
        val plan = plan(Banner.NORMAL_PLUS to 14)
        val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
        val first = runner(plan)
        val before = FakePhone(game, first)
        while (first.done < 4) before.play(before.t + 100)
        val second = runner(plan, after = first, mode = Mode.ONE_BY_ONE)
        assertEquals(Action.Done, FakePhone(game, second, startAt = before.t + 2_000).run())
        assertEquals(plan.draws.map { it.banner }, game.rolls)
        assertEquals(plan.draws.take(10).map { "${it.item.id} ok" }, game.putAway.take(10))
        // From there on, nothing goes to the storage.
        assertEquals(plan.draws.take(10).map { it.item }.filter { it.kind != ItemKind.ITEM }, game.storage)
        game.assertNothingForbidden()
    }

    @Test
    fun `when the user saw something else, the plan is broken`() {
        val plan = plan(List(10) { Banner.NORMAL_PLUS to cat })
        val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, surprises = mapOf(8 to study))
        val first = runner(plan)
        val before = FakePhone(game, first)
        assertNull(before.play(12_000))
        assertTrue("${first.done}", first.done in 1..7)
        game.backToBanners()
        val second = runner(plan, after = first)
        val end = FakePhone(game, second, startAt = before.t).run() as Action.Stop
        assertEquals(Why.WRONG_ITEM, end.why)
        assertEquals("Draws ${first.done + 1} to 10 should give what's in the plan, and you said they didn't.", end.message)
        assertEquals(10, game.rolls.size)
    }

    /** Random plans on random phones, with a small storage and a user who stops the app now and then. */
    @Test
    fun `no bad luck wastes a ticket`() {
        val ends = mutableMapOf<String, Int>()
        val falseAlarms = mutableListOf<String>()
        val mixUps = mutableListOf<String>()
        val late = mutableSetOf<String>()
        val wentOn = mutableSetOf<String>()
        for (run in runs) {
            val random = Random(run)
            val banners = listOf(Banner.NORMAL_PLUS, Banner.CATSEYE, Banner.LUCKY, Banner.LUCKY_G)
            // Some plans give nearly always the same.
            val few = random.nextInt(4) == 0
            val rows = List(random.nextInt(1, 5)) { banners.random(random) to listOf(random.nextInt(1, 6), random.nextInt(8, 24)).random(random) }
            val plan = plan(rows.flatMap { (b, n) -> List(n) { b to if (few) b.pool.take(2).random(random) else b.pool.random(random) } })
            val needed = plan.draws.groupingBy { it.banner.ticket }.eachCount()
            val tickets = Ticket.entries.associateWith { (needed[it] ?: 0) + if (random.nextBoolean()) 0 else random.nextInt(0, 30) }.toMutableMap()
            val atFirst = tickets.values.sum()
            val wrongAt = if (random.nextInt(4) == 0) random.nextInt(plan.draws.size) else -1
            val wrong = plan.draws.getOrNull(wrongAt)?.let { d -> d.banner.pool.filter { it != d.item }.random(random) }
            val space = random.nextInt(10, 60)
            val stuck = if (random.nextInt(8) == 0) random.nextInt(1, space) else 0
            val game = FakeGame(
                plan, tickets, listOf(Banner.NORMAL_PLUS, Banner.CATSEYE).random(random), Layout.ALL.random(random),
                if (wrong == null) emptyMap() else mapOf(wrongAt to wrong), slowness = random.nextDouble(0.8, 2.0), keepsLateTaps = random.nextBoolean(),
                okFreeze = 0, space = space, stuck = stuck, stored = List(random.nextInt(space - stuck)) { listOf(cat, study).random(random) },
                greysUseAll = random.nextBoolean(), random = random,
            )
            var end: Action? = null
            var last: PlanRunner? = null
            var t = 0L
            var starts = 0
            var isTouched = false // by the user, and not only to close all
            var isResumed = false // in the middle of a pull
            while (end != Action.Done && starts++ < 6) {
                val mode = if (random.nextInt(5) == 0) Mode.ONE_BY_ONE else Mode.TEN_BY_TEN
                val before = last
                if (before != null && before.unchecked > 0) isResumed = true
                if (before != null && before.unchecked == 0 && before.done == wrongAt && game.rolls.size > wrongAt) break // the user says so
                val runner = runner(plan, after = before, mode = mode) {
                    game.waitForPrize()
                    game.rolls.size > before!!.done
                }
                val phone = FakePhone(
                    game, runner, random, lostTaps = if (random.nextBoolean()) random.nextDouble(0.1) else 0.0, glitches = if (random.nextBoolean()) random.nextDouble(0.05) else 0.0,
                    stalls = if (random.nextInt(6) == 0) 0.005 else 0.0, readingMs = 30..random.nextInt(50, 350), tapMs = 10..random.nextInt(20, 300), startAt = t,
                )
                end = phone.play(t + if (starts < 4) random.nextLong(90_000) else 3_600_000)
                if (starts >= 4) checkNotNull(end) { "run $run doesn't end: ${runner.done} done, ${runner.unchecked} unchecked, after ${game.pressed.takeLast(14)}" }
                t = phone.t + 3_000
                val story = "run $run, start $starts: $end, ${runner.done} done, ${runner.unchecked} unchecked of ${plan.draws.size}, after ${game.pressed.takeLast(14)}"
                game.assertNothingForbidden(story)
                // Only planned draws, in order, and every ticket is accounted for.
                assertEquals(story, plan.draws.take(game.rolls.size).map { it.banner }, game.rolls)
                assertEquals(story, atFirst - game.rolls.size, tickets.values.sum())
                // Every draw is known to have been made, or may have been.
                val open = if (runner.unchecked == 0 && (runner.unconfirmed || runner.inDoubt)) 1 else runner.unchecked
                assertTrue(story, game.rolls.size == runner.done || game.rolls.size == runner.done + open)
                if (end == Action.Done) assertEquals(story, plan.draws.size, runner.done)
                val why = (end as? Action.Stop)?.why
                // The wrong prize can only be missed at first when a run begins just then, and it equals the one before.
                if (wrong != null && runner.done > wrongAt) assertTrue(story, isResumed).also { late += story }
                val pullEnd = game.pulls.runningFold(0, Int::plus).find { it > wrongAt } ?: Int.MAX_VALUE
                if (wrong != null && game.rolls.size > pullEnd) assertTrue(story, isResumed).also { wentOn += story }
                if (why == Why.WRONG_ITEM) {
                    if (wrong == null || game.rolls.size <= wrongAt) (if (isTouched) mixUps else falseAlarms) += story
                    break
                }
                last = runner
                if (game.isInStorage || why == Why.UNEXPECTED_SCREEN || random.nextInt(4) == 0) game.backToBanners()
                else if (random.nextInt(8) == 0) game.closePrizes(random.nextInt(1, 6)).also { isTouched = true }
            }
            ends.merge("${if (wrong == null) "" else "wrong item, "}${if (stuck > 0) "stuck, " else ""}${(end as? Action.Stop)?.why ?: if (end == Action.Done) "done" else "not finished"}", 1, Int::plus)
        }
        println(
            "RUNS " + ends.toSortedMap() + ", ${falseAlarms.size} false alarms, ${mixUps.size} after prizes were closed by hand, " +
                "${late.size} wrong prizes noticed late, ${wentOn.size} times it went on after one",
        )
        (falseAlarms + wentOn).take(5).forEach { println("INFO $it") }
        assertTrue("${falseAlarms.size}, ${late.size}, ${wentOn.size}", maxOf(falseAlarms.size, late.size, wentOn.size) <= maxOf(1, runs.count() / 1_000))
    }
}
