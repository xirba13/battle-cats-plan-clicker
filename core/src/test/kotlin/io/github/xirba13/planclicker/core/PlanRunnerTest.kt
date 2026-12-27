package io.github.xirba13.planclicker.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlanRunnerTest {
    private val sample = PlanReader.read(resource("sample-plan.json"))

    /** The random games to play. Set RANDOM_RUNS, like 4000-20000, to search further. */
    private val runs = (System.getenv("RANDOM_RUNS") ?: "0-4000").split("-").let { (from, to) -> from.toInt() until to.toInt() }

    private fun plan(vararg draws: Pair<Banner, String>, tickets: Int = 20) = Plan(
        link = "https://example.test/#s=1&t=$tickets.$tickets.$tickets",
        seed = 1,
        lastItem = "",
        tickets = Ticket.entries.associateWith { tickets },
        draws = draws.mapIndexed { i, (banner, item) -> Draw("${i + 1}A", banner, checkNotNull(banner.item(item)) { item }, 100L + i, false) },
    )

    private fun game(plan: Plan, layout: Layout = Layout.ALL[0], banner: Banner = Banner.NORMAL_PLUS) =
        FakeGame(plan, plan.tickets.toMutableMap(), banner, layout)

    private fun expectedPutAway(draws: List<Draw>) = draws.map {
        when (it.item.kind) {
            ItemKind.CAT -> "${it.item.id} np"
            ItemKind.UPGRADE -> "trade"
            ItemKind.ITEM -> "${it.item.id} ok"
        }
    }

    private fun assertNoForbiddenTaps(game: FakeGame) =
        assertEquals(emptyList<String>(), game.pressed.filter(FakeGame::isForbidden))

    @Test
    fun `makes every draw of a real plan on every screen shape`() {
        for (layout in Layout.ALL) {
            val game = game(sample, layout)
            val runner = PlanRunner(sample)
            val phone = FakePhone(game, runner)
            assertEquals(layout.name, Action.Done, phone.run())
            assertEquals(39, runner.done)
            assertNull(runner.draw)
            assertEquals(sample.draws.map { it.banner }, game.rolls)
            assertEquals(expectedPutAway(sample.draws), game.putAway)
            assertEquals(mapOf(Ticket.NORMAL to 0, Ticket.LUCKY to 4, Ticket.LUCKY_G to 0), game.tickets)
            assertNoForbiddenTaps(game)
            // As fast as by hand: 7 s for an item and 10-11 s for a cat or an upgrade in the recording.
            assertTrue("${phone.t / 39} ms per draw", phone.t / 39 < 11_500)
        }
    }

    @Test
    fun `starts half way`() {
        val game = game(sample.copy(draws = sample.draws.drop(30)))
        assertEquals(Action.Done, FakePhone(game, PlanRunner(sample, done = 30)).run())
        assertEquals(sample.draws.drop(30).map { it.banner }, game.rolls)
    }

    /**
     * The user stops the app at any moment, closes what is on screen and starts it again. If a draw was under way, the
     * app must have said so. Then it either knows that the draw was made, or it notices that a ticket is gone.
     */
    @Test
    fun `can be stopped and started again at any moment`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat", Banner.CATSEYE to "30k-xp", Banner.LUCKY_G to "1m-xp", Banner.NORMAL_PLUS to "study")
        var inDoubt = 0
        for (at in 0L..42_000L step 50) for (lost in listOf(0.0, 0.3)) {
            fun stopped(isClosed: Boolean): Pair<FakeGame, PlanRunner> {
                val game = game(plan)
                val first = PlanRunner(plan)
                FakePhone(game, first, Random(at), lostTaps = lost).play(at)
                val story = "$at, $lost: ${first.done} done after ${game.pressed}"
                if (first.unconfirmed) assertEquals(story, first.done + 1, game.rolls.size)
                else if (first.inDoubt) assertTrue(story, game.rolls.size - first.done in 0..1).also { inDoubt++ }
                else assertEquals(story, first.done, game.rolls.size)
                if (isClosed) game.backToBanners() else game.waitForPrize()
                return game to first
            }

            // The user tells whether the draw was made, and closes the prize or leaves that to the app.
            for (isClosed in listOf(true, false)) {
                val (game, first) = stopped(isClosed)
                val made = game.rolls.size
                val left = first.tickets.toMutableMap()
                if (made > first.done) left.merge(plan.draws[first.done].banner.ticket, -1, Int::plus)
                val second = PlanRunner(plan, made, tickets = left)
                val end = if (made < plan.draws.size || !isClosed) FakePhone(game, second, Random(at)).run() else Action.Done
                assertEquals("$at, $isClosed: ${game.pressed}", Action.Done, end)
                assertEquals(plan.draws.map { it.banner }, game.rolls)
                if (!isClosed) assertEquals("$at", expectedPutAway(plan.draws), game.putAway)
                assertNoForbiddenTaps(game)
            }

            // Or nobody does.
            val (other, before) = stopped(isClosed = true)
            val made = other.rolls.size
            val phone = FakePhone(other, PlanRunner(plan, before.done, tickets = before.tickets), Random(at))
            val end = phone.run()
            if (made > before.done) {
                assertEquals("$at", "Something was drawn before Draw ${made} (${made}A), and I didn't see the result.", (end as Action.Stop).message)
                assertEquals(made, other.rolls.size)
                assertTrue(phone.runner.unconfirmed)
            } else assertEquals("$at", Action.Done, end)
        }
        assertTrue("$inDoubt", inDoubt > 10)
    }

    /** While the user reads a notification, the loop gets no looks. */
    @Test
    fun `goes on after a long pause at any moment`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat", Banner.CATSEYE to "30k-xp", Banner.NORMAL_PLUS to "study")
        for (at in 0L..34_000L step 150) {
            val game = game(plan)
            val phone = FakePhone(game, PlanRunner(plan), Random(at))
            val end = phone.play(at) ?: phone.pause(600_000).let { phone.run() }
            assertEquals("$at: ${game.pressed}", Action.Done, end)
            assertEquals(plan.draws.map { it.banner }, game.rolls)
            assertNoForbiddenTaps(game)
        }
    }

    @Test
    fun `goes on when there are more tickets than after the last run`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat", Banner.LUCKY to "cat-cpu")
        val runner = PlanRunner(plan, tickets = mapOf(Ticket.NORMAL to 12, Ticket.LUCKY to 20))
        assertEquals(Action.Done, FakePhone(game(plan), runner).run())
        assertEquals(mapOf(Ticket.NORMAL to 19, Ticket.LUCKY to 19), runner.tickets)
    }

    @Test
    fun `stops on a wrong item and leaves it on screen`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat", Banner.LUCKY_G to "catamin-b", Banner.NORMAL_PLUS to "study")
        val catamin = Banner.LUCKY_G.item("catamin-c")!!
        val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, surprises = mapOf(1 to catamin))
        val runner = PlanRunner(plan)
        val end = FakePhone(game, runner).run() as Action.Stop
        assertEquals(Why.WRONG_ITEM, end.why)
        assertEquals("Draw 2 (2A) should be Catamin B, but the game gave Catamin C.", end.message)
        assertEquals(1, runner.done)
        assertTrue(runner.unconfirmed)
        assertEquals(catamin, game.prizeOnScreen)
        assertEquals(listOf("cat np"), game.putAway)
        // And it stays stopped.
        assertEquals(end, runner.look(Look(99_999_999, game.screen(), Spot(0, 0))))
    }

    @Test
    fun `asks about an item it has no image of`() {
        val plan = plan(Banner.LUCKY to "cat-jobs", Banner.LUCKY to "speed-up")
        fun play(answer: Boolean): Pair<FakePhone, Action> {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.LUCKY, noReference = setOf("cat-jobs"))
            val phone = FakePhone(game, PlanRunner(plan)).also { it.answer = answer }
            return phone to phone.run()
        }
        val (phone, end) = play(true)
        assertEquals(Action.Done, end)
        assertEquals(listOf("cat-jobs"), phone.questions.map { it.id })
        assertEquals(listOf("cat-jobs ok", "speed-up ok"), phone.game.putAway)

        val (no, stop) = play(false)
        assertEquals(Why.USER_SAID_NO, (stop as Action.Stop).why)
        assertTrue(no.runner.unconfirmed)
        assertEquals("cat-jobs", no.game.prizeOnScreen?.id)
    }

    @Test
    fun `the user can take a while to answer`() {
        val plan = plan(Banner.LUCKY to "cat-jobs")
        val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.LUCKY, noReference = setOf("cat-jobs"))
        val runner = PlanRunner(plan)
        var t = 0L
        fun play(until: (Action) -> Boolean): Action {
            while (true) {
                game.advance(t)
                val action = runner.look(Look(t, game.screen(), Spot(800, 240)))
                if (action is Action.Tap) game.tap(t, action.spot)
                if (until(action)) return action
                t += 150
            }
        }
        play { it is Action.AskName }
        t += 600_000
        runner.answer(true)
        assertEquals(Action.Done, play { it is Action.Stop || it == Action.Done })
        assertEquals(listOf("cat-jobs ok"), game.putAway)
    }

    @Test
    fun `stops at a name it doesn't know when it knows the expected one`() {
        val plan = plan(Banner.LUCKY to "speed-up")
        val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.LUCKY, surprises = mapOf(0 to Banner.LUCKY.item("cat-jobs")!!), noReference = setOf("cat-jobs"))
        assertEquals(Why.UNKNOWN_NAME, (FakePhone(game, PlanRunner(plan)).run() as Action.Stop).why)
        assertEquals("cat-jobs", game.prizeOnScreen?.id)
    }

    @Test
    fun `doesn't ask when there is no name to be seen`() {
        val plan = plan(Banner.LUCKY to "speed-up")
        val runner = PlanRunner(plan)
        val roll = Screen.Roll(Banner.LUCKY, emptyMap(), Spot(1098, 755), 20, 1225)
        val prize = Screen.Result(emptyList(), Spot(1283, 752), 1183..1383, null, null)
        val end = (0L..6_000L step 150).map { runner.look(Look(it, if (it < 1_000) roll else prize, Spot(800, 240))) }
        assertTrue("$end", end.none { it is Action.AskName })
        assertEquals(Why.UNKNOWN_NAME, (end.last() as Action.Stop).why)
    }

    @Test
    fun `Lucky G's way of writing 500K XP is not taken for Catfruit's`() {
        val plan = plan(Banner.CATFRUIT to "500k-xp")
        val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.CATFRUIT)
        val runner = PlanRunner(plan)
        val item = Banner.CATFRUIT.item("500k-xp")!!
        val prize = Screen.Result(game.names(item), Spot(1283, 752), 1183..1383, null, null)
        runner.look(Look(0, Screen.Roll(Banner.CATFRUIT, emptyMap(), Spot(1098, 755), 20, 1225), Spot(800, 240)))
        assertEquals(Action.Tap(Target.TRY_ONCE, Spot(1098, 755)), runner.look(Look(300, Screen.Roll(Banner.CATFRUIT, emptyMap(), Spot(1098, 755), 20, 1225), Spot(800, 240))))
        val answers = (0..5).map { runner.look(Look(6_000L + it * 150, prize, Spot(800, 240))) }
        // In the recording no prize was closed sooner than after 1.1 s.
        assertEquals(List(4) { Action.Wait } + List(2) { Action.AskName(item) }, answers)
    }

    @Test
    fun `stops when it can't go on`() {
        val catseye = plan(Banner.NORMAL_PLUS to "cat", Banner.CATSEYE to "5k-xp")
        val noTab = FakeGame(catseye, catseye.tickets.toMutableMap(), Banner.NORMAL_PLUS, missingTabs = setOf(Banner.CATSEYE))
        val end = FakePhone(noTab, PlanRunner(catseye)).run() as Action.Stop
        assertEquals(Why.NO_BANNER, end.why)
        assertEquals("Draw 2 (2A) needs the Catseye banner, and it isn't on screen.", end.message)
        assertEquals(1, noTab.rolls.size)

        val two = plan(Banner.NORMAL_PLUS to "cat", Banner.NORMAL_PLUS to "study")
        val noTickets = FakeGame(two, mutableMapOf(Ticket.NORMAL to 1, Ticket.LUCKY to 0, Ticket.LUCKY_G to 0), Banner.NORMAL_PLUS)
        assertEquals(Why.NO_TICKETS, (FakePhone(noTickets, PlanRunner(two)).run() as Action.Stop).why)
        assertEquals(1, noTickets.rolls.size)
        assertNoForbiddenTaps(noTickets)
    }

    @Test
    fun `the last lucky ticket can take its banner away`() {
        val plan = plan(Banner.LUCKY to "lil-cat", Banner.NORMAL_PLUS to "cat", Banner.LUCKY_G to "1m-xp")
        val game = FakeGame(plan, mutableMapOf(Ticket.NORMAL to 5, Ticket.LUCKY to 1, Ticket.LUCKY_G to 1), Banner.LUCKY)
        assertEquals(Action.Done, FakePhone(game, PlanRunner(plan)).run())
        assertEquals(mapOf(Ticket.NORMAL to 4, Ticket.LUCKY to 0, Ticket.LUCKY_G to 0), game.tickets)
        assertNoForbiddenTaps(game)
    }

    /** Plays with the counter showing [shown] instead of the real tickets. */
    private fun playWithCounter(game: FakeGame, runner: PlanRunner, shown: (Int) -> Int): Action {
        for (t in 0L..100_000L step 150) {
            game.advance(t)
            val screen = game.screen().let { if (it is Screen.Roll) it.copy(tickets = shown(it.tickets!!)) else it }
            when (val action = runner.look(Look(t, screen, Spot(800, 240)))) {
                is Action.Tap -> game.tap(t + 50, action.spot)
                is Action.Stop, Action.Done -> return action
                else -> Unit
            }
        }
        error("still running")
    }

    @Test
    fun `stops when more than one ticket is gone`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat", Banner.NORMAL_PLUS to "study")
        val game = game(plan)
        val end = playWithCounter(game, PlanRunner(plan)) { if (game.rolls.isEmpty()) it else it - 10 } as Action.Stop
        assertEquals(Why.WRONG_COUNT, end.why)
        assertEquals("After Draw 1 (1A) there should be 19 normal tickets, but the game shows 9.", end.message)
        assertEquals(1, game.rolls.size)
    }

    @Test
    fun `a counter that stays at 999 doesn't end the run`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat", Banner.NORMAL_PLUS to "study")
        val game = game(plan)
        assertEquals(Action.Done, playWithCounter(game, PlanRunner(plan)) { 999 })
        assertEquals(2, game.rolls.size)
        // Any other number that doesn't change does.
        assertEquals(Why.WRONG_COUNT, (playWithCounter(game(plan), PlanRunner(plan)) { 500 } as Action.Stop).why)
    }

    /** In the first run in the real game, every one of those took 3 s longer. */
    @Test
    fun `doesn't wait long to close the message after a trade`() {
        val plan = plan(Banner.NORMAL_PLUS to "study")
        val phone = FakePhone(game(plan), PlanRunner(plan))
        assertEquals(Action.Done, phone.run())
        assertEquals(2, phone.asked.count { it.target == Target.CLOSE_TRADED })
        assertTrue("${phone.t}", phone.t < 11_000)
    }

    @Test
    fun `stops when the storage is full, and goes on once there is space`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat", Banner.CATSEYE to "30k-xp", Banner.NORMAL_PLUS to "study")
        for (layout in Layout.ALL) for (at in plan.draws.indices) for (isThere in listOf(false, true)) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, layout, fullAt = setOf(at))
            // The message can also be there from the beginning.
            if (isThere) (game.screen() as Screen.Roll).tryOnce!!.let { if (at == 0) game.tap(0, it) }
            val runner = PlanRunner(plan)
            val phone = FakePhone(game, runner)
            val story = "${layout.name}, draw $at"
            val end = phone.run() as Action.Stop
            assertEquals(story, Why.STORAGE_FULL, end.why)
            assertEquals("The Cat Storage is full, so the game can't draw anything. Leave at least one empty space in it and start again.", end.message)
            assertEquals(story, at, runner.done)
            assertEquals(story, plan.draws.take(at).map { it.banner }, game.rolls)
            // The game used no ticket, so nobody has to say what became of this draw.
            assertFalse(story, runner.unconfirmed || runner.inDoubt)
            // The message stays on screen.
            assertTrue(story, game.fullOnScreen)
            assertEquals(story, "Try once!", game.pressed.last())
            assertNoForbiddenTaps(game)

            // With the message still there, the next run says the same.
            val again = PlanRunner(plan, runner.done, tickets = runner.tickets)
            assertEquals(story, end, FakePhone(game, again).run())
            game.makeRoom()
            assertEquals(story, Action.Done, FakePhone(game, PlanRunner(plan, again.done, tickets = again.tickets)).run())
            assertEquals(story, plan.draws.map { it.banner }, game.rolls)
            assertEquals(story, expectedPutAway(plan.draws), game.putAway)
        }
    }

    /** With the storage full, the game reacts at once. Waiting for a roll that doesn't come took half a minute. */
    @Test
    fun `stops soon after the storage turns out to be full`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat")
        val phone = FakePhone(FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, fullAt = setOf(0)), PlanRunner(plan))
        assertEquals(Why.STORAGE_FULL, (phone.run() as Action.Stop).why)
        assertTrue("${phone.t}", phone.t < 2_000)
        assertEquals(listOf(Target.TRY_ONCE), phone.asked.map { it.target })
    }

    /** While watching, the user can put a prize away and try again before the next look. */
    @Test
    fun `while watching, a full storage doesn't hide an unchecked prize`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat", Banner.NORMAL_PLUS to "study")
        val game = game(plan)
        val roll = Screen.Roll(Banner.NORMAL_PLUS, emptyMap(), Spot(1098, 755), 20, 1225)
        val full = Screen.StorageFull(Spot(1107, 594))
        fun play(until: Long, screen: (Long) -> Screen): Pair<PlanRunner, Action.Stop> {
            val runner = PlanRunner(plan, timing = Timing.WATCHING)
            val ends = (0L..until step 150).map { runner.look(Look(it, if (it < 1_000) roll else screen(it), Spot(800, 240))) }
            return runner to ends.last() as Action.Stop
        }
        // Its roll was there, and then the message.
        val (rolled, end) = play(8_000) { if (it < 7_000) Screen.Unknown(true) else full }
        assertEquals(Why.STORAGE_FULL, end.why)
        assertTrue(rolled.unconfirmed)
        // The screen was only covered for a moment.
        assertFalse(play(8_000) { if (it < 3_000) Screen.Unknown(true) else full }.first.unconfirmed)
        // A wrong prize was there for a moment.
        val prize = Screen.Result(game.names(Banner.NORMAL_PLUS.item("study")!!), Spot(1283, 752), 1183..1383, null, null)
        val (_, wrong) = play(12_000) { if (it < 7_000) Screen.Unknown(true) else if (it < 7_400) prize else full }
        assertEquals("Draw 1 (1A) should be Cat, but the game gave Study.", wrong.message)
        // The right one was there for one look, which isn't enough.
        val right = Screen.Result(game.names(Banner.NORMAL_PLUS.item("cat")!!), Spot(1283, 752), 1183..1383, Spot(383, 760), null)
        val (missed, closed) = play(12_000) { if (it < 7_000) Screen.Unknown(true) else if (it < 7_100) right else full }
        assertEquals("The result of Draw 1 (1A) was closed before I could check it.", closed.message)
        assertTrue(missed.unconfirmed)
    }

    @Test
    fun `gives up when the game doesn't react`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat")
        val game = game(plan)
        val phone = FakePhone(game, PlanRunner(plan), lostTaps = 1.0)
        val end = phone.run() as Action.Stop
        assertEquals("The game didn't react. I tapped \"Try once!\" 5 times.", end.message)
        assertEquals(5, phone.asked.size)
        assertFalse(phone.runner.unconfirmed)
    }

    @Test
    fun `never taps on a popup`() {
        // At every moment of a cat, an upgrade and an item draw.
        val plan = plan(Banner.NORMAL_PLUS to "cat", Banner.NORMAL_PLUS to "study", Banner.CATSEYE to "30k-xp")
        var stopped = 0
        for (at in 1_000L..36_000L step 50) {
            val game = game(plan).also { it.popupAt = at }
            val phone = FakePhone(game, PlanRunner(plan), Random(at))
            val end = phone.run()
            if (!game.popupOnScreen) continue // the plan was finished before it
            stopped++
            assertTrue("$at: $end", end is Action.Stop && end.why == Why.TIMEOUT)
            // One tap can already be on its way when the popup comes up.
            assertTrue("$at: ${game.pressed}", game.pressed.count { it == "popup" } <= 1)
        }
        assertTrue("$stopped", stopped > 400)
    }

    /** "Ok" seems dead for longer than the app waits, and then the game takes in every tap at once. */
    @Test
    fun `a late second tap on Ok can't roll ten times`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat-energy", Banner.CATSEYE to "30k-xp", Banner.CATSEYE to "special-catseye", Banner.LUCKY_G to "catamin-a")
        for (layout in Layout.ALL) for (freeze in 3_100L..7_000L step 300) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, layout, keepsLateTaps = true, okFreeze = freeze)
            val phone = FakePhone(game, PlanRunner(plan))
            assertEquals("${layout.name} $freeze", Action.Done, phone.run())
            assertTrue("Ok was tapped twice", phone.asked.count { it.target == Target.OK } > 3)
            assertEquals(plan.draws.map { it.banner }, game.rolls)
            assertNoForbiddenTaps(game)
        }
        // The danger is real: the middle of "Ok" is on "Try 10 times!" on the emulator.
        assertEquals("Try 10 times!", game(plan).nameAt(Spot(1283, 752)))
    }

    /** The last lucky ticket takes its banner away, and "Try once!" of the next one is where "Ok" was. */
    @Test
    fun `a late second tap on Ok can't roll the last ticket`() {
        val plan = plan(Banner.LUCKY to "speed-up", Banner.LUCKY_G to "1m-xp")
        for (layout in Layout.ALL) for (freeze in 3_100L..7_000L step 300) for (lucky in 1..2) {
            val tickets = mutableMapOf(Ticket.NORMAL to 1, Ticket.LUCKY to lucky, Ticket.LUCKY_G to 1)
            val game = FakeGame(plan, tickets, Banner.LUCKY, layout, keepsLateTaps = true, okFreeze = freeze)
            assertEquals("${layout.name} $freeze", Action.Done, FakePhone(game, PlanRunner(plan)).run())
            assertEquals(plan.draws.map { it.banner }, game.rolls)
        }
        val last = FakeGame(plan, mutableMapOf(Ticket.NORMAL to 1, Ticket.LUCKY to 0, Ticket.LUCKY_G to 1), Banner.NORMAL_PLUS)
        assertEquals("Try once!", last.nameAt(Spot(1283, 752)))
    }

    @Test
    fun `without a safe spot Ok is tapped only once`() {
        val plan = plan(Banner.LUCKY to "speed-up")
        val prize = Screen.Result(game(plan).names(plan.draws[0].item), Spot(1283, 752), 1183..1383, null, null)
        for (gapX in listOf(null, 1500, 1226)) {
            val runner = PlanRunner(plan)
            val roll = Screen.Roll(Banner.LUCKY, emptyMap(), Spot(1098, 755), 20, gapX)
            val actions = (0L..20_000L step 150).map { runner.look(Look(it, if (it < 1_000) roll else prize, Spot(800, 240))) }
            val taps = actions.filterIsInstance<Action.Tap>().filter { it.target == Target.OK }
            assertEquals(if (gapX == 1226) List(5) { Spot(1226, 752) } else listOf(Spot(1283, 752)), taps.map { it.spot })
            assertEquals(Why.NO_REACTION, (actions.last() as Action.Stop).why)
        }
    }

    @Test
    fun `goes on after a message that comes and goes without a roll`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat")
        val runner = PlanRunner(plan)
        val roll = Screen.Roll(Banner.NORMAL_PLUS, emptyMap(), Spot(1098, 755), 20, 1225)
        val taps = mutableListOf<Long>()
        for (t in 0L..12_000L step 150) {
            val screen = if (t in 1_000L..3_000L) Screen.Unknown(false) else roll
            if (runner.look(Look(t, screen, Spot(800, 240))) is Action.Tap) taps += t
        }
        assertEquals(2, taps.count { it < 7_000 })
        assertTrue(taps[1] >= 4_500)
    }

    @Test
    fun `while watching it waits for a slow player`() {
        val random = Random(7)
        val game = game(sample)
        val runner = PlanRunner(sample, timing = Timing.WATCHING)
        var t = 0L
        var suggested: Action.Tap? = null
        var tapAt = 0L
        var end: Action = Action.Wait
        while (end != Action.Done && end !is Action.Stop && t < 6 * 3_600_000L) {
            game.advance(t)
            end = runner.look(Look(t, game.screen(), Spot(800, 240)))
            // The player looks at the suggestion and follows it some time later.
            if (runner.due != suggested) {
                suggested = runner.due
                tapAt = t + random.nextLong(300, 45_000)
            }
            if (suggested != null && t >= tapAt) {
                game.tap(t, suggested.spot)
                tapAt = Long.MAX_VALUE
            }
            t += 150
        }
        assertEquals(Action.Done, end)
        assertEquals(sample.draws.map { it.banner }, game.rolls)
        assertNoForbiddenTaps(game)
    }

    /** The recording had such looks: the pointer's click effect hid a tab for one frame. */
    @Test
    fun `one odd look never ends the run`() {
        val plan = plan(Banner.CATSEYE to "30k-xp", Banner.NORMAL_PLUS to "cat", Banner.NORMAL_PLUS to "study", Banner.LUCKY to "cat-cpu")
        for (kind in 0 until FakePhone.ODDITIES) {
            var at = 0
            while (true) {
                val game = game(plan)
                val phone = FakePhone(game, PlanRunner(plan), oddLook = at, oddity = kind)
                assertEquals("kind $kind at look $at: ${game.pressed}", Action.Done, phone.run())
                assertEquals(plan.draws.map { it.banner }, game.rolls)
                assertEquals(expectedPutAway(plan.draws), game.putAway)
                if (at++ > phone.looks) break
            }
            assertTrue("$at", at > 200)
        }
    }

    @Test
    fun `while watching a glitch doesn't take the suggestion away`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat")
        val roll = Screen.Roll(Banner.NORMAL_PLUS, emptyMap(), Spot(1098, 755), 20, 1225)
        val runner = PlanRunner(plan, timing = Timing.WATCHING)
        for (t in 0L..60_000L step 150) {
            runner.look(Look(t, if (t % 3_000 == 1_500L) Screen.Unknown(true) else roll, Spot(800, 240)))
            if (t % 3_000 > 2_000) assertEquals(Action.Tap(Target.TRY_ONCE, Spot(1098, 755)), runner.due)
        }
    }

    @Test
    fun `leaving the game doesn't count as a roll`() {
        val plan = plan(Banner.NORMAL_PLUS to "cat")
        val roll = Screen.Roll(Banner.NORMAL_PLUS, emptyMap(), Spot(1098, 755), 20, 1225)
        for (elsewhere in listOf(Screen.Unknown(false), Screen.Unknown(true))) {
            val runner = PlanRunner(plan, timing = Timing.WATCHING)
            for (t in 0L..6_000L step 150) {
                runner.look(Look(t, if (t < 1_000) roll else elsewhere, Spot(800, 240)))
                assertEquals("$elsewhere at $t", elsewhere.inGame && t >= 1_200, runner.unconfirmed)
            }
            // Back again, with as many tickets as before.
            for (t in 6_150L..9_000L step 150) runner.look(Look(t, roll, Spot(800, 240)))
            assertFalse(runner.unconfirmed)
            assertEquals(Target.TRY_ONCE, runner.due?.target)
        }
    }

    @Test
    fun `while watching it stops after a draw outside the plan`() {
        val plan = plan(Banner.CATSEYE to "5k-xp")
        val game = game(plan)
        val runner = PlanRunner(plan, timing = Timing.WATCHING)
        val once = (game.screen() as Screen.Roll).tryOnce!!
        val taps = mapOf(3_000L to once, 9_000L to Spot(800, 240)) // on Normal+, though Catseye was suggested
        val ends = (0L..20_000L step 150).mapNotNull { t ->
            game.advance(t)
            taps[t]?.let { game.tap(t, it) }
            if (t == 2_850L) assertEquals(Target.TAB, runner.due?.target)
            runner.look(Look(t, game.screen(), Spot(800, 240))) as? Action.Stop
        }
        assertEquals("Draw 1 (1A) should be 5K XP, but the game gave Cat, which isn't on the Catseye banner.", ends.first().message)
        assertNull(runner.due)
    }

    @Test
    fun `while watching the same prize from another roll doesn't count`() {
        val plan = plan(Banner.CATSEYE to "10k-xp", Banner.LUCKY to "10k-xp")
        val game = game(plan)
        fun roll(banner: Banner, tickets: Int) = Screen.Roll(banner, emptyMap(), Spot(1098, 755), tickets, 1225)
        val prize = Screen.Result(game.names(plan.draws[0].item), Spot(1283, 752), 1183..1383, null, null)
        val runner = PlanRunner(plan, timing = Timing.WATCHING)
        // The first prize is gone between two looks, and the banner screens are there for one look each.
        val end = (0L..20_000L step 500).map {
            val screen = when (it) {
                in 0L..1_000L -> roll(Banner.CATSEYE, 20)
                8_000L -> roll(Banner.CATSEYE, 19)
                8_500L -> roll(Banner.LUCKY, 20)
                in 15_000L..16_000L -> prize
                in 17_000L..20_000L -> roll(Banner.LUCKY, 19)
                else -> Screen.Unknown(true)
            }
            runner.look(Look(it, screen, Spot(800, 240)))
        }.last()
        assertEquals("The result of Draw 1 (1A) was closed before I could check it.", (end as Action.Stop).message)
        assertEquals(0, runner.done)
        assertTrue(runner.unconfirmed)
    }

    /** Someone who knows the plan by heart and doesn't wait for suggestions. */
    private class Player(private val game: FakeGame, private val plan: Plan, private val random: Random, private val reaction: LongRange) {
        private var seen: Any? = null
        private var tapAt = 0L

        fun play(t: Long) {
            val screen = game.screen()
            val what = Triple(screen.javaClass, (screen as? Screen.Roll)?.banner, game.rolls.size)
            if (what != seen) {
                seen = what
                tapAt = t + reaction.random(random)
            }
            if (t < tapAt) return
            tapAt = t + 1_000
            val draw = plan.draws.getOrNull(game.rolls.size)
            val spot = when (screen) {
                is Screen.Roll -> if (draw == null) return else if (draw.banner == screen.banner) screen.tryOnce else screen.tabs[draw.banner]
                is Screen.Result -> screen.exchange ?: screen.trade ?: screen.ok
                is Screen.NpOrXp -> screen.np
                is Screen.NpConfirm -> screen.yes
                is Screen.TradeConfirm -> screen.yes
                is Screen.StorageFull -> screen.ok // and then the player tries again
                else -> Spot(game.layout.middle, 240)
            }
            game.tap(t, spot!!)
        }
    }

    /** In every fourth game, before which draw the storage is full. With luck of its own, so the games stay the same. */
    private fun fullBefore(run: Int, plan: Plan): Int? = Random(-1 - run).let { luck -> luck.nextInt(plan.draws.size).takeIf { luck.nextInt(4) == 0 } }

    /**
     * On a busy phone the looks can be too far apart to see every screen. The run may end then, but it must never take
     * one prize for another. Only when a whole prize went by between two looks, and the next one is what it should have
     * been, does that take until the next look at the tickets.
     */
    @Test
    fun `while watching no prize of a quick player goes unchecked`() {
        val ends = mutableMapOf<String, Int>()
        val putAway = setOf(Target.EXCHANGE, Target.TRADE, Target.OK)
        val slips = mutableListOf<String>()
        val hidden = mutableListOf<String>()
        for (run in runs) {
            val random = Random(run)
            val banners = listOf(Banner.NORMAL_PLUS, Banner.NORMAL_PLUS, Banner.CATSEYE, Banner.LUCKY, Banner.LUCKY_G)
            val plan = plan(*Array(random.nextInt(2, 8)) { banners.random(random).let { b -> b to b.pool.random(random).id } })
            val wrongAt = if (random.nextBoolean()) random.nextInt(plan.draws.size) else -1
            val wrong = plan.draws.getOrNull(wrongAt)?.let { d -> d.banner.pool.filter { it != d.item }.random(random) }
            val fullAt = fullBefore(run, plan)
            val game = FakeGame(
                plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, surprises = if (wrong == null) emptyMap() else mapOf(wrongAt to wrong), fullAt = setOfNotNull(fullAt), random = random,
            )
            val isFullFirst = fullAt != null && (wrong == null || fullAt <= wrongAt)
            // Like the recording, or worse, or with a phone and a player that don't exist.
            val speed = random.nextInt(3)
            val fair = speed == 0
            val slowest = listOf(250L, random.nextLong(300, 550), random.nextLong(300, 1_000))[speed]
            val stalls = if (speed == 2 && random.nextBoolean()) 0.02 else 0.0
            val player = Player(game, plan, random, listOf(600L..2_000L, 300L..random.nextLong(400, 2_000), 200L..random.nextLong(400, 2_000))[speed])
            val runner = PlanRunner(plan, timing = Timing.WATCHING)
            var lookAt = 0L
            var end: Action = Action.Wait
            var slip: String? = null
            var t = 0L
            while (end !is Action.Stop && end != Action.Done) {
                game.advance(t)
                if (t >= lookAt) {
                    end = runner.look(Look(t, game.screen(), Spot(800, 240)))
                    lookAt = t + if (random.nextDouble() < stalls) random.nextLong(1_000, 20_000) else random.nextLong(100, slowest)
                    val story = "run $run at $t: $end, ${runner.done} done, due ${runner.due}, after ${game.pressed}"
                    val honest = runner.done <= (if (wrong == null) game.rolls.size else minOf(wrongAt, game.rolls.size)) &&
                        (runner.due?.target !in putAway || plan.draws[runner.done - 1].item == game.prizeOnScreen)
                    if (!honest && slip == null) slip = story
                    if (end == Action.Done) assertTrue(story, runner.done == plan.draws.size && !runner.unconfirmed)
                    if (fair && end is Action.Stop) assertTrue(
                        story,
                        if (isFullFirst) end.why == Why.STORAGE_FULL && runner.done == fullAt && !runner.unconfirmed
                        else wrong != null && end.why == Why.WRONG_ITEM && runner.done == wrongAt,
                    )
                    // When two draws gave the same and only the second was seen, that hasn't come out before a full storage.
                    val isTwin = speed == 2 && runner.done in 1 until game.rolls.size && plan.draws[runner.done - 1].item == plan.draws[game.rolls.size - 1].item
                    if (end is Action.Stop && game.rolls.size > runner.done) {
                        val isTold = runner.unconfirmed || "I can't tell" in end.message || end.why == Why.STORAGE_FULL && isTwin
                        // A phone that looks about once a second can also miss a whole draw right before that.
                        if (!isTold && speed == 2 && end.why == Why.STORAGE_FULL) hidden += story else assertTrue(story, isTold)
                    }
                    assertTrue(story, t < 300_000)
                }
                player.play(t)
                t += 25
            }
            slip?.let {
                assertTrue(it, speed == 2 && end is Action.Stop)
                slips += "$it ENDED $end"
            }
            val kind = "${listOf("fair", "slow", "slowest")[speed]}${if (wrong == null) "" else ", wrong item"}"
            ends.merge("$kind: ${(end as? Action.Stop)?.why ?: "done"}", 1, Int::plus)
        }
        println("RUNS " + ends.toSortedMap() + ", ${slips.size} slips")
        slips.take(3).forEach { println("INFO $it") }
        assertTrue("$hidden", hidden.size <= 1 + runs.count() / 10_000)
    }

    /**
     * Random plans on random phones: slow, lagging, losing taps, showing nonsense. Whatever happens, no ticket is
     * wasted.
     */
    @Test
    fun `no bad luck wastes a ticket`() {
        val ends = mutableMapOf<String, Int>()
        for (run in runs) {
            val random = Random(run)
            val banners = listOf(Banner.NORMAL_PLUS, Banner.CATSEYE, Banner.LUCKY, Banner.LUCKY_G)
            val plan = plan(*Array(random.nextInt(1, 10)) { banners.random(random).let { b -> b to b.pool.random(random).id } })
            val needed = plan.draws.groupingBy { it.banner.ticket }.eachCount()
            val tickets = Ticket.entries.associateWith { (needed[it] ?: 0) + if (random.nextBoolean()) 0 else random.nextInt(0, 30) }.toMutableMap()
            val before = tickets.toMap()
            val wrongAt = if (random.nextInt(3) == 0) random.nextInt(plan.draws.size) else -1
            val wrong = if (wrongAt < 0) null else plan.draws[wrongAt].let { d -> d.banner.pool.filter { it != d.item }.random(random) }
            val first = listOf(Banner.NORMAL_PLUS, Banner.CATSEYE).random(random)
            val game = FakeGame(
                plan, tickets, first, Layout.ALL.random(random), if (wrong == null) emptyMap() else mapOf(wrongAt to wrong),
                slowness = random.nextDouble(0.7, 2.5), keepsLateTaps = random.nextBoolean(), okFreeze = if (random.nextInt(4) == 0) random.nextLong(6_000) else 0,
                fullAt = setOfNotNull(fullBefore(run, plan)), random = random,
            )
            val slowReading = random.nextInt(50, 900)
            val runner = PlanRunner(plan)
            val phone = FakePhone(
                game, runner, random, lostTaps = random.nextDouble(0.3), glitches = if (random.nextBoolean()) random.nextDouble(0.15) else 0.0,
                stalls = if (random.nextInt(4) == 0) 0.01 else 0.0, readingMs = 30..slowReading, tapMs = 10..random.nextInt(20, 600),
            )
            val end = phone.run()
            val story = "run $run: $end after ${game.pressed}"
            assertNoForbiddenTaps(game)
            // Only planned rolls, in order, and never one after an unconfirmed result.
            assertEquals(story, plan.draws.take(game.rolls.size).map { it.banner }, game.rolls)
            assertTrue(story, game.rolls.size == runner.done || (game.rolls.size == runner.done + 1 && end is Action.Stop && runner.unconfirmed))
            assertEquals(story, before.values.sum() - game.rolls.size, tickets.values.sum())
            if (wrong != null) {
                assertTrue(story, end is Action.Stop && runner.done <= wrongAt)
                assertTrue(story, game.putAway.size <= wrongAt)
                if ((end as Action.Stop).why == Why.WRONG_ITEM) assertEquals(story, wrong, game.prizeOnScreen)
            }
            if (end == Action.Done) assertEquals(story, expectedPutAway(plan.draws), game.putAway)
            assertEquals(story, end is Action.Stop && end.why == Why.STORAGE_FULL, game.fullOnScreen)
            if (game.fullOnScreen) assertTrue(story, game.rolls.size == runner.done && !runner.unconfirmed && !runner.inDoubt)
            assertFalse(story, "Ok, it's full" in game.pressed)
            ends.merge(if (wrong != null) "wrong item: ${(end as Action.Stop).why}" else if (end is Action.Stop) "stopped: ${end.why}" else "done", 1, Int::plus)
        }
        println("RUNS " + ends.toSortedMap())
        assertTrue(ends.toString(), ends.getValue("done") > runs.count() * 2 / 5)
    }

    /** The same bad luck, and a user who stops the app at random moments and starts it again. */
    @Test
    fun `no bad luck wastes a ticket when the app is stopped and started again`() {
        val ends = mutableMapOf<String, Int>()
        for (run in runs) {
            val random = Random(run)
            val banners = listOf(Banner.NORMAL_PLUS, Banner.CATSEYE, Banner.LUCKY, Banner.LUCKY_G)
            val plan = plan(*Array(random.nextInt(2, 8)) { banners.random(random).let { b -> b to b.pool.random(random).id } })
            val game = FakeGame(
                plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, Layout.ALL.random(random), slowness = random.nextDouble(0.7, 2.5),
                keepsLateTaps = random.nextBoolean(), okFreeze = if (random.nextInt(4) == 0) random.nextLong(6_000) else 0,
                fullAt = setOfNotNull(fullBefore(run, plan)), random = random,
            )
            var done = 0
            var tickets = emptyMap<Ticket, Int>()
            var end: Action? = null
            var starts = 0
            while (end != Action.Done && starts++ < 8) {
                val runner = PlanRunner(plan, done, tickets = tickets)
                val phone = FakePhone(
                    game, runner, random, lostTaps = random.nextDouble(0.3), glitches = if (random.nextBoolean()) random.nextDouble(0.1) else 0.0,
                    readingMs = 30..random.nextInt(50, 900), tapMs = 10..random.nextInt(20, 600),
                )
                val before = game.rolls.size
                end = if (starts < 5) phone.play(random.nextLong(60_000)) else phone.run()
                val story = "run $run, start $starts: $end, ${runner.done} done after ${game.pressed}"
                assertNoForbiddenTaps(game)
                assertEquals(story, plan.draws.take(game.rolls.size).map { it.banner }, game.rolls)
                // One that nobody told it about has to be found before the next.
                if (before > done) assertEquals(story, before, game.rolls.size)
                else if (game.rolls.size > runner.done) assertTrue(story, game.rolls.size == runner.done + 1 && (runner.unconfirmed || runner.inDoubt))
                done = runner.done
                tickets = runner.tickets.toMap()
                // The app asks what became of a draw it isn't sure about, and sometimes doesn't get an answer.
                if (done < game.rolls.size && random.nextInt(3) > 0) tickets = tickets + (plan.draws[done++].banner.ticket.let { it to tickets.getValue(it) - 1 })
                // It can put away a prize that it knows about.
                if (game.fullOnScreen) game.makeRoom() else if (done == game.rolls.size && random.nextBoolean()) game.waitForPrize() else game.backToBanners()
            }
            ends.merge("${end.let { if (it is Action.Stop) it.why else it }} after $starts", 1, Int::plus)
        }
        println("RUNS " + ends.toSortedMap())
    }
}
