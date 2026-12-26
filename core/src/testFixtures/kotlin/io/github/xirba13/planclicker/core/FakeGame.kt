package io.github.xirba13.planclicker.core

import kotlin.random.Random

/** Where things are on a screen 900 px high. Tabs hang from the left edge, roll buttons from the right, prizes from the middle. */
class Layout(val name: String, val left: Int, val right: Int) {
    val middle = (left + right) / 2

    companion object {
        val ALL = listOf(Layout("emulator", 0, 1600), Layout("redmi note 12", 126, 1875), Layout("redmi note 8t", 101, 1850))
    }
}

/**
 * A pretend Battle Cats that can really lose tickets: buttons sit where the real ones do, screens take as long to
 * change, and a tap acts on whatever is on screen when it arrives.
 */
class FakeGame(
    private val plan: Plan,
    val tickets: MutableMap<Ticket, Int>,
    var banner: Banner,
    val layout: Layout = Layout.ALL[0],
    /** What the game gives, where it isn't what the plan says: draw number (from 0) to item. */
    private val surprises: Map<Int, Item> = emptyMap(),
    private val slowness: Double = 1.0,
    /** Taps made while the screen changes act on the next screen instead of being ignored. */
    private val keepsLateTaps: Boolean = false,
    /** How long "Ok" seems to do nothing. */
    private val okFreeze: Long = 0,
    private val missingTabs: Set<Banner> = emptySet(),
    private val noReference: Set<String> = emptySet(),
    /** Before these draws, counted from 0, the storage is full, until someone makes room. */
    fullAt: Set<Int> = emptySet(),
    private val random: Random = Random(1),
) {
    private class Button(val name: String, val x: IntRange, val y: IntRange, val press: (Long) -> Unit) {
        val spot get() = Spot((x.first + x.last) / 2, (y.first + y.last) / 2)
    }

    private sealed interface State {
        data object Banners : State
        class Rolling(val item: Item, val since: Long) : State
        class Prize(val item: Item) : State
        class NpOrXp(val item: Item) : State
        class NpConfirm(val item: Item) : State
        data object TradeConfirm : State
        /** Takes no taps until [readyAt]. */
        class Traded(val readyAt: Long) : State
        class Changing(val shown: Screen, val until: Long, val next: State) : State
        data object Full : State
        data object Popup : State
    }

    private var state: State = State.Banners
    private val lateTaps = mutableListOf<Spot>()
    private val fullAt = fullAt.toMutableSet()

    /** Banners rolled, in order. */
    val rolls = mutableListOf<Banner>()
    val pressed = mutableListOf<String>()
    /** What became of each prize. */
    val putAway = mutableListOf<String>()
    var popupAt = Long.MAX_VALUE
    val prizeOnScreen: Item? get() = (state as? State.Prize)?.item
    val popupOnScreen get() = state == State.Popup
    val fullOnScreen get() = state == State.Full

    private fun tabs(): List<Banner> = listOf(Banner.NORMAL_PLUS, Banner.CATSEYE, Banner.LUCKY, Banner.LUCKY_G)
        .filter { it !in missingTabs && (it.ticket == Ticket.NORMAL || tickets.getValue(it.ticket) > 0) }

    private fun change(at: Long, ms: Int, next: State, shown: Screen = Screen.Unknown(true)) {
        state = State.Changing(shown, at + (ms * slowness).toLong(), next)
    }

    fun advance(t: Long) {
        if (t >= popupAt) {
            state = State.Popup
            return
        }
        val s = state as? State.Changing ?: return
        if (t < s.until) return
        state = s.next
        if (state == State.Banners && banner !in tabs()) banner = tabs().first()
        val late = lateTaps.toList()
        lateTaps.clear()
        late.forEach { press(s.until, it) }
    }

    fun tap(t: Long, spot: Spot) {
        advance(t)
        if (state is State.Changing) {
            if (keepsLateTaps) lateTaps += spot
        } else {
            press(t, spot)
        }
    }

    private fun press(t: Long, spot: Spot) {
        val button = buttonAt(spot) ?: return
        pressed += button.name
        button.press(t)
    }

    private fun buttonAt(spot: Spot): Button? = buttons().find { spot.x in it.x && spot.y in it.y }

    fun nameAt(spot: Spot): String? = buttonAt(spot)?.name

    /** Jumps to the prize screen, and from there on through the questions of the buttons [thenPress]. */
    fun show(item: Item, vararg thenPress: String) {
        state = State.Prize(item)
        for (name in thenPress) {
            buttons().first { it.name == name }.press(0)
            (state as? State.Changing)?.let { state = it.next }
        }
    }

    /** Someone waits until nothing moves any more, and looks at the prize. */
    fun waitForPrize() {
        lateTaps.clear()
        (state as? State.Changing)?.let { state = it.next }
        (state as? State.Rolling)?.let { state = State.Prize(it.item) }
        if (state is State.Traded) state = State.Traded(0)
    }

    /** Someone closes whatever is on screen by hand. */
    fun backToBanners() {
        lateTaps.clear()
        state = State.Banners
        if (banner !in tabs()) banner = tabs().first()
    }

    /** Someone goes to the storage and takes something out. */
    fun makeRoom() {
        fullAt -= rolls.size
        backToBanners()
    }

    private fun buttons(): List<Button> = with(layout) {
        val anywhere = 0..5000
        when (val s = state) {
            State.Banners -> buildList {
                tabs().zip(listOf(8..330, 342..655, 670..928, 942..1200)).forEach { (b, x) ->
                    add(Button("tab ${b.id}", left + x.first..left + x.last, 84..170) { t -> if (b != banner) { val old = screen(); banner = b; change(t, 900, State.Banners, old) } })
                }
                val count = tickets.getValue(banner.ticket)
                val rightButton = right - 363..right - 13
                if (count >= 2) {
                    add(Button("Try once!", right - 735..right - 387, 675..815, ::roll))
                    add(Button("Try ${minOf(count, 10)} times!", rightButton, 675..815) { rolls += List(minOf(count, 10)) { banner } })
                } else if (count == 1) {
                    add(Button("Try once!", rightButton, 675..815, ::roll))
                }
                if (banner == Banner.LUCKY) {
                    val x = if (count >= 2) right - 950..right - 758 else right - 577..right - 385
                    add(Button("Draw for Free!", x, 685..815) {})
                }
                add(Button("Storage", left + 170..left + 295, 688..812) { makeRoom() })
                add(Button("back", left + 8..left + 138, 762..892) {})
                add(Button("left arrow", left + 10..left + 62, 300..432) {})
                add(Button("right arrow", right - 62..right - 10, 300..432) {})
                add(Button("info", right - 83..right - 8, 83..157) {})
                add(Button("Cat Food", right - 400..right, 828..900) {})
            }
            is State.Rolling -> listOf(Button("animation", anywhere, anywhere) { t -> if (t >= s.since + (4900 * slowness).toLong()) state = State.Prize(s.item) })
            is State.Prize -> buildList {
                add(Button("Ok", middle + 366..middle + 600, 702..802) { t ->
                    putAway += "${s.item.id} ok"
                    if (okFreeze > 0) state = State.Changing(screen(), t + okFreeze, State.Banners) else change(t, 800, State.Banners)
                })
                val first = middle - 645..middle - 512
                val second = middle - 484..middle - 350
                if (s.item.kind == ItemKind.CAT) {
                    add(Button("Use now", first, 690..832) {})
                    add(Button("Exchange for NP/XP", second, 690..832) { t -> change(t, 100, State.NpOrXp(s.item)) })
                }
                if (s.item.kind == ItemKind.UPGRADE) {
                    add(Button("Trade for Ticket", first, 690..832) { t -> change(t, 200, State.TradeConfirm) })
                    add(Button("Change to XP", second, 690..832) {})
                }
            }
            is State.NpOrXp -> listOf(
                Button("Exchange for NP", middle - 426..middle - 10, 698..790) { t -> change(t, 200, State.NpConfirm(s.item)) },
                Button("Exchange for XP", middle + 14..middle + 430, 698..790) {},
                Button("X", middle + 550..middle + 674, 370..500) { t -> change(t, 100, State.Prize(s.item)) },
            )
            is State.NpConfirm -> listOf(
                Button("Yes, for NP", middle - 426..middle - 10, 698..790) { t -> putAway += "${s.item.id} np"; change(t, 800, State.Banners) },
                Button("No", middle + 14..middle + 430, 698..790) { t -> change(t, 100, State.NpOrXp(s.item)) },
                Button("X", middle + 550..middle + 674, 370..500) { t -> change(t, 100, State.Prize(s.item)) },
            )
            State.TradeConfirm -> listOf(
                Button("Yes, trade", middle - 304..middle - 72, 558..655) { t -> change(t, 200, State.Traded(t + (1200 * slowness).toLong())) },
                Button("No", middle + 72..middle + 304, 558..655) {},
            )
            is State.Traded -> listOf(Button("anywhere", anywhere, anywhere) { t ->
                if (t >= s.readyAt) {
                    putAway += "trade"
                    change(t, 800, State.Banners)
                }
            })
            State.Full -> listOf(Button("Ok, it's full", middle + 190..middle + 424, 545..644) { t -> change(t, 100, State.Banners) })
            State.Popup -> listOf(Button("popup", anywhere, anywhere) {})
            is State.Changing -> emptyList()
        }
    }

    private fun roll(t: Long) {
        val n = rolls.size
        // At first there is only the dark screen behind the message.
        if (n in fullAt) return change(t, 100, State.Full, Screen.Unknown(false))
        val expected = plan.draws.getOrNull(n)
        rolls += banner
        tickets.merge(banner.ticket, -1, Int::plus)
        val item = surprises[n] ?: expected?.takeIf { it.banner == banner }?.item ?: banner.pool.first()
        change(t, 100, State.Rolling(item, t))
    }

    /** What a perfect reader would say. */
    fun screen(): Screen = with(layout) {
        fun at(name: String) = buttons().first { it.name == name }.spot
        when (val s = state) {
            State.Banners -> {
                val once = buttons().find { it.name == "Try once!" }
                Screen.Roll(
                    banner,
                    tabs().associateWith { at("tab ${it.id}") },
                    once?.spot,
                    tickets.getValue(banner.ticket),
                    right - 375,
                )
            }
            is State.Rolling -> Screen.Unknown(true)
            is State.Prize -> Screen.Result(
                names(s.item),
                at("Ok"),
                at("Ok").x - 100..at("Ok").x + 100,
                if (s.item.kind == ItemKind.CAT) at("Exchange for NP/XP") else null,
                if (s.item.kind == ItemKind.UPGRADE) at("Trade for Ticket") else null,
            )
            is State.NpOrXp -> Screen.NpOrXp(at("Exchange for NP"))
            is State.NpConfirm -> Screen.NpConfirm(at("Yes, for NP"))
            State.TradeConfirm -> Screen.TradeConfirm(at("Yes, trade"))
            is State.Traded -> Screen.Traded
            State.Full -> Screen.StorageFull
            State.Popup -> Screen.Unknown(false)
            is State.Changing -> s.shown
        }
    }

    fun names(shown: Item): List<NameMatch> = Banner.entries.flatMap { it.pool }.map { it.id }.distinct()
        .filter { it !in noReference }
        .map { NameMatch(it, if (it == shown.id) 0.989 else 0.3 + random.nextDouble() * 0.62, Banner.LUCKY_G.takeIf { _ -> it == "500k-xp" }) }
        .sortedByDescending { it.score }

    companion object {
        /** Everything that costs tickets, Cat Food or prizes, or leads away from the plan. */
        fun isForbidden(button: String) = button in setOf(
            "Use now", "Exchange for XP", "Change to XP", "No", "X", "Draw for Free!", "Storage", "back", "left arrow",
            "right arrow", "info", "Cat Food",
        ) || Regex("Try \\d+ times!").matches(button)
    }
}

/** Runs [runner] on [game] the way a phone does: every look is a little old, and so is every tap. */
class FakePhone(
    val game: FakeGame,
    val runner: PlanRunner,
    private val random: Random = Random(1),
    private val lostTaps: Double = 0.0,
    private val glitches: Double = 0.0,
    private val stalls: Double = 0.0,
    private val readingMs: IntRange = 40..120,
    private val tapMs: IntRange = 20..120,
    /** The look, counted from 0, that shows something else, and what: see [odd]. */
    private val oddLook: Int = -1,
    private val oddity: Int = 0,
) {
    var t = 0L
        private set
    val asked = mutableListOf<Action.Tap>()
    val questions = mutableListOf<Item>()
    var answer = true
    private val onTheirWay = ArrayDeque<Pair<Long, Spot>>()
    var looks = 0
        private set

    fun run(limitMs: Long = 6 * 3_600_000L): Action = play(limitMs) ?: error("still running after $limitMs ms")

    /** Plays until a moment when the user stops the app. Null if the run hadn't ended by itself. */
    fun play(untilMs: Long): Action? {
        while (t < untilMs) {
            while (onTheirWay.isNotEmpty() && onTheirWay.first().first <= t) onTheirWay.removeFirst().let { (at, spot) -> game.tap(at, spot) }
            game.advance(t)
            val shown = game.screen()
            val screen = if (looks++ == oddLook) odd(shown, oddity) else if (random.nextDouble() < glitches) odd(shown, random.nextInt(ODDITIES)) else shown
            val look = Look(t, screen, Spot(game.layout.middle, 240))
            val ready = t + readingMs.random(random)
            t = maxOf(ready, t + 150)
            if (random.nextDouble() < stalls) t += random.nextLong(500, 20_000)
            when (val action = runner.look(look)) {
                is Action.Tap -> {
                    asked += action
                    if (random.nextDouble() >= lostTaps) onTheirWay += (ready + tapMs.random(random)) to action.spot
                }
                is Action.AskName -> { questions += action.expected; runner.answer(answer) }
                is Action.Stop, Action.Done -> return action
                Action.Wait -> Unit
            }
        }
        // A tap can't be called back.
        while (onTheirWay.isNotEmpty()) onTheirWay.removeFirst().let { (at, spot) -> t = maxOf(t, at); game.tap(at, spot) }
        return null
    }

    /** For a while nobody looks at the game. */
    fun pause(ms: Long) {
        t += ms
    }

    /** [screen] with one of the things that a pointer, a passing message or a half-drawn screen can do to it. */
    private fun odd(screen: Screen, kind: Int): Screen = when (screen) {
        is Screen.Roll -> when (kind) {
            0 -> Screen.Unknown(true)
            1 -> Screen.Unknown(false)
            2 -> screen.copy(tickets = null)
            3 -> screen.copy(tickets = random.nextInt(1000))
            4 -> screen.copy(gapX = null)
            5 -> screen.copy(tabs = emptyMap())
            else -> screen.copy(tryOnce = null)
        }
        is Screen.Result -> when (kind) {
            0 -> Screen.Unknown(true)
            1 -> Screen.Unknown(false)
            2 -> screen.copy(names = emptyList())
            3 -> screen.copy(names = game.names(Banner.entries.random(random).pool.random(random)))
            else -> screen.copy(exchange = null, trade = null)
        }
        else -> Screen.Unknown(kind % 2 == 0)
    }

    companion object {
        const val ODDITIES = 7
    }
}
