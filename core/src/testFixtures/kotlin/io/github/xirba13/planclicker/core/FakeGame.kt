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
    /** How much the storage holds, what's in it, and how much of that can't be exchanged. */
    private val space: Int = 128,
    stored: List<Item> = emptyList(),
    private val stuck: Int = 0,
    /** Without upgrades in the storage, "Use all" can't be tapped. Otherwise its question then has no "Trade for Ticket". */
    private val greysUseAll: Boolean = false,
    /** For so long at first, no tap ends the white screen that a prize comes up behind. Nobody has tried less than 250 ms. */
    private val whiteLock: LongRange = 0L..250L,
    private val random: Random = Random(1),
) {
    private class Button(val name: String, val x: IntRange, val y: IntRange, val press: (Long) -> Unit) {
        val spot get() = Spot((x.first + x.last) / 2, (y.first + y.last) / 2)
    }

    private sealed interface State {
        data object Banners : State
        class Rolling(val since: Long) : State
        /** The prize comes up behind a white screen, which fades by itself. A tap ends that, but not in the first [lock] ms. */
        class White(val prize: Prize, val lock: Long, var since: Long = 0) : State
        class Prize(val item: Item) : State
        /** The [prize] is still behind the message. */
        class Sent(val prize: Screen) : State
        data object Storage : State
        data object UseAll : State
        data object TradeAll : State
        data object ExchangeAll : State
        data object ExchangeAllConfirm : State
        class NpOrXp(val item: Item) : State
        class NpConfirm(val item: Item) : State
        data object TradeConfirm : State
        /** Takes no taps until [readyAt]. */
        class Traded(val readyAt: Long, val next: State) : State
        class Changing(val shown: Screen, val until: Long, val next: State) : State
        data object Full : State
        data object Popup : State
    }

    private var state: State = State.Banners
    private val lateTaps = mutableListOf<Spot>()
    private val fullAt = fullAt.toMutableSet()

    /** The prizes of the last pull that weren't on screen yet, and whether it was a single draw. */
    private val coming = mutableListOf<Item>()
    private var isAlone = true

    /** Banners rolled, in order, one for every draw. */
    val rolls = mutableListOf<Banner>()

    /** How many draws were made at once, in order, and all they gave. */
    val pulls = mutableListOf<Int>()
    val given = mutableListOf<Item>()

    /** What's in the storage. */
    val storage = stored.toMutableList()
    var emptyings = 0
        private set
    val pressed = mutableListOf<String>()
    /** What became of each prize. */
    val putAway = mutableListOf<String>()
    var popupAt = Long.MAX_VALUE
    val prizeOnScreen: Item? get() = (state as? State.Prize)?.item
    val whiteOnScreen get() = state is State.White
    val popupOnScreen get() = state == State.Popup
    val fullOnScreen get() = state == State.Full

    /** A question about the prize on screen is open, or the message after it. */
    val isExchanging get() = nextState.let { it is State.NpOrXp || it is State.NpConfirm || it == State.TradeConfirm || it is State.Traded && it.next != State.Storage }

    val isInStorage: Boolean
        get() = when (val s = nextState) {
            State.Storage, State.UseAll, State.TradeAll, State.ExchangeAll, State.ExchangeAllConfirm -> true
            is State.Traded -> s.next == State.Storage
            else -> false
        }

    private fun tabs(): List<Banner> = listOf(Banner.NORMAL_PLUS, Banner.CATSEYE, Banner.LUCKY, Banner.LUCKY_G)
        .filter { it !in missingTabs && (it.ticket == Ticket.NORMAL || tickets.getValue(it.ticket) > 0) }

    private fun change(at: Long, ms: Int, next: State, shown: Screen = Screen.Unknown(true)) {
        state = State.Changing(shown, at + (ms * slowness).toLong(), next)
    }

    /** The state once nothing moves any more. */
    private val nextState get() = generateSequence(state) { (it as? State.Changing)?.next ?: (it as? State.White)?.prize }.last()

    fun advance(t: Long) {
        if (t >= popupAt) {
            state = State.Popup
            return
        }
        while (true) {
            val s = state
            val until = when (s) {
                is State.Changing -> s.until
                is State.Rolling -> s.since + (4_800 * slowness).toLong()
                is State.White -> s.since + (3_600 * slowness).toLong()
                else -> return
            }
            if (t < until) return
            state = when (s) {
                is State.Changing -> s.next
                is State.White -> s.prize
                else -> nextPrize()
            }
            (state as? State.White)?.since = until
            if (s !is State.Changing || state is State.Changing) continue
            if (state == State.Banners && banner !in tabs()) banner = tabs().first()
            val late = lateTaps.toList()
            lateTaps.clear()
            late.forEach { press(until, it) }
        }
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
            state = nextState
        }
    }

    /** Opens the storage, and from there on the questions of the buttons [thenPress]. */
    fun showStorage(vararg thenPress: String) {
        state = State.Storage
        for (name in thenPress) {
            buttons().first { it.name == name }.press(0)
            state = nextState
        }
    }

    fun showSent() {
        state = State.Sent(Screen.Unknown(true))
    }

    fun showFull() {
        state = State.Full
    }

    /** Someone waits until nothing moves any more, and looks at the prize. */
    fun waitForPrize() {
        lateTaps.clear()
        if (nextState is State.Rolling) state = nextPrize()
        state = nextState
        (state as? State.Traded)?.let { state = State.Traded(0, it.next) }
    }

    /** Someone closes whatever is on screen by hand, and all the prizes still to come. They go to the storage. */
    fun backToBanners() {
        closePrizes(Int.MAX_VALUE)
        state = State.Banners
        if (banner !in tabs()) banner = tabs().first()
    }

    /** Someone closes up to [n] prizes by hand. If the exchange of the first one has begun, it's finished. */
    fun closePrizes(n: Int) {
        lateTaps.clear()
        if (nextState is State.Rolling) state = nextPrize()
        state = nextState
        repeat(n) {
            state = when (val s = state) {
                is State.Prize -> nextPrize().also { keep(s.item) }
                is State.NpOrXp, is State.NpConfirm, State.TradeConfirm -> nextPrize()
                is State.Traded -> s.next
                else -> return
            }
            state = nextState
        }
    }

    /** Someone begins to exchange the prize on screen, but doesn't finish that. */
    fun beginExchange() {
        state = nextState
        (state as? State.Prize)?.let { state = if (it.item.kind == ItemKind.CAT) State.NpOrXp(it.item) else if (it.item.kind == ItemKind.UPGRADE) State.TradeConfirm else it }
    }

    /** What comes when a prize is put away. */
    private fun nextPrize(): State = coming.removeFirstOrNull()?.let { State.White(State.Prize(it), (whiteLock.random(random) * slowness).toLong()) } ?: State.Banners

    /** The prize is put away. In a pull of ten, what was on screen stays for a moment, and then the next one is there at once. */
    private fun goOn(t: Long, next: State) {
        if (next is State.White) state = State.Changing(screen(), t + 130, next) else change(t, 800, next)
    }

    private fun keep(item: Item) {
        if (item.kind != ItemKind.ITEM) storage += item
    }

    private fun isFull(draws: Int) = rolls.size in fullAt || storage.size + stuck + draws > space

    /** Someone goes to the storage and takes something out. */
    fun makeRoom() {
        fullAt -= rolls.size
        storage.clear()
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
                    add(Button("Try once!", right - 735..right - 387, 675..815) { pull(it, 1) })
                    add(Button("Try ${minOf(count, 10)} times!", rightButton, 675..815) { pull(it, minOf(count, 10)) })
                } else if (count == 1) {
                    add(Button("Try once!", rightButton, 675..815) { pull(it, 1) })
                }
                if (banner == Banner.LUCKY) {
                    val x = if (count >= 2) right - 950..right - 758 else right - 577..right - 385
                    add(Button("Draw for Free!", x, 685..815) {})
                }
                // Steel doors close and open.
                add(Button("Storage", left + 170..left + 295, 688..812) { t -> change(t, 1_500, State.Storage) })
                add(Button("back", left + 8..left + 138, 762..892) {})
                add(Button("left arrow", left + 10..left + 62, 300..432) {})
                add(Button("right arrow", right - 62..right - 10, 300..432) {})
                add(Button("info", right - 83..right - 8, 83..157) {})
                add(Button("Cat Food", right - 400..right, 828..900) {})
            }
            is State.Rolling -> listOf(Button("animation", anywhere, anywhere) {})
            is State.White -> listOf(Button("white", anywhere, anywhere) { t -> if (t >= s.since + s.lock) state = s.prize })
            is State.Prize -> buildList {
                add(Button("Ok", middle + 366..middle + 600, 702..802) { t ->
                    putAway += "${s.item.id} ok"
                    keep(s.item)
                    val isSent = isAlone && s.item.kind != ItemKind.ITEM
                    val old = screen()
                    val next = if (isSent) State.Sent(old) else nextPrize()
                    if (okFreeze > 0) state = State.Changing(old, t + okFreeze, next)
                    else if (isSent) change(t, 200, next, Screen.Unknown(false))
                    else goOn(t, next)
                })
                val first = middle - 645..middle - 512
                val second = middle - 484..middle - 350
                if (s.item.kind == ItemKind.CAT) {
                    add(Button("Use now", first, 690..832) {})
                    add(Button("Exchange for NP/XP", second, 690..832) { t -> change(t, 100, State.NpOrXp(s.item), Screen.Unknown(false)) })
                }
                if (s.item.kind == ItemKind.UPGRADE) {
                    add(Button("Trade for Ticket", first, 690..832) { t -> change(t, 200, State.TradeConfirm, Screen.Unknown(false)) })
                    add(Button("Change to XP", second, 690..832) {})
                }
            }
            is State.NpOrXp -> listOf(
                Button("Exchange for NP", middle - 426..middle - 10, 698..790) { t -> change(t, 200, State.NpConfirm(s.item), Screen.Unknown(false)) },
                Button("Exchange for XP", middle + 14..middle + 430, 698..790) {},
                Button("X", middle + 550..middle + 674, 370..500) { t -> change(t, 100, State.Prize(s.item)) },
            )
            is State.NpConfirm -> listOf(
                Button("Yes, for NP", middle - 426..middle - 10, 698..790) { t -> putAway += "${s.item.id} np"; goOn(t, nextPrize()) },
                Button("No", middle + 14..middle + 430, 698..790) { t -> change(t, 100, State.NpOrXp(s.item), Screen.Unknown(false)) },
                Button("X", middle + 550..middle + 674, 370..500) { t -> change(t, 100, State.Prize(s.item)) },
            )
            State.TradeConfirm -> listOf(
                Button("Yes, trade", middle - 304..middle - 72, 558..655) { t ->
                    putAway += "trade"
                    change(t, 200, State.Traded(t + (1200 * slowness).toLong(), nextPrize()), Screen.Unknown(false))
                },
                Button("No", middle + 72..middle + 304, 558..655) {},
            )
            is State.Traded -> listOf(Button("anywhere", anywhere, anywhere) { t -> if (t >= s.readyAt) if (s.next == State.Storage) change(t, 100, s.next) else goOn(t, s.next) })
            State.Full -> listOf(Button("Ok, it's full", middle + 190..middle + 424, 545..644) { t -> change(t, 100, State.Banners) })
            is State.Sent -> listOf(
                Button("Ok, sent", middle + 190..middle + 424, 545..644) { t ->
                    val prize = (s.prize as? Screen.Result)?.copy(exchange = null, trade = null, isPressed = true) ?: s.prize
                    state = State.Changing(prize, t + 130, State.Changing(Screen.Unknown(true), t + (800 * slowness).toLong(), State.Banners))
                },
            )
            State.Storage -> buildList {
                add(Button("arrow back", left + 8..left + 138, 762..892) { t -> change(t, 1_500, State.Banners) })
                if (canUseAll) add(Button("Use all", right - 1088..right - 852, 838..887) { t -> change(t, 200, State.UseAll, Screen.Unknown(false)) })
                if (storage.isNotEmpty()) add(Button("Exchange all", right - 830..right - 430, 838..887) { t -> change(t, 200, State.ExchangeAll, Screen.Unknown(false)) })
                add(Button("Cat Food", right - 400..right, 828..900) {})
                add(Button("something in the storage", anywhere, 160..760) {})
            }
            State.UseAll -> buildList {
                add(Button("Yes, use all", middle - 562..middle - 208, 502..584) { t -> storage.clear(); change(t, 200, State.Storage) })
                add(Button("No, use none", middle - 177..middle + 177, 502..584) { t -> change(t, 100, State.Storage) })
                if (hasUpgrades) add(Button("Trade all", middle + 208..middle + 562, 502..584) { t -> change(t, 200, State.TradeAll, Screen.Unknown(false)) })
            }
            State.TradeAll -> listOf(
                Button("Yes, trade all", middle - 301..middle - 76, 694..765) { t ->
                    storage.removeAll { it.kind == ItemKind.UPGRADE }
                    change(t, 200, State.Traded(t + (1200 * slowness).toLong(), State.Storage), Screen.Unknown(false))
                },
                Button("No, trade none", middle + 76..middle + 300, 694..765) { t -> change(t, 100, State.Storage) },
            )
            State.ExchangeAll -> listOf(
                Button("Exchange all for NP", middle - 424..middle - 11, 502..584) { t -> change(t, 200, State.ExchangeAllConfirm, Screen.Unknown(false)) },
                Button("Exchange all for XP", middle + 14..middle + 426, 502..584) { t -> storage.clear(); change(t, 200, State.Storage) },
                Button("X", middle + 420..middle + 510, 185..275) { t -> change(t, 100, State.Storage) },
            )
            State.ExchangeAllConfirm -> listOf(
                Button("Yes, all for NP", middle - 424..middle - 11, 502..584) { t ->
                    storage.removeAll { it.kind == ItemKind.CAT }
                    if (storage.isEmpty()) fullAt -= rolls.size
                    emptyings++
                    change(t, 300, State.Storage)
                },
                Button("No, keep all", middle + 14..middle + 426, 502..584) { t -> change(t, 100, State.Storage) },
            )
            State.Popup -> listOf(Button("popup", anywhere, anywhere) {})
            is State.Changing -> emptyList()
        }
    }

    private val hasUpgrades get() = storage.any { it.kind == ItemKind.UPGRADE }
    private val canUseAll get() = storage.isNotEmpty() && (hasUpgrades || !greysUseAll)

    /** Makes [size] draws at once. */
    private fun pull(t: Long, size: Int) {
        // At first there is only the dark screen behind the message.
        if (isFull(size)) return change(t, 100, State.Full, Screen.Unknown(false))
        repeat(size) {
            val n = rolls.size
            coming += surprises[n] ?: plan.draws.getOrNull(n)?.takeIf { it.banner == banner }?.item ?: banner.pool.first()
            rolls += banner
        }
        given += coming
        pulls += size
        isAlone = size == 1
        tickets.merge(banner.ticket, -size, Int::plus)
        change(t, 100, State.Rolling(t))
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
                    minOf(tickets.getValue(banner.ticket), 999), // the game's counter goes no further
                    right - 375,
                    buttons().find { it.name == "Try 10 times!" }?.spot,
                    at("Storage"),
                )
            }
            is State.Rolling, is State.White -> Screen.Unknown(true)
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
            is State.Sent -> Screen.Sent(at("Ok, sent"))
            State.Storage -> Screen.Storage(buttons().find { it.name == "Use all" }?.spot, buttons().find { it.name == "Exchange all" }?.spot, at("arrow back"))
            State.UseAll -> Screen.UseAll(buttons().find { it.name == "Trade all" }?.spot, at("No, use none"))
            State.TradeAll -> Screen.TradeAll(at("Yes, trade all"))
            State.ExchangeAll -> Screen.ExchangeAll(at("Exchange all for NP"))
            State.ExchangeAllConfirm -> Screen.ExchangeAllConfirm(at("Yes, all for NP"))
            State.Full -> Screen.StorageFull(at("Ok, it's full"))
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
        fun isForbidden(button: String, mode: Mode = Mode.ONE_BY_ONE) = button in setOf(
            "Use now", "Exchange for XP", "Change to XP", "No", "X", "Draw for Free!", "back", "left arrow", "right arrow", "info", "Cat Food",
            "Yes, use all", "Exchange all for XP", "No, trade none", "No, keep all", "something in the storage",
        ) || mode.exchanges && button in setOf("Storage", "arrow back") ||
            Regex("Try \\d+ times!").matches(button) && (!mode.makesTens || button != "Try 10 times!")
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
    startAt: Long = 0,
) {
    var t = startAt
        private set
    val asked = mutableListOf<Action.Tap>()
    val questions = mutableListOf<Item>()
    var answer = true
    /** Prizes that only the user saw. */
    val told = mutableListOf<Draw>()

    /** The app asked about draws that nobody had made. */
    var askedInVain = false
        private set
    private val onTheirWay = ArrayDeque<Pair<Long, Spot>>()
    private var isCovered = false
    var looks = 0
        private set

    fun run(limitMs: Long = 6 * 3_600_000L): Action = play(t + limitMs) ?: error("still running after $limitMs ms")

    /** Plays until a moment when the user stops the app. Null if the run hadn't ended by itself. */
    fun play(untilMs: Long): Action? {
        while (t < untilMs) {
            while (onTheirWay.isNotEmpty() && onTheirWay.first().first <= t) onTheirWay.removeFirst().let { (at, spot) -> game.tap(at, spot) }
            game.advance(t)
            val shown = game.screen().let { if (isCovered) it.behindCard() else it }
            isCovered = false
            val screen = if (looks++ == oddLook) odd(shown, oddity) else if (random.nextDouble() < glitches) odd(shown, random.nextInt(ODDITIES)) else shown
            val look = Look(t, screen, if (game.isInStorage) Spot(game.layout.left + 320, 862) else Spot(game.layout.middle, 240))
            val ready = t + readingMs.random(random)
            t = maxOf(ready, t + 150)
            if (random.nextDouble() < stalls) t += random.nextLong(500, 20_000)
            when (val action = runner.look(look)) {
                is Action.Tap -> {
                    asked += action
                    if (random.nextDouble() >= lostTaps) onTheirWay += (ready + tapMs.random(random)) to action.spot
                }
                is Action.AskName -> { questions += action.expected; runner.answer(answer) }
                is Action.AskPrizes -> {
                    val draws = runner.plan.draws.slice(action.places)
                    told += draws
                    if (action.places.last() >= game.given.size) askedInVain = true
                    runner.answer(action.places.all { game.given.getOrNull(it) == runner.plan.draws[it].item })
                    isCovered = true
                }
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
            3 -> screen.copy(tickets = random.nextInt(1000), tryTen = null)
            4 -> screen.copy(gapX = null, tryTen = null)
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

        /** The first look after an answer can still show the card with the question, which covers the tabs. */
        fun Screen.behindCard(): Screen = if (this is Screen.Roll) copy(tabs = emptyMap()) else this
    }
}
