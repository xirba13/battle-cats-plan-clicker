package io.github.xirba13.planclicker.core

import io.github.xirba13.planclicker.core.FakePhone.Companion.behindCard
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Only watching, while somebody makes ten draws at once. */
class TenWatcherTest {
    private val modes = Mode.entries.filter { it.makesTens }
    private val runs = (System.getenv("RANDOM_RUNS") ?: "0-2000").split("-").let { (from, to) -> from.toInt() until to.toInt() }

    private val cat = Banner.NORMAL_PLUS.item("cat")!!
    private val study = Banner.NORMAL_PLUS.item("study")!!

    private fun plan(draws: List<Pair<Banner, Item>>, tickets: Int = 500) = Plan(
        "https://example.test/#s=1&t=$tickets.$tickets.$tickets", 1, "", Ticket.entries.associateWith { tickets },
        draws.mapIndexed { i, (banner, item) -> Draw("${i + 1}A", banner, item, 100L + i, false) },
    )

    private fun plan(vararg rows: Pair<Banner, Int>, tickets: Int = 500, random: Random = Random(1)) =
        plan(rows.flatMap { (banner, n) -> List(n) { banner to banner.pool.random(random) } }, tickets)

    /** What a player is like. All of it in milliseconds, or how likely it is. */
    private class Habits(
        val reaction: LongRange = 500L..1_500L,
        /** "Ok" and the animation don't need any thought. Someone can tap there on and on. */
        val mash: LongRange = reaction,
        /** A finger stays on a button for so long, and only then the game does something. */
        val hold: LongRange = 50L..150L,
        /** Taps where the arrow points, and nowhere else. */
        val follows: Boolean = false,
        val answers: LongRange = 1_000L..1_000L,
        /** Goes on playing while the app asks something. */
        val ignoresQuestions: Boolean = false,
        val usesOtherButton: Double = 0.0,
        val exchangesByHand: Double = 0.0,
        val visitsStorage: Double = 0.0,
    )

    /** A player with a pretend game, and the app that watches both. */
    private class Table(
        val game: FakeGame, val plan: Plan, var watcher: Follower, private val random: Random, private val habits: Habits,
        private val every: LongRange = 150L..160L, private val stalls: Double = 0.0, var t: Long = 0, private val mode: Mode = Mode.TEN_BY_TEN,
        /** When the app doesn't look. */
        private val isBlind: (FakeGame) -> Boolean = { false },
    ) {
        val told = mutableListOf<List<Int>>()
        val pointed = mutableListOf<Target>()
        var question: Action? = null

        /** Draws were made while the app waited for an answer. It can't see those. */
        var drewWhileAsked = false
        private var drawnBefore = 0
        private var answerAt = 0L
        private var lookAt = t
        private var seen: Any? = null
        private var tapAt = 0L
        private var finger: Pair<Spot, Long>? = null
        private var wantsRoom = false
        private var isCovered = false

        /** While a finger is on a button or a tab, that one looks different, and the app doesn't know it like that. */
        fun screen(): Screen {
            val shown = game.screen()
            val touched = finger?.first ?: return shown
            fun Spot?.ifFree() = takeIf { it != touched }
            return when (shown) {
                is Screen.Unknown -> shown
                is Screen.Result -> shown.copy(exchange = null, trade = null, isPressed = true)
                is Screen.Roll -> if (touched == shown.storage) Screen.Unknown(true) else shown.copy(
                    tabs = shown.tabs.filterValues { it != touched }, tryOnce = shown.tryOnce.ifFree(), tryTen = shown.tryTen.ifFree(),
                )
                is Screen.Storage -> if (touched == shown.back) Screen.Unknown(false) else shown.copy(useAll = shown.useAll.ifFree(), exchangeAll = shown.exchangeAll.ifFree())
                is Screen.UseAll -> if (touched == shown.no) Screen.Unknown(false) else shown.copy(trade = shown.trade.ifFree())
                else -> Screen.Unknown(false)
            }
        }

        fun play(until: Long): Action? {
            while (t < until) {
                game.advance(t)
                finger?.let { (spot, up) ->
                    if (t >= up) {
                        finger = null
                        game.tap(t, spot)
                    }
                }
                val open = question
                if (open != null) {
                    if (t >= answerAt) {
                        question = null
                        if (game.rolls.size > drawnBefore) drewWhileAsked = true
                        watcher.answer(
                            when (open) {
                                is Action.AskPrizes -> open.places.all { game.given.getOrNull(it) == plan.draws[it].item }
                                else -> game.prizeOnScreen == (open as Action.AskName).expected || game.prizeOnScreen == null
                            },
                        )
                        isCovered = true
                        lookAt = t
                    }
                } else if (t >= lookAt && !isBlind(game)) {
                    lookAt = t + if (random.nextDouble() < stalls) random.nextLong(1_000, 12_000) else every.random(random)
                    val shown = screen().let { if (isCovered) it.behindCard() else it }
                    isCovered = false
                    val action = watcher.look(Look(t, shown, Spot(game.layout.middle, 240)))
                    check(t)
                    when (action) {
                        is Action.Stop, Action.Done -> return action
                        is Action.AskPrizes, is Action.AskName -> {
                            question = action
                            drawnBefore = game.rolls.size
                            answerAt = t + habits.answers.random(random)
                            (action as? Action.AskPrizes)?.let { told += it.places }
                        }
                        is Action.Tap, Action.Wait -> Unit
                    }
                }
                if (question == null || habits.ignoresQuestions) act()
                t += 25
            }
            return null
        }

        /** What the app says is true, and nothing that it points at does harm. */
        private fun check(t: Long) {
            val due = watcher.due ?: return
            if (due.target != pointed.lastOrNull()) pointed += due.target
            val button = game.nameAt(due.spot)
            val story = "at $t: $due on $button, ${watcher.done} done, draw ${watcher.number}, after ${game.pressed.takeLast(14)}"
            assertTrue(story, mode.allows(due.target) && (button == null || !FakeGame.isForbidden(button, mode)))
            val prize = game.prizeOnScreen ?: return
            if (due.target in setOf(Target.OK, Target.EXCHANGE, Target.TRADE) && watcher.isChecked) assertEquals(story, prize, plan.draws[watcher.number - 1].item)
        }

        private fun act() {
            if (finger != null) return
            val screen = game.screen()
            val what = Triple(screen.javaClass, (screen as? Screen.Roll)?.banner, game.putAway.size to game.rolls.size)
            val due = watcher.due
            val now = if (habits.follows) due else what
            // Which button exchanges a prize depends on what it is.
            val isExchange = screen is Screen.Result && mode.exchanges && (screen.exchange ?: screen.trade) != null
            val pace = if (screen is Screen.Result && !isExchange || screen is Screen.Unknown || screen is Screen.Sent) habits.mash else habits.reaction
            if (now != seen) {
                seen = now
                tapAt = t + pace.random(random)
            }
            if (t < tapAt) return
            tapAt = t + maxOf(1_000, pace.last)
            (if (habits.follows) due?.spot else choice(screen))?.let { finger = it to t + habits.hold.random(random) }
        }

        /** Someone who knows the plan by heart. */
        private fun choice(screen: Screen): Spot? = when (screen) {
            is Screen.Roll -> {
                val place = game.rolls.size
                val draw = plan.draws.getOrNull(place)
                val ten = screen.tryTen?.takeIf { place + 10 <= plan.draws.size && plan.areTenAt(place) }
                when {
                    draw == null -> null
                    wantsRoom || random.nextDouble() < habits.visitsStorage -> screen.storage.also { wantsRoom = false }
                    screen.banner != draw.banner -> screen.tabs[draw.banner]
                    ten != null && random.nextDouble() >= habits.usesOtherButton -> ten
                    else -> screen.tryOnce
                }
            }
            is Screen.Result -> (screen.exchange ?: screen.trade)?.takeIf { random.nextDouble() < habits.exchangesByHand } ?: screen.ok
            is Screen.NpOrXp -> screen.np
            is Screen.NpConfirm -> screen.yes
            is Screen.TradeConfirm -> screen.yes
            is Screen.Sent -> screen.ok
            is Screen.StorageFull -> screen.ok.also { wantsRoom = true }
            is Screen.Storage -> if (game.storage.any { it.kind == ItemKind.UPGRADE }) screen.useAll else screen.exchangeAll ?: screen.back
            is Screen.UseAll -> screen.trade ?: screen.no
            is Screen.TradeAll -> screen.yes
            is Screen.ExchangeAll -> screen.np
            is Screen.ExchangeAllConfirm -> screen.yes
            is Screen.Unknown, Screen.Traded -> Spot(game.layout.middle, 240)
        }
    }

    @Test
    fun `leads through a whole plan`() {
        for (tickets in listOf(500, 999, 1_004, 1_015)) for (mode in modes) for (layout in Layout.ALL) for (stored in listOf(0, 30)) {
            val plan = plan(Banner.NORMAL_PLUS to 23, Banner.LUCKY_G to 11, Banner.CATSEYE to 2, tickets = tickets)
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.CATSEYE, layout, space = 45, stored = List(stored) { listOf(cat, study)[it % 2] })
            val table = Table(game, plan, TenWatcher(plan, mode = mode), Random(1), Habits(follows = true), mode = mode)
            assertEquals("$mode, ${layout.name}, $stored: ${game.pressed.takeLast(12)}", Action.Done, table.play(900_000))
            assertEquals(plan.draws.map { it.banner }, game.rolls)
            assertEquals(listOf(10, 10, 1, 1, 1, 10, 1, 1, 1), game.pulls)
            val away = mapOf(ItemKind.CAT to "np", ItemKind.UPGRADE to "trade", ItemKind.ITEM to "ok")
            assertEquals(plan.draws.map { if (mode.exchanges) away.getValue(it.item.kind) else "ok" }, game.putAway.map { it.substringAfter(" ") })
            assertEquals(plan.draws.size, table.watcher.done)
            assertEquals(emptyList<Any>(), table.told)
            assertTrue(game.pressed.none { FakeGame.isForbidden(it, mode) })
            // What was there before is still there, unless the mode empties it.
            assertEquals(stored > 0 && !mode.exchanges, game.emptyings > 0)
            if (mode.exchanges) assertEquals(stored, game.storage.size)
        }
    }

    @Test
    fun `doesn't lead into the storage if everything is exchanged`() {
        val plan = plan(Banner.NORMAL_PLUS to 12)
        for (at in listOf(0, 10)) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, fullAt = setOf(at))
            val table = Table(game, plan, TenWatcher(plan, mode = Mode.TEN_EXCHANGED), Random(1), Habits(follows = true), mode = Mode.TEN_EXCHANGED)
            val end = table.play(900_000) as Action.Stop
            assertEquals(Why.STORAGE_FULL to "The Cat Storage is too full for the next draws. Leave at least 10 empty spaces in it and start again.", end.why to end.message)
            assertEquals(Triple(at, at, 0), Triple(game.rolls.size, table.watcher.done, table.watcher.unchecked))
            assertTrue(table.pointed.none { it.isForStorage })
            assertTrue(game.fullOnScreen)
        }
    }

    @Test
    fun `says which draw it's about`() {
        val plan = plan(List(12) { Banner.NORMAL_PLUS to if (it % 3 == 0) study else cat })
        val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
        val watcher = TenWatcher(plan)
        val table = Table(game, plan, watcher, Random(1), Habits(follows = true))
        val said = mutableListOf<Triple<String, Int, Boolean>>()
        while (table.play(table.t + 25) == null) said += Triple(table.screen().javaClass.simpleName, watcher.number, watcher.isChecked)
        for (number in 1..12) {
            assertTrue("$number", said.any { it == Triple("Result", number, true) })
            // Only until the name can be read.
            assertTrue("$number", said.count { (what, n, checked) -> what == "Result" && n == number && !checked } <= 7)
        }
        assertTrue(said.filter { it.first == "Sent" }.all { it.second in 11..12 && it.third })
        assertEquals(listOf(11, 12), said.filter { it.first == "Sent" }.map { it.second }.distinct())
        // On the banner screen it's about the next one.
        assertEquals(setOf(1, 11, 12), said.filter { it.first == "Roll" && !it.third }.map { it.second }.toSet())
    }

    /** The tab looks different while a finger is on it, as if it had gone away with its last ticket. */
    @Test
    fun `whoever takes a while to tap on a tab isn't asked anything`() {
        // With the same tickets, and with other ones that the app has already seen.
        for (rows in listOf(listOf(Banner.NORMAL_PLUS, Banner.CATSEYE), listOf(Banner.LUCKY_G, Banner.NORMAL_PLUS, Banner.LUCKY_G))) {
            val plan = plan(*rows.map { it to 2 }.toTypedArray())
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.CATSEYE)
            val table = Table(game, plan, TenWatcher(plan), Random(1), Habits(reaction = 2_500L..4_000L, hold = 300L..1_200L, follows = true))
            assertEquals("$rows, ${table.told}", Action.Done, table.play(900_000))
            assertEquals("$rows", emptyList<Any>(), table.told)
            assertEquals(plan.draws.size, table.watcher.done)
        }
    }

    /** The storage's doors look like the beginning of a roll. */
    @Test
    fun `a look into the storage is no draw`() {
        val plan = plan(Banner.LUCKY_G to 2)
        val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.CATSEYE, stored = listOf(cat))
        val watcher = TenWatcher(plan)
        var t = 0L
        fun watch(ms: Long) = repeat((ms / 150).toInt()) {
            game.advance(t)
            assertEquals(Action.Wait, watcher.look(Look(t, game.screen(), Spot(800, 240))))
            t += 150
        }
        watch(1_000)
        game.tap(t, (game.screen() as Screen.Roll).storage!!)
        watch(4_000)
        assertTrue(game.isInStorage)
        assertEquals(0, watcher.unchecked)
        game.tap(t, (game.screen() as Screen.Storage).back)
        watch(1_000)
        assertEquals(0, watcher.unchecked)
        watch(3_000)
        // The app hasn't seen these tickets before.
        game.tap(t, (game.screen() as Screen.Roll).tabs.getValue(Banner.LUCKY_G))
        watch(4_000)
        assertEquals(Target.TRY_ONCE, watcher.due?.target)
        assertEquals(500, watcher.tickets[Ticket.LUCKY_G])
    }

    @Test
    fun `asks about a name that it has no picture of`() {
        val plan = plan(List(12) { Banner.NORMAL_PLUS to if (it == 4 || it == 11) study else cat })
        for (isRight in listOf(true, false)) {
            val game = FakeGame(
                plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, surprises = if (isRight) emptyMap() else mapOf(4 to Banner.NORMAL_PLUS.item("research")!!),
                noReference = setOf("study", "research"),
            )
            val watcher = TenWatcher(plan)
            val table = Table(game, plan, watcher, Random(1), Habits(follows = true, answers = 500L..9_000L))
            val questions = mutableListOf<Int>()
            var end: Action? = null
            while (end == null) {
                end = table.play(table.t + 25)
                if (table.question is Action.AskName && questions.lastOrNull() != watcher.number) questions += watcher.number
            }
            assertEquals(emptyList<Any>(), table.told)
            if (isRight) {
                assertEquals(Action.Done, end)
                assertEquals(listOf(5, 12), questions)
                assertEquals(12, watcher.done)
            } else {
                assertEquals(Why.USER_SAID_NO, (end as Action.Stop).why)
                assertEquals(listOf(5), questions)
                assertEquals(4, watcher.done)
                assertEquals(6, watcher.unchecked)
            }
        }
    }

    /** The game shows 999 for any more, too. So around that, only the prizes tell that there were ten. */
    @Test
    fun `asks about the prizes that a quick player closed`() {
        for (tickets in listOf(500) + (995..1_012)) {
            val plan = plan(List(10) { Banner.NORMAL_PLUS to if (it % 2 == 0) study else cat } + List(2) { Banner.LUCKY_G to Banner.LUCKY_G.pool[it] }, tickets)
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            val watcher = TenWatcher(plan)
            val table = Table(game, plan, watcher, Random(1), Habits(follows = true))
            while (watcher.done < 6) assertEquals(null, table.play(table.t + 25))
            game.closePrizes(9)
            assertEquals("$tickets", Action.Done, table.play(600_000))
            assertEquals("$tickets", 1, table.told.size)
            // At most the one on screen was still seen.
            assertTrue("$tickets, ${table.told}", table.told[0].last() == 9 && table.told[0].first() in 6..7)
            assertEquals(12, watcher.done)
        }
    }

    /** Other tickets don't tell anything about the last ten draws. So the app only asks once it's back on their banner. */
    @Test
    fun `also asks when the player looks at another banner first`() {
        for (tickets in listOf(500, 999, 1_004, 1_012)) {
            val plan = plan(Banner.NORMAL_PLUS to 12, tickets = tickets)
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            val table = Table(game, plan, TenWatcher(plan), Random(1), Habits(follows = true))
            while (table.watcher.done < 6) assertEquals(null, table.play(table.t + 25))
            game.closePrizes(9)
            game.banner = Banner.LUCKY
            assertEquals("$tickets", Action.Done, table.play(600_000))
            assertTrue("$tickets, ${table.told}", table.told.size == 1 && table.told[0].last() == 9 && table.told[0].first() in 6..7)
            assertEquals("$tickets", listOf(10, 1, 1), game.pulls)
        }
    }

    /** After a run that tapped, stopped at any moment. If nothing was checked yet, 999 before and after doesn't tell that there was a roll. */
    @Test
    fun `asks about all prizes that were closed between two runs around 999`() {
        for (mode in modes) for (tickets in 995..1_012) for (at in 6_000L..30_000L step 700) {
            val plan = plan(Banner.NORMAL_PLUS to 12, tickets = tickets)
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            val first = PlanRunner(plan, mode = mode)
            FakePhone(game, first).play(at)
            val unchecked = first.unchecked
            if (unchecked < 2 || unchecked == 10 && tickets >= 1_009) continue
            game.backToBanners()
            val table = Table(game, plan, TenWatcher(plan, first.done, first.tickets.toMap(), unchecked, mode), Random(1), Habits(follows = true), t = at + 2_000, mode = mode)
            val story = "$mode, $tickets, $at: ${first.done} done, $unchecked unchecked"
            assertEquals(story, Action.Done, table.play(600_000))
            assertEquals(story, listOf((first.done until first.done + unchecked).toList()), table.told)
            assertEquals(story, listOf(10, 1, 1), game.pulls)
        }
    }

    /** It was gone before the app looked. But a question about it came up, so there was one, and it was a cat or an upgrade. */
    @Test
    fun `a question tells about a prize that nobody has read`() {
        val pool = Banner.NORMAL_PLUS.pool
        val plan = plan((pool.take(9) + pool.first { it.kind == ItemKind.UPGRADE }).map { Banner.NORMAL_PLUS to it })
        for (missed in 0..9) {
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            val table = Table(
                game, plan, TenWatcher(plan, mode = Mode.TEN_EXCHANGED), Random(1), Habits(exchangesByHand = 1.0), mode = Mode.TEN_EXCHANGED,
                isBlind = { it.prizeOnScreen != null && it.putAway.size == missed },
            )
            assertEquals("$missed", Action.Done, table.play(600_000))
            assertEquals("$missed", listOf(listOf(missed)), table.told)
        }
    }

    /** Whoever stops the app in the middle of ten prizes isn't asked about the ones before. A short gap at a question doesn't matter. */
    @Test
    fun `counts every prize at once`() {
        val (axe, tank) = Banner.NORMAL_PLUS.pool.filter { it.kind == ItemKind.CAT && it != cat }
        for (mode in modes) for (gap in listOf(0, 600)) {
            // Nearly each of them could also be a later one.
            val plan = plan(listOf(cat, cat, study, axe, cat, study, study, tank, cat, cat).map { Banner.NORMAL_PLUS to it })
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS)
            var before = 0L // the last time without a question
            lateinit var table: Table
            table = Table(
                game, plan, TenWatcher(plan, mode = mode), Random(1), Habits(reaction = 1_000L..1_500L, exchangesByHand = if (mode.exchanges) 1.0 else 0.0), mode = mode,
                isBlind = { if (!it.isExchanging) before = table.t; table.t - before in 1 until gap },
            )
            while (table.play(table.t + 25) == null) assertTrue("$mode, $gap ms: ${table.watcher.done} of ${game.putAway}", table.watcher.done >= game.putAway.size)
            assertEquals(10, table.watcher.done)
        }
    }

    /** Random players on random phones. Whatever they do, the app may not claim anything that isn't so. */
    @Test
    fun `nothing that a player does goes unnoticed`() = play(isFull = false)

    /** With about as many tickets as the game can show, or more. There, nobody could notice what a player does between two looks. */
    @Test
    fun `nothing goes unnoticed around 999`() = play(isFull = true)

    private fun play(isFull: Boolean) {
        val ends = sortedMapOf<String, Int>()
        val slips = mutableListOf<String>()
        val alarms = mutableListOf<String>()
        val lost = mutableListOf<String>()
        var questions = 0
        for (run in runs) {
            val random = Random(run)
            val banners = listOf(Banner.NORMAL_PLUS, Banner.CATSEYE, Banner.LUCKY, Banner.LUCKY_G)
            val few = random.nextInt(4) == 0
            val rows = List(random.nextInt(1, 4)) { banners.random(random) to listOf(random.nextInt(1, 5), random.nextInt(8, 24)).random(random) }
            val plan = plan(rows.flatMap { (b, n) -> List(n) { b to if (few) b.pool.take(2).random(random) else b.pool.random(random) } })
            val wrongAt = if (random.nextInt(3) == 0) random.nextInt(plan.draws.size) else -1
            val wrong = plan.draws.getOrNull(wrongAt)?.let { d -> d.banner.pool.filter { it != d.item }.random(random) }
            val needed = plan.draws.groupingBy { it.banner.ticket }.eachCount()
            val tickets = Ticket.entries.associateWith { (needed[it] ?: 0) + if (random.nextBoolean()) 0 else random.nextInt(0, 30) }.toMutableMap()
            // With luck of its own, so the games stay the same.
            if (isFull) Random(-1 - run).let { luck -> for (it in Ticket.entries) tickets[it] = luck.nextInt(985, 1_025) }
            val mode = modes.random(random)
            val space = if (mode.exchanges) 200 else random.nextInt(10, 60) // there a full storage would be the end
            val game = FakeGame(
                plan, tickets, listOf(Banner.NORMAL_PLUS, Banner.CATSEYE).random(random), Layout.ALL.random(random),
                if (wrong == null) emptyMap() else mapOf(wrongAt to wrong), space = space, stored = List(random.nextInt(minOf(space, 60))) { listOf(cat, study).random(random) },
                random = random,
            )
            val kind = random.nextInt(4).let { if (isFull && it == 2) 1 else it }
            val exchanging = if (mode.exchanges) listOf(0.8, 1.0).random(random) else 0.0
            val habits = when (kind) {
                0 -> Habits(reaction = 300L..2_000L, follows = true)
                1 -> Habits(reaction = 250L..1_500L, exchangesByHand = exchanging)
                2 -> Habits(
                    reaction = 200L..800L, mash = 0L..random.nextLong(50, 400), hold = 30L..100L, answers = 500L..20_000L, ignoresQuestions = random.nextBoolean(),
                    exchangesByHand = exchanging,
                )
                else -> Habits(
                    reaction = 200L..2_000L, hold = 50L..random.nextLong(100, 1_200), answers = 500L..5_000L, ignoresQuestions = random.nextBoolean(),
                    usesOtherButton = random.nextDouble(0.5), exchangesByHand = maxOf(exchanging, random.nextDouble(0.3)), visitsStorage = random.nextDouble(0.1),
                )
            }
            val slow = kind > 0 && random.nextInt(3) == 0 && !isFull
            val table = Table(
                game, plan, TenWatcher(plan, mode = mode), random, habits, every = if (slow) 150L..random.nextLong(200, 600) else 150L..165L,
                stalls = if (slow && random.nextBoolean()) 0.01 else 0.0, mode = mode,
            )
            val end = table.play(1_800_000)
            val watcher = table.watcher
            val story = "run $run, $mode, player $kind${if (slow) ", slow" else ""}: $end, ${watcher.done} done, ${watcher.unchecked} unchecked of ${plan.draws.size}, wrong at $wrongAt, told ${table.told}, pulls ${game.pulls}, after ${game.pressed.takeLast(14)}"
            assertTrue(story, end != null || table.drewWhileAsked)
            // Someone can say yes to what a phone that hardly looks made up.
            assertTrue(story, watcher.done <= game.rolls.size || slow && table.told.isNotEmpty())
            if (end == Action.Done) assertEquals(story, plan.draws.size, watcher.done)
            if (kind < 2 && !slow) {
                // Nothing special about these. So it comes out exactly as it was, without any question.
                assertEquals(story, emptyList<Any>(), table.told)
                assertEquals(story, if (wrong == null) plan.draws.size else wrongAt, watcher.done)
                assertEquals(story, if (wrong == null) null else Why.WRONG_ITEM, (end as? Action.Stop)?.why)
            }
            val isFalse = end is Action.Stop && (wrong == null || game.rolls.size <= wrongAt)
            when {
                // Whoever goes on playing while there's a question on screen can confuse it.
                table.drewWhileAsked -> if (isFalse) lost += "$story, played on"
                wrong != null && watcher.done > wrongAt || watcher.done > game.rolls.size -> slips += story
                // On a phone that hardly looks, it can lose track of what was drawn. Then it says so.
                isFalse && ((end as Action.Stop).why == Why.RESULT_MISSED || slow && end.why == Why.NO_BANNER) -> lost += story
                isFalse -> alarms += story
            }
            questions += table.told.size
            ends.merge("$kind${if (wrong == null) "" else ", wrong item"}: ${(end as? Action.Stop)?.why ?: "done"}", 1, Int::plus)
        }
        println("RUNS $ends, $questions questions, ${alarms.size} false alarms, ${slips.size} slips, lost track ${lost.size} times, ${lost.count { "slow" !in it && "played on" !in it }} of them without a reason")
        (slips + alarms + lost.filter { "slow" !in it && "played on" !in it }).take(8).forEach { println("INFO $it") }
        assertTrue(alarms.count { "slow" !in it } <= runs.count() / 2_000)
        assertTrue("${alarms.size}", alarms.size <= maxOf(3, runs.count() / 200))
        assertTrue("${slips.size}", slips.size <= maxOf(2, runs.count() / 300))
        assertTrue("${lost.size}", lost.size <= runs.count() / 25)
    }

    /** The user stops the app at any moment. Then it goes on, watching again or tapping, and in either mode. */
    @Test
    fun `can be stopped and started again, watching or tapping`() {
        val ends = sortedMapOf<String, Int>()
        val odd = mutableListOf<String>()
        for (run in runs step 4) {
            val random = Random(run)
            val banners = listOf(Banner.NORMAL_PLUS, Banner.CATSEYE, Banner.LUCKY_G)
            val rows = List(random.nextInt(1, 4)) { banners.random(random) to listOf(random.nextInt(1, 5), random.nextInt(8, 16)).random(random) }
            val plan = plan(rows.flatMap { (b, n) -> List(n) { b to b.pool.random(random) } })
            val usual = modes.random(random)
            val space = random.nextInt(12, 60) + if (usual.exchanges) 100 else 0
            val game = FakeGame(plan, plan.tickets.toMutableMap(), Banner.NORMAL_PLUS, space = space, stored = List(random.nextInt(minOf(space, 60))) { listOf(cat, study).random(random) }, random = random)
            var done = 0
            var unchecked = 0
            var tickets = emptyMap<Ticket, Int>()
            var end: Action? = null
            var t = 0L
            val story = mutableListOf<String>()
            while (end != Action.Done && end !is Action.Stop && story.size < 9) {
                val before = game.rolls.size
                val until = t + if (story.size < 6) random.nextLong(40_000) else 1_800_000
                val watcher: Follower
                val mode = if (usual.exchanges) modes.random(random) else usual
                if (random.nextInt(3) > 0) {
                    watcher = TenWatcher(plan, done, tickets, unchecked, mode)
                    val habits = Habits(reaction = 400L..1_500L, follows = random.nextBoolean(), exchangesByHand = if (mode.exchanges) 1.0 else 0.0)
                    val table = Table(game, plan, watcher, random, habits, t = t, mode = mode)
                    end = table.play(until)
                    // A question that nobody has answered yet comes again.
                    t = table.t
                    story += "$mode, watched to $t: $end, told ${table.told}"
                } else {
                    val runner = PlanRunner(plan, done, tickets = tickets, mode = mode, unchecked = unchecked)
                    val phone = FakePhone(game, runner, random, startAt = t)
                    watcher = runner
                    end = phone.play(until)
                    t = phone.t
                    story += "$mode, tapped to $t: $end, told ${phone.told.map { plan.draws.indexOf(it) }}"
                }
                done = watcher.done
                tickets = watcher.tickets.toMap()
                unchecked = watcher.unchecked
                story[story.size - 1] += ", $done done, $unchecked unchecked of ${game.rolls.size}"
                val all = "run $run, plan ${plan.draws.size}, pulls ${game.pulls}: $story"
                assertTrue(all, done <= game.rolls.size)
                assertEquals(all, plan.draws.take(game.rolls.size).map { it.banner }, game.rolls)
                t += random.nextLong(1_000, 8_000)
                // When it was stopped right after a tap, the app doesn't know about that draw. It then waits for the banner screen.
                if (before > done + unchecked) game.backToBanners()
                // Between two runs the user can put some prizes away.
                if (game.isInStorage) game.backToBanners() else if (random.nextInt(5) == 0) game.closePrizes(random.nextInt(1, 12))
            }
            val all = "run $run, plan ${plan.draws.size}, pulls ${game.pulls}: $story"
            if (end != Action.Done) odd += all else assertEquals(all, plan.draws.size, game.rolls.size)
            ends.merge("${(end as? Action.Stop)?.why ?: if (end == Action.Done) "done" else "not finished"}", 1, Int::plus)
        }
        println("RUNS $ends, ${odd.size} odd")
        odd.take(4).forEach { println("INFO $it") }
        assertTrue("${odd.size}", odd.size <= runs.count() / 200)
    }
}
