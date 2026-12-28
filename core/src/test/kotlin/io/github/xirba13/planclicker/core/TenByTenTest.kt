package io.github.xirba13.planclicker.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The two modes that make ten draws at once. One leaves all prizes in the storage, and the other one exchanges them. */
class TenByTenTest {
    private val modes = Mode.entries.filter { it.makesTens }
    private val runs = (System.getenv("RANDOM_RUNS") ?: "0-4000").split("-").let { (from, to) -> from.toInt() until to.toInt() }

    private val cat = Banner.NORMAL_PLUS.item("cat")!!
    private val study = Banner.NORMAL_PLUS.item("study")!!
    private val speedUp = Banner.LUCKY.item("speed-up")!!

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

    private fun FakeGame.assertNothingForbidden(story: String = "", mode: Mode = Mode.TEN_BY_TEN) =
        assertEquals(story, emptyList<String>(), pressed.filter { FakeGame.isForbidden(it, mode) })

    /** What should become of these prizes. */
    private fun List<Draw>.away(mode: Mode) = map { (_, _, item) ->
        if (!mode.exchanges || item.kind == ItemKind.ITEM) "${item.id} ok" else if (item.kind == ItemKind.CAT) "${item.id} np" else "trade"
    }

    @Test
    fun `makes ten draws at once wherever the plan has ten in a row`() {
        val plan = plan(Banner.NORMAL_PLUS to 25, Banner.CATSEYE to 1, Banner.LUCKY_G to 12, Banner.NORMAL_PLUS to 9)
        assertEquals(listOf(3, 2, 2, 1, 1, 0), listOf(0, 6, 15, 16, 28, 29).map(plan::tensAfter))
        for (mode in modes) for (layout in Layout.ALL) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, layout)
            val phone = FakePhone(game, runner(plan, mode = mode))
            assertEquals("$mode, ${layout.name}", Action.Done, phone.run())
            assertEquals(listOf(10, 10) + List(6) { 1 } + 10 + List(11) { 1 }, game.pulls)
            assertEquals(plan.draws.map { it.banner }, game.rolls)
            assertEquals(plan.draws.away(mode), game.putAway)
            assertEquals(mapOf(Ticket.NORMAL to 465, Ticket.LUCKY to 500, Ticket.LUCKY_G to 488), game.tickets)
            assertEquals(!mode.exchanges, game.storage.isNotEmpty())
            game.assertNothingForbidden(mode = mode)
        }
    }

    @Test
    fun `is several times faster`() {
        val plan = plan(Banner.NORMAL_PLUS to 50)
        fun seconds(mode: Mode) = FakePhone(FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS), PlanRunner(plan, mode = mode))
            .also { assertEquals(Action.Done, it.run()) }.t / 1_000
        val (one, ten, exchanged) = Mode.entries.map(::seconds)
        println("INFO 50 draws: $one s one by one, $ten s ten by ten, $exchanged s if everything is exchanged")
        assertTrue("$one $ten $exchanged", ten * 3 < one && exchanged * 2 < one)
    }

    /** Between two equal prizes, only the moment without any tells that it's the next one. */
    @Test
    fun `counts ten equal prizes`() {
        for (mode in modes) for ((banner, item) in listOf(Banner.NORMAL_PLUS to cat, Banner.NORMAL_PLUS to study, Banner.LUCKY to speedUp)) {
            val plan = plan(List(30) { banner to item })
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            assertEquals(Action.Done, FakePhone(game, runner(plan, mode = mode)).run())
            assertEquals(listOf(10, 10, 10), game.pulls)
            assertEquals(plan.draws.away(mode), game.putAway)
        }
    }

    @Test
    fun `without ten tickets it goes one by one`() {
        for (mode in modes) {
            val plan = plan(Banner.NORMAL_PLUS to 14, tickets = 14)
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            assertEquals(Action.Done, FakePhone(game, runner(plan, mode = mode)).run())
            assertEquals(listOf(10, 1, 1, 1, 1), game.pulls)

            val few = FakeGame(plan, mutableMapOf(Ticket.NORMAL to 9, Ticket.LUCKY to 0, Ticket.LUCKY_G to 0), Banner.NORMAL_PLUS)
            assertEquals(Why.NO_TICKETS, (FakePhone(few, runner(plan, mode = mode)).run() as Action.Stop).why)
            assertEquals(List(9) { 1 }, few.pulls)
            few.assertNothingForbidden(mode = mode)
        }
    }

    /** The game shows 999 for any more, too. So ten draws later, any number from 989 on is right. */
    @Test
    fun `more tickets than the game can show are no problem`() {
        for (mode in Mode.entries) for (tickets in 995..1_030) {
            val plan = plan(Banner.NORMAL_PLUS to 34, tickets = tickets)
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            assertEquals("$mode, $tickets", Action.Done, FakePhone(game, runner(plan, mode = mode)).run())
            assertEquals(if (mode.makesTens) listOf(10, 10, 10, 1, 1, 1, 1) else List(34) { 1 }, game.pulls)
        }
    }

    /** Below that, each number has to be the right one. */
    @Test
    fun `any other number of tickets is wrong`() {
        for (mode in modes) for (more in listOf(-1, 1, 5)) {
            val plan = plan(Banner.NORMAL_PLUS to 34, tickets = 998)
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            val phone = FakePhone(game, runner(plan, mode = mode))
            while (game.rolls.isEmpty()) assertNull(phone.play(phone.t + 50))
            game.tickets.merge(Ticket.NORMAL, more, Int::plus)
            val end = phone.run() as Action.Stop
            assertEquals(Why.WRONG_COUNT to "After Draw 10 (10A) there should be 988 normal tickets, but the game shows ${988 + more}.", end.why to end.message)
        }
    }

    @Test
    fun `a wrong prize costs all ten tickets, and it says so`() {
        val plan = plan(List(12) { Banner.NORMAL_PLUS to cat })
        for (mode in modes) for (at in 0..9) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, surprises = mapOf(at to study))
            val runner = runner(plan, mode = mode)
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
        val lil = Banner.LUCKY.item("lil-cat")!!
        for (mode in modes) for (item in listOf(jobs, lil)) {
            val plan = plan(List(10) { Banner.LUCKY to if (it == 4 || it == 5) item else speedUp })
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.LUCKY, noReference = setOf(item.id))
            val phone = FakePhone(game, runner(plan, mode = mode))
            assertEquals(Action.Done, phone.run())
            assertEquals(listOf(item, item), phone.questions)
            assertEquals(listOf(10), game.pulls)
            assertEquals(plan.draws.away(mode), game.putAway)
        }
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

    /** What only one mode may touch isn't even asked for in the others. */
    @Test
    fun `whoever exchanges everything never opens the storage`() {
        val plan = plan(Banner.NORMAL_PLUS to 12)
        val advice = mapOf(
            Mode.ONE_BY_ONE to "The Cat Storage is full, so the game can't draw anything. Leave at least one empty space in it and start again.",
            Mode.TEN_EXCHANGED to "The Cat Storage is too full for the next draws. Leave at least 10 empty spaces in it and start again.",
        )
        for ((mode, message) in advice) {
            val stored = if (mode.makesTens) 11 else 20 // with nine spaces left there's none for ten draws
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, space = 20, stored = List(stored) { cat })
            val runner = runner(plan, mode = mode)
            val phone = FakePhone(game, runner)
            val end = phone.run() as Action.Stop
            assertEquals(Why.STORAGE_FULL to message, end.why to end.message)
            assertTrue(phone.asked.none { it.target.isForStorage })
            assertTrue(game.fullOnScreen)
            assertEquals(stored to 0, game.storage.size to game.rolls.size)
            assertEquals(0, runner.unchecked)
            assertFalse(runner.unconfirmed || runner.inDoubt)

            // Somebody makes room, and it goes on.
            game.makeRoom()
            assertEquals(Action.Done, FakePhone(game, runner(plan, after = runner, mode = mode), startAt = phone.t + 2_000).run())
            assertEquals(plan.draws.map { it.banner }, game.rolls)
            assertEquals(emptyList<Item>(), game.storage)
            game.assertNothingForbidden(mode = mode)
        }
    }

    /** It can happen before any draw, whoever has filled it. */
    @Test
    fun `also stops at a full storage later on`() {
        val plan = plan(Banner.NORMAL_PLUS to 21, Banner.LUCKY to 1)
        for (at in listOf(0, 10, 20, 21)) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, fullAt = setOf(at))
            val runner = runner(plan, mode = Mode.TEN_EXCHANGED)
            val phone = FakePhone(game, runner)
            assertEquals("$at", Why.STORAGE_FULL, (phone.run() as Action.Stop).why)
            assertEquals(at, runner.done)
            assertEquals(at, game.rolls.size)
            assertEquals(0, runner.unchecked)
            assertTrue(phone.asked.none { it.target.isForStorage })
        }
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

    /** The same with too many tickets to show, or just enough to get below that. Then their number doesn't tell how many draws were made. */
    @Test
    fun `can also be stopped at any moment around 999`() {
        var told = 0
        for (mode in modes) for (at in 0L..45_000L step 100) for (isClosed in listOf(false, true)) {
            val plan = plan(Banner.NORMAL_PLUS to 11, Banner.LUCKY to 1, Banner.NORMAL_PLUS to 10, tickets = 985 + Random(at).nextInt(40))
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            val first = runner(plan, mode = mode)
            val before = FakePhone(game, first, Random(at))
            before.play(at)
            val story = "$mode, $at, $isClosed: ${first.done} done, ${first.unchecked} unchecked, ${first.tickets} of ${game.tickets} left after ${game.pressed.takeLast(12)}"
            if (isClosed) game.backToBanners()
            val phone = FakePhone(game, runner(plan, after = first, mode = mode), Random(at), startAt = before.t + 2_000)
            assertEquals(story, Action.Done, phone.run())
            assertEquals(story, plan.draws.map { it.banner }, game.rolls)
            if (!isClosed) assertEquals(story, 0, phone.told.size)
            told += phone.told.size
        }
        assertTrue("$told", told > 1_000)
    }

    /**
     * The same with exchanges, which can be stopped halfway, too. The next run can be in any mode. Whichever it is, it
     * finishes the exchange that had begun, and then does with the prizes what it always does.
     */
    @Test
    fun `can also be stopped while it exchanges something`() {
        val same = List(10) { Banner.NORMAL_PLUS to if (it < 5) cat else study }
        val mixed = plan(Banner.NORMAL_PLUS to 10, Banner.LUCKY to 10, Banner.NORMAL_PLUS to 1).draws.map { it.banner to it.item }
        var told = 0
        var open = 0
        for ((which, draws) in listOf(mixed, same + mixed.takeLast(2)).withIndex()) for (at in 0L..90_000L step 50) for (isClosed in listOf(false, true)) {
            val plan = plan(draws)
            val (mode, then) = Mode.TEN_EXCHANGED.let { new -> listOf(new to new, new to Mode.ONE_BY_ONE, new to Mode.TEN_BY_TEN, Mode.TEN_BY_TEN to new)[(at / 50 % 4).toInt()] }
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            val first = runner(plan, mode = mode)
            val before = FakePhone(game, first, Random(at))
            before.play(at)
            val story = "plan $which, $at, $isClosed, $mode and then $then: ${first.done} done, ${first.unchecked} unchecked after ${game.pressed.takeLast(12)}"
            if (first.unconfirmed) assertEquals(story, game.rolls.size, first.done + first.unchecked)
            if (game.isExchanging) open++
            val putAway = game.putAway.size
            if (isClosed) game.backToBanners()
            val phone = FakePhone(game, runner(plan, after = first, mode = then), Random(at), startAt = before.t + 2_000)
            assertEquals(story, Action.Done, phone.run())
            assertEquals(story, plan.draws.map { it.banner }, game.rolls)
            if (!isClosed) {
                assertEquals(story, 0, phone.told.size)
                // The one that was just being put away can have been either run's.
                val (early, late) = plan.draws.away(mode) to plan.draws.away(then)
                assertTrue(story, game.putAway in (putAway..putAway + 1).map { early.take(it) + late.drop(it) })
            }
            told += phone.told.size
            game.assertNothingForbidden(story, if (mode == Mode.TEN_BY_TEN || then == Mode.TEN_BY_TEN) Mode.TEN_BY_TEN else Mode.TEN_EXCHANGED)
        }
        println("INFO $open times in the middle of an exchange, asked about $told")
        assertTrue("$told, $open", told > 1_000 && open > 1_000)
    }

    /** The user closes some prizes, and begins to exchange another one. Its question doesn't tell which one it is. */
    @Test
    fun `asks about prizes that were closed before an exchange began`() {
        val (axe, tank) = Banner.NORMAL_PLUS.pool.filter { it.kind == ItemKind.CAT && it != cat }
        val prizes = listOf(Banner.NORMAL_PLUS.pool.take(10), listOf(cat, cat, study, axe, cat, study, study, tank, cat, cat), List(10) { cat })
        for (mode in Mode.entries) for ((which, ten) in prizes.withIndex()) for (closed in 0..9) {
            val plan = plan((ten + cat + cat).map { Banner.NORMAL_PLUS to it })
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            val first = runner(plan, mode = Mode.TEN_EXCHANGED)
            val before = FakePhone(game, first)
            while (first.done < 3) before.play(before.t + 100)
            val atScreen = game.putAway.size
            game.closePrizes(closed)
            game.beginExchange()
            val begun = if (game.isExchanging) 1 else 0
            val phone = FakePhone(game, runner(plan, after = first, mode = mode), startAt = before.t + 2_000)
            val story = "$mode, $which, $closed closed: $begun begun, ${game.pressed.takeLast(12)}"
            assertEquals(story, Action.Done, phone.run())
            assertEquals(story, plan.draws.map { it.banner }, game.rolls)
            // Also the one whose name nobody has read.
            assertEquals(story, plan.draws.subList(3, maxOf(3, minOf(10, atScreen + closed + begun))), phone.told)
        }
    }

    /** The user puts some prizes away before starting again. So the next one on screen isn't the next one to check. */
    @Test
    fun `asks about prizes that were closed by hand`() {
        val pool = Banner.NORMAL_PLUS.pool
        val (axe, tank) = pool.filter { it.kind == ItemKind.CAT && it != cat }
        // In the second one, nearly every prize could also be another one of these ten.
        val prizes = listOf(pool.take(10), listOf(cat, cat, study, axe, cat, study, study, tank, cat, cat))
        for (mode in modes) for (ten in prizes) for (closed in 0..12) {
            val plan = plan((ten + cat + cat).map { Banner.NORMAL_PLUS to it })
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            val first = runner(plan, mode = mode)
            val before = FakePhone(game, first)
            while (first.done < 3) before.play(before.t + 100)
            val atScreen = game.putAway.size
            game.closePrizes(closed)
            val phone = FakePhone(game, runner(plan, after = first, mode = mode), startAt = before.t + 2_000)
            assertEquals("$mode, $closed", Action.Done, phone.run())
            assertEquals(plan.draws.map { it.banner }, game.rolls)
            // The ones between the last that was checked and the one on screen.
            assertEquals("$mode, $closed", plan.draws.subList(3, maxOf(3, minOf(10, atScreen + closed))), phone.told)
            game.assertNothingForbidden(mode = mode)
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
        val putAway = game.putAway.size
        val second = runner(plan, after = first, mode = Mode.ONE_BY_ONE)
        assertEquals(Action.Done, FakePhone(game, second, startAt = before.t + 2_000).run())
        assertEquals(plan.draws.map { it.banner }, game.rolls)
        // From there on, nothing goes to the storage.
        assertEquals(plan.draws.away(Mode.TEN_BY_TEN).take(putAway) + plan.draws.away(Mode.ONE_BY_ONE).drop(putAway), game.putAway)
        assertEquals(plan.draws.take(putAway).map { it.item }.filter { it.kind != ItemKind.ITEM }, game.storage)
        game.assertNothingForbidden()
    }

    @Test
    fun `when the user saw something else, the plan is broken`() {
        val plan = plan(List(10) { Banner.NORMAL_PLUS to cat })
        for (mode in modes) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, surprises = mapOf(8 to study))
            val first = runner(plan, mode = mode)
            val before = FakePhone(game, first)
            assertNull(before.play(12_000))
            assertTrue("${first.done}", first.done in 1..7)
            game.backToBanners()
            val second = runner(plan, after = first, mode = mode)
            val end = FakePhone(game, second, startAt = before.t).run() as Action.Stop
            assertEquals(Why.WRONG_ITEM, end.why)
            assertEquals("Draws ${first.done + 1} to 10 should give what's in the plan, and you said they didn't.", end.message)
            assertEquals(10, game.rolls.size)
        }
    }

    /** Random plans on random phones, with a small storage and a user who stops the app now and then. */
    @Test
    fun `no bad luck wastes a ticket`() = play(isFull = false)

    /** The same with more tickets than the game can show, or just enough to get below that. */
    @Test
    fun `no bad luck wastes a ticket around 999`() = play(isFull = true)

    private fun play(isFull: Boolean) {
        val ends = mutableMapOf<String, Int>()
        val falseAlarms = mutableListOf<String>()
        val mixUps = mutableListOf<String>()
        val late = mutableSetOf<String>()
        val wentOn = mutableSetOf<String>()
        var inVain = 0
        for (run in runs) {
            val random = Random(run)
            val banners = listOf(Banner.NORMAL_PLUS, Banner.CATSEYE, Banner.LUCKY, Banner.LUCKY_G)
            // Some plans give nearly always the same.
            val few = random.nextInt(4) == 0
            val rows = List(random.nextInt(1, 5)) { banners.random(random) to listOf(random.nextInt(1, 6), random.nextInt(8, 24)).random(random) }
            val plan = plan(rows.flatMap { (b, n) -> List(n) { b to if (few) b.pool.take(2).random(random) else b.pool.random(random) } })
            val needed = plan.draws.groupingBy { it.banner.ticket }.eachCount()
            val tickets = Ticket.entries.associateWith { (needed[it] ?: 0) + if (random.nextBoolean()) 0 else random.nextInt(0, 30) }.toMutableMap()
            // With luck of its own, so the games stay the same.
            if (isFull) Random(-1 - run).let { luck -> for (kind in Ticket.entries) tickets[kind] = luck.nextInt(985, 1_025) }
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
            val usual = modes.random(random)
            val used = mutableSetOf<Mode>()
            while (end != Action.Done && starts++ < 6) {
                val mode = if (random.nextInt(5) == 0) Mode.entries.random(random) else usual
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
                used += mode
                val story = "run $run, $used, start $starts: $end, ${runner.done} done, ${runner.unchecked} unchecked of ${plan.draws.size}, after ${game.pressed.takeLast(14)}"
                game.assertNothingForbidden(story, used.find { !it.exchanges } ?: used.find { it.makesTens } ?: Mode.ONE_BY_ONE)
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
                    // When the game shows 999 before and after, nothing tells that the last tap got lost. And with 990 left, a
                    // single draw looks like the last one of ten that began with 1,000.
                    if (phone.askedInVain) assertTrue(story, (game.screen() as Screen.Roll).tickets in listOf(990, 999)).also { inVain++ }
                    else if (wrong == null || game.rolls.size <= wrongAt) (if (isTouched) mixUps else falseAlarms) += story
                    break
                }
                last = runner
                if (game.isInStorage || why == Why.UNEXPECTED_SCREEN || random.nextInt(4) == 0) game.backToBanners()
                else if (random.nextInt(8) == 0) game.closePrizes(random.nextInt(1, 6)).also { isTouched = true }
                if (random.nextInt(10) == 0) game.beginExchange().also { isTouched = true }
            }
            ends.merge("${if (wrong == null) "" else "wrong item, "}${if (stuck > 0) "stuck, " else ""}${(end as? Action.Stop)?.why ?: if (end == Action.Done) "done" else "not finished"}", 1, Int::plus)
        }
        println(
            "RUNS " + ends.toSortedMap() + ", ${falseAlarms.size} false alarms, ${mixUps.size} after prizes were closed by hand, " +
                "${late.size} wrong prizes noticed late, ${wentOn.size} times it went on after one, asked $inVain times about draws that nobody made",
        )
        (falseAlarms + wentOn).take(5).forEach { println("INFO $it") }
        assertTrue("${falseAlarms.size}, ${late.size}, ${wentOn.size}", maxOf(falseAlarms.size, late.size, wentOn.size) <= maxOf(1, runs.count() / 1_000))
        assertTrue("$inVain", inVain <= if (isFull) runs.count() / 50 else 0)
    }
}
