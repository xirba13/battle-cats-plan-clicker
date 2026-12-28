package io.github.xirba13.planclicker.core

import io.github.xirba13.planclicker.core.Plan.Companion.TEN

/**
 * Follows a player who makes the draws of a plan like a [mode] with ten at once would, and says what to tap next.
 *
 * The player can close a prize before anybody could read it, and nothing tells how many draws were made at once. But every
 * banner screen shows how many tickets are left, and so, how many draws there were since the last one. Until then all
 * [Guess]es are kept that go with what was seen. About the prizes that weren't, the player is asked.
 */
class TenWatcher(
    private val plan: Plan, done: Int = 0, tickets: Map<Ticket, Int> = emptyMap(), unchecked: Int = 0, private val mode: Mode = Mode.TEN_BY_TEN,
) : Follower {
    override var done: Int = done
        private set

    private val ticketsLeft = tickets.toMutableMap()
    override val tickets: Map<Ticket, Int> get() = ticketsLeft

    override var due: Action.Tap? = null
        private set

    /**
     * The newest prize can be the one of the draw at [at] in the plan, counted from 0. Then nobody could read the ones at
     * [unseen], and [wrong] tells about the first one, after the [done] ones, that isn't what the plan says. [changes]: so
     * many times one prize was followed by an equal one, and nobody noticed.
     */
    private data class Guess(val at: Int, val unseen: List<Int> = emptyList(), val changes: Int = 0, val wrong: Wrong? = null) {
        /** How much it takes for granted. */
        val cost get() = unseen.size + changes

        /** Which ones exactly nobody could read isn't always clear. So the player is asked about all from the first to the last. */
        val askedFor get() = (unseen.min()..unseen.max()).toList()

        /** The same for the next prize, or for a later one when some more came and went. */
        fun next(skips: Int = 0) = copy(at = at + 1 + skips, unseen = unseen + (at + 1..at + skips))
    }

    /** The draw at [at] gave something else, and that's what to say about it. */
    private data class Wrong(val at: Int, val message: String)

    /** The simplest one first. */
    private var guesses = listOf(Guess(done - 1))

    /** The prize on screen. [before]: the guesses until it came. [skips]: how many others can have come and gone unseen. */
    private class Prize(val before: List<Guess>, val skips: Int, val since: Long) {
        /** The last look at it with a name that could be read. */
        var screen: Screen.Result? = null

        /** The guesses are about this one. */
        var isKnown = false

        /** It's the one that the plan says, as far as anybody can tell. */
        var isExpected = false

        /** What the game asked about it. That tells something, even if nobody could read the name. */
        var kind: ItemKind? = null
        val kindSeen get() = kind ?: screen?.name?.let { Banner.item(it)?.kind }
    }

    private var prize: Prize? = null

    /** Since then there was nothing but the game's title, so the prize was put away. */
    private var goneSince: Long? = null

    /** The last thing about it was a question, so the player can have said yes to it. When it [isTraded], that's certain. */
    private var wasAsked = false
    private var isTraded = false

    /** This one surely is wrong. That's the end, even if the player closes it. */
    private var wrong: Wrong? = null

    /** The player has closed a prize so quickly that I could also have missed one. */
    private var isQuick = false

    /** The first draw after the ones that were made, if the player did it like the plan. The last roll then made [size]. */
    private var pullEnd = done + unchecked
    private var size = 1

    /** The first draw that can't have been made yet. Every roll makes ten at most. */
    private var limit = pullEnd
    private var isRolling = false

    /** [pullEnd] and [limit] before the last roll, in case it wasn't one. */
    private var beforeRoll = pullEnd to limit

    /** What the last roll cost, and what the banner screen before it showed the count of. */
    private var rolledFor: Ticket? = null

    /** So many prizes of the last roll came up while I looked. */
    private var fromRoll = 0

    /**
     * A roll that began with 999 tickets: the game shows that for any more, too. Its first draw is at [at]. If at least
     * [tenFrom] tickets are gone since, it was ten draws at once.
     */
    private class FullRoll(val at: Int, val tenFrom: Int)

    /** The last roll, if it was one of those. */
    private var fullRoll: FullRoll? = null

    /** Another roll before this one gave something that I didn't see. */
    private var isOpen = false

    private var cleanup: Cleanup? = null

    /** The player has opened the storage, and the banner screen isn't back yet. */
    private var isInStorage = false

    /** The player has been there since it was full. Whatever is left in it, that's enough. */
    private var wasInStorage = false

    /** What the player is being asked about. */
    private var asked: Guess? = null

    /** The kind of tickets on the last banner screen, and their number. Null once nothing more can be learnt from it. */
    private var glimpse: Pair<Ticket, Int>? = null

    /** [Screen.Roll.gapX], which is where "Ok" can be tapped twice without harm. */
    private var gapX: Int? = null

    private var end: Action? = null
    private var missed = false // something was drawn after the last draw of the plan, or that nobody can check any more

    private var now = 0L
    private var lastLookAt: Long? = null
    private var bannerAt: Long? = null
    private var prizeAt: Long? = null
    private var titleOnlySince: Long? = null

    /** That message only comes after a single draw. When it's closed, the old prize is there again for a moment. */
    private var sentAt: Long? = null

    /** The message is about the prize that the plan says. It's over when the banner screen is back. */
    private var isSent = false

    /** The banner screen was the last thing to be seen, so a roll can begin. Behind the storage's doors it can't. */
    private val isAfterBanner get() = !isInStorage && bannerAt.let { it != null && it >= (prizeAt ?: 0) }

    /** The longest time without a look since the last prize or banner screen, and all of them since the tickets were counted. */
    private var hole = 0L
    private var blindFor = 0L

    /** Since the tickets were counted, there was no look for so long that a prize can have come and gone. */
    private var wasBlind = false

    init {
        // The same for a pull of ten from an earlier run, going by how many of its prizes that has checked.
        val kind = plan.draws.getOrNull(done)?.banner?.ticket
        if (unchecked > 0 && tickets[kind] == COUNTER_END - TEN + unchecked) {
            rolledFor = kind
            fromRoll = TEN - unchecked
            fullRoll = FullRoll(done - fromRoll, tenFrom = 1 - fromRoll)
        }
    }

    // What the screen shows, and since when.
    private var seen: Any? = null
    private var seenAt = 0L
    private var looks = 0
    private val steady get() = looks >= 2 && now - seenAt >= STEADY
    private val sure get() = looks >= 3 && now - seenAt >= SURE

    // The bad news that every look has brought lately, and since when.
    private var trouble: String? = null
    private var troubleAt = 0L
    private var troubleLooks = 0

    override val isChecked: Boolean get() = prize?.isExpected ?: (isSent || done == plan.draws.size)
    override val number: Int
        get() {
            val place = prize?.takeIf { it.isKnown && !it.isExpected }?.let { it.before.first().at + 1 }
                ?: ((guesses.find { it.wrong == null } ?: guesses.first()).at + if (isChecked) 0 else 1)
            return place.coerceIn(0, plan.draws.size - 1) + 1
        }
    override val emptying: Boolean get() = cleanup != null
    override val arriving: Boolean get() = bannerAt == null && prizeAt == null
    override val unchecked: Int
        get() {
            // The banner screen has just gone, so that can already be a roll.
            val end = if (isAfterBanner && titleOnlySince != null && cleanup == null) guesses.first().at + 1 + nextSize() else pullEnd
            return (maxOf(end, pullEnd, guesses.first().at + 1) - done).coerceIn(0, plan.draws.size - done)
        }
    override val unconfirmed: Boolean get() = missed || unchecked > 0
    override val inDoubt: Boolean get() = false

    override fun look(given: Look): Action {
        end?.let { return it }
        now = given.timeMs
        val blind = now - (lastLookAt ?: now)
        if (blind >= LONG_GAP && (bannerAt != null || ticketsLeft.isNotEmpty())) blindFor += blind
        hole = maxOf(hole, blind)
        if (blind >= UNSEEN) wasBlind = true
        lastLookAt = now
        observe(given.screen)
        due = null
        val before = troubleLooks
        val action = wrong?.let { whenSure(Why.WRONG_ITEM, it.message) } ?: follow(given.screen, given.blank)
        if (troubleLooks == before) {
            trouble = null
            troubleLooks = 0
        }
        return action
    }

    private fun follow(screen: Screen, blank: Spot): Action {
        titleOnlySince = if (screen == Screen.Unknown(inGame = true)) titleOnlySince ?: now else null
        return when (screen) {
            is Screen.Unknown -> unknown(blank)
            is Screen.Result -> if (sentAt.let { it != null && now - it < ROLL }) Action.Wait else prize(screen)
            is Screen.Roll -> banner(screen)
            is Screen.Sent -> {
                prize?.let { isSent = it.isExpected }
                putAway()
                sentAt = now
                point(Target.CLOSE_SENT, screen.ok)
            }
            // The player can do that in any mode. Until then the prize is still there.
            is Screen.NpOrXp -> confirming(Target.EXCHANGE_NP, screen.np, ItemKind.CAT)
            is Screen.NpConfirm -> confirming(Target.CONFIRM_NP, screen.yes, ItemKind.CAT)
            is Screen.TradeConfirm -> confirming(Target.CONFIRM_TRADE, screen.yes, ItemKind.UPGRADE)
            Screen.Traded -> {
                // It also comes up in the storage. Where that gets emptied, it only counts after an upgrade.
                if (!isInStorage && (mode.exchanges || prize?.kindSeen == ItemKind.UPGRADE)) ask(ItemKind.UPGRADE, isTraded = true)
                point(Target.CLOSE_TRADED, blank)
            }
            is Screen.StorageFull -> {
                // It comes up instead of a roll.
                putAway()
                forgetRoll()
                if (mode.exchanges) return if (steady) stop(Why.STORAGE_FULL, mode.storageFull()) else Action.Wait
                if (steady && cleanup == null) cleanup = Cleanup().also { wasInStorage = false }
                cleanUp(screen, blank)
            }
            is Screen.Storage, is Screen.UseAll, is Screen.TradeAll, is Screen.ExchangeAll, is Screen.ExchangeAllConfirm -> {
                isInStorage = true
                wasInStorage = true
                // Its doors only looked like a roll. But if I didn't look for a while, there can have been one before.
                if (hole < UNSEEN) forgetRoll()
                cleanUp(screen, blank)
            }
        }
    }

    /** The game asks whether to exchange the prize, and the [target] is the answer to it. A wrong one should stay as it is. */
    private fun confirming(target: Target, spot: Spot, kind: ItemKind): Action {
        ask(kind)
        return if (mode.exchanges && prize?.isExpected != false) point(target, spot) else Action.Wait
    }

    /** A question about a prize of this [kind] is on screen, or the message after it. So that prize was there, even if I haven't seen it. */
    private fun ask(kind: ItemKind, isTraded: Boolean = false) {
        if (isLeftover) return
        val isFirst = bannerAt == null && prizeAt == null
        val isOther = prize?.kindSeen.let { it != null && it != kind }
        if (prize == null || isOther || goneSince.let { it != null && now - it >= UNREAD } || this.isTraded && !isTraded) nextPrize()
        // I didn't look for so long that the question can also be about a later one.
        else if (hole >= LONG_GAP) guesses = simplest(guesses + unread(guesses.filter { it.wrong == null }, skips(), kind))
        prize?.kind = kind
        // At the beginning it's nearly always the last one that was checked before this run.
        if (isFirst && plan.draws.getOrNull(done - 1)?.item?.kind == kind) prize?.isExpected = true
        wasAsked = true
        this.isTraded = isTraded
        prizeAt = now
        hole = 0
        goneSince = null
    }

    /** Nothing has been drawn in this run that matters. So a prize can only be left from the last one. */
    private val isLeftover get() = bannerAt == null && pullEnd == done

    private fun forgetRoll() {
        if (isRolling) {
            pullEnd = beforeRoll.first
            limit = beforeRoll.second
        }
        isRolling = false
    }

    /** The player can look into the storage at any time. It's only emptied when it was full. */
    private fun cleanUp(screen: Screen, blank: Spot): Action {
        if (steady) cleanup?.next(screen, blank, sure)?.let { return point(it.target, it.spot) }
        return Action.Wait
    }

    /** With nothing but the title, a roll goes on. Or it's the moment between two prizes, or the storage's doors. */
    private fun unknown(blank: Spot): Action {
        val since = titleOnlySince ?: return Action.Wait
        if (prize != null) goneSince = goneSince ?: now
        if (isAfterBanner && now - since >= (if (cleanup == null) STEADY else DOORS) || isLikeRoll(since)) begin()
        // A tap ends the animation, and also the white screen that the next prize of a pull comes up behind.
        val skipAfter = if (!isRolling && isMore) WHITE else SKIP_AFTER
        return if (now - since >= skipAfter) point(Target.SKIP, blank) else Action.Wait
    }

    /** The last pull has more prizes to show, if the player did it like the plan. */
    private val isMore get() = guesses.first().at + 1 < pullEnd

    /**
     * There was no prize for as long as in a roll. So I missed the banner screen before it. But in the middle of a pull that
     * only happens if I didn't look for a while: the white screen can also take that long on a slow phone.
     */
    private fun isLikeRoll(since: Long) = now - since >= ROLL && (!isMore || hole >= UNSEEN)

    /** How many draws the next roll should make. */
    private fun nextSize(): Int {
        val place = guesses.first().at + 1
        val kind = plan.draws.getOrNull(place)?.banner?.ticket ?: return 1
        val tickets = glimpse?.takeIf { it.first == kind }?.second ?: ticketsLeft[kind] ?: 0
        return if (tickets >= TEN && plan.areTenAt(place)) TEN else 1
    }

    /** A roll goes on, or was over before I saw it. */
    private fun begin() {
        // If I missed the banner screen before it, the number from before the last roll is still the newest one.
        val isFull = glimpse?.let { it.second == COUNTER_END } ?: (fullRoll != null)
        glimpse?.let { (kind, there) ->
            recount(kind, there)
            withTickets(kind, there).takeIf { it.isNotEmpty() }?.let { guesses = it }
            rolledFor = kind
        }
        if (!isRolling) {
            size = nextSize()
            // If the plan has no ten here, several single draws are more likely.
            fullRoll = if (isFull) FullRoll(guesses.first().at + 1, tenFrom = if (size == TEN) 2 else TEN) else null
            beforeRoll = pullEnd to limit
            limit += TEN
            isOpen = pullEnd > guesses.first().at + 1
            fromRoll = 0
        }
        isRolling = true
        cleanup = null
        glimpse = null
        count()
        pullEnd = maxOf(pullEnd, guesses.first().at + 1 + size)
    }

    private fun prize(screen: Screen.Result): Action {
        val gap = gapX?.takeIf { it in screen.okX }
        val ok = if (gap == null) screen.ok else screen.ok.copy(x = gap)
        if (isLeftover) {
            val last = plan.draws.getOrNull(done - 1)?.takeIf { judge(screen, it) == Verdict.Expected } ?: return Action.Wait
            return pointAway(last.item, screen, ok)
        }
        val name = prize?.screen?.name
        val isOther = name != null && screen.name != null && name != screen.name
        // While a prize goes away it flickers, so for a moment it can be the old one again.
        if (prize == null || isOther || isTraded || goneSince != null && now - checkNotNull(prizeAt) >= FLICKER) {
            nextPrize()
        } else if (prize?.isExpected == true && (hole >= UNSEEN || wasAsked)) {
            // It has the same name. But I didn't look for a while, or it was going to be exchanged. So it can be the next one or still the old one.
            guesses = simplest(guesses + explain(screen, guesses, skips()).filter { it.wrong == null }.map { it.copy(changes = it.changes + 1) })
        }
        prizeAt = now
        hole = 0
        goneSince = null
        wasAsked = false
        isTraded = false
        val prize = checkNotNull(prize)
        if (screen.name != null) prize.screen = screen
        if (!prize.isKnown) explain(screen, prize.before, prize.skips).takeIf { it.isNotEmpty() }?.let {
            prize.isKnown = true
            prize.isExpected = it.any { guess -> guess.wrong == null && guess.unseen.size <= prize.before.first().unseen.size }
            guesses = it
        }
        if (now - prize.since >= QUICK) count()
        // All guesses about an expected prize are about the same item.
        return if (prize.isExpected) pointAway(plan.draws[(guesses.find { it.wrong == null } ?: guesses.first()).at].item, screen, ok) else unexpected(screen, prize)
    }

    /** Another prize has come up. */
    private fun nextPrize() {
        putAway()
        // The first one can also be the last that was checked before this run.
        val old = if (bannerAt == null && prizeAt == null && done > 0) listOf(Guess(done - 2)) else emptyList()
        if (isAfterBanner || isLikeRoll(prizeAt ?: now)) begin()
        val skips = skips()
        isRolling = false
        prize = Prize(guesses + old, skips, now)
        fromRoll++
    }

    /** Points at the button that puts this [item] away. */
    private fun pointAway(item: Item, screen: Screen.Result, ok: Spot): Action = when {
        !mode.exchanges || item.kind == ItemKind.ITEM -> point(Target.OK, ok)
        item.kind == ItemKind.CAT -> point(Target.EXCHANGE, screen.exchange)
        else -> point(Target.TRADE, screen.trade)
    }

    /**
     * What a prize on [screen] can be: the next one after those that the guesses [before] are about, or a later one with up
     * to so many [skips] in between. Or it isn't what it should be. Empty if its name can't be read.
     */
    private fun explain(screen: Screen.Result, before: List<Guess>, skips: Int): List<Guess> {
        val fitting = before.flatMap { guess ->
            // After a wrong one, anything can come.
            if (guess.wrong != null) listOf(guess.next().takeIf { it.at < plan.draws.size } ?: guess)
            else (0..skips).map(guess::next).filter { it.at < minOf(limit, plan.draws.size) && judge(screen, plan.draws[it.at]) == Verdict.Expected }
        }
        val next = before.first().next()
        val draw = plan.draws.getOrNull(next.at)?.takeIf { next.wrong == null && fitting.none { it.wrong == null && it.cost <= next.cost } }
        val other = draw?.let { judge(screen, it) } as? Verdict.Other ?: return simplest(fitting)
        return simplest(fitting + next.copy(wrong = Wrong(next.at, plan.wrong(draw, other.item, isOneOfTen = size > 1))))
    }

    /** The same if nobody could read the name, but perhaps the [kind] is known. */
    private fun unread(before: List<Guess>, skips: Int, kind: ItemKind?): List<Guess> {
        val skipped = before.filter { it.wrong == null }.flatMap { guess -> (1..skips).map(guess::next) }.filter { it.at < limit }
        return (before.map { it.next() } + skipped).filter { it.at < plan.draws.size && (kind == null || plan.draws[it.at].item.kind == kind) }
            .map { it.copy(unseen = it.unseen + it.at) }
    }

    /** If a prize can have come and gone, better ask about it than believe that two were equal. */
    private fun simplest(guesses: List<Guess>) = guesses.map { guess -> guess.copy(unseen = guess.unseen.filter { it >= done }) }
        .sortedWith(compareBy({ it.cost }, { it.wrong != null }, { if (isQuick || wasBlind) -it.unseen.size else it.unseen.size }))
        .distinctBy { it.at to (it.wrong == null) }

    /** Either the player was too quick for me before, or it's the wrong prize. */
    private fun unexpected(screen: Screen.Result, prize: Prize): Action {
        val next = prize.before.first().next()
        val draw = plan.draws.getOrNull(next.at)
        if (draw == null) {
            // It's from a draw after the plan. If all the others are checked, that's none of my business.
            missed = true
            return if (done == plan.draws.size) Action.Done.also { end = it } else Action.Wait
        }
        if (prize.isKnown) {
            val other = guesses.find { it.wrong != null } ?: return Action.Wait
            // Someone that quick is asked on the banner screen. Whoever waits is asked now.
            guesses.find { it.wrong == null }?.let { return if (sure) ask(it) else Action.Wait }
            if (steady && !isQuick && prize.skips == 0 && now - prize.since >= QUICK) wrong = countUntilWrong(other)
            return whenSure(Why.WRONG_ITEM, checkNotNull(other.wrong).message).also { if (it is Action.Stop) countUntilWrong(other) }
        }
        if (judge(screen, draw) == Verdict.NoReference) {
            if (!steady || now - seenAt < ASK) return Action.Wait
            asked = next
            return Action.AskName(draw.item)
        }
        return whenSure(Why.UNKNOWN_NAME, "${plan.title(draw)} should be ${draw.item.name}, but the game shows a name I don't know.")
    }

    /**
     * So many prizes can have come and gone since the last thing that I saw. There's a moment without any before each. It
     * takes a quick player, or a phone that didn't look for a while. But between two runs, or after another roll that I
     * missed, anything can have happened.
     */
    private fun skips(): Int {
        val since = if (isAfterBanner) checkNotNull(bannerAt) + ROLL else (prizeAt ?: return TEN) + GAP
        return if (isOpen) TEN else if (!isQuick && hole < UNSEEN) 0 else ((now - since) / (GAP + SHORTEST)).toInt().coerceIn(0, TEN)
    }

    /** The prize isn't on screen any more. */
    private fun putAway() {
        val open = prize ?: return
        prize = null
        goneSince = null
        val isNews = !isQuick && checkNotNull(prizeAt) - open.since < SHORT
        if (isNews) isQuick = true
        if (!open.isKnown) {
            // Nobody could read it, nor any that came and went before it.
            val next = unread(open.before, open.skips, open.kind).ifEmpty { unread(open.before, open.skips, kind = null) }
            if (next.isEmpty()) missed = true else guesses = simplest(next)
        } else {
            // Others can have been gone even more quickly.
            if (isNews) open.screen?.let { guesses = explain(it, open.before, TEN) }
            guesses = simplest(guesses.flatMap { hidden(it, checkNotNull(prizeAt) - open.since) })
        }
        count()
    }

    /**
     * Equal prizes look like one if no look fell between them. That takes a player who taps on and on. So what was on screen
     * for so many [ms] can be the prize of this [guess], or also the next ones, as long as they are equal.
     */
    private fun hidden(guess: Guess, ms: Long): List<Guess> {
        if (guess.wrong != null || ms < SHORT) return listOf(guess)
        val draw = plan.draws[guess.at]
        return (0..1 + ((ms - SHORT) / (GAP + SHORTEST)).toInt()).map { guess.copy(at = guess.at + it, changes = guess.changes + it) }
            .takeWhile { it.at < minOf(limit, plan.draws.size) && plan.draws[it.at].let { next -> next.item == draw.item && next.banner == draw.banner } }
    }

    private fun banner(screen: Screen.Roll): Action {
        putAway()
        isSent = false
        isInStorage = false
        bannerAt = now
        isRolling = false
        hole = 0
        gapX = screen.gapX ?: gapX
        val kind = screen.banner.ticket
        val there = screen.tickets ?: return Action.Wait
        glimpse = kind to there
        if (ticketsLeft[kind] == null) {
            if (blindFor >= BLIND) return whenSure(Why.RESULT_MISSED, "I couldn't see the game for ${blindFor / 1_000} seconds, so I can't tell whether something was drawn.")
            // Without that number, a roll that gave more than one prize must have given ten.
            val isShort = fromRoll in 2 until TEN && plan.draws.getOrNull(guesses.first().at)?.banner?.ticket == kind
            if (isShort || unchecked > 0 && isAbout(kind)) return whenSure(Why.RESULT_MISSED, "I didn't see how many ${kind.label} tickets there were before, so I can't tell how many draws were made.")
            ticketsLeft[kind] = there
        }
        if (!steady) return Action.Wait
        recount(kind, there)
        val fitting = withTickets(kind, there)
        val guess = fitting.find { it.wrong == null }
        if (guess == null) return fitting.firstOrNull()?.let { stop(Why.WRONG_ITEM, countUntilWrong(it).message) } ?: miscount(kind, there)
        if (guess.unseen.isNotEmpty()) return ask(guess)
        if (ticketsLeft.getValue(kind) - there > used(kind, guess) && guess.at == plan.draws.size - 1) missed = true
        settle(guess)
        // This count says nothing about a roll for other tickets, whose prize I missed.
        if (pullEnd <= done || isAbout(kind)) {
            pullEnd = done
            limit = done
        }
        ticketsLeft[kind] = there
        if (rolledFor == kind) fullRoll = null
        blindFor = 0
        wasBlind = false
        if (wasInStorage) {
            cleanup = null
            wasInStorage = false
        }
        return next(screen, there)
    }

    /** The last roll can have cost a ticket of this [kind]. */
    private fun isAbout(kind: Ticket) = rolledFor == kind || plan.draws.getOrNull(done)?.banner?.ticket == kind

    private fun ask(guess: Guess): Action {
        asked = guess
        return Action.AskPrizes(guess.askedFor)
    }

    /** What the player should do on this banner [screen]. */
    private fun next(screen: Screen.Roll, there: Int): Action {
        val draw = plan.draws.getOrNull(done) ?: return Action.Done.also { end = it }
        if (cleanup != null) return point(Target.OPEN_STORAGE, screen.storage)
        val kind = draw.banner.ticket
        if (screen.banner != draw.banner) {
            screen.tabs[draw.banner]?.let { return point(Target.TAB, it) }
            // The last ticket takes its banner away. So if there were some, they are used.
            val used = if (kind != screen.banner.ticket && (ticketsLeft[kind] ?: 0) > 0) withTickets(kind, 0).firstOrNull() else null
            return if (sure && used != null) ask(used)
            else whenSure(Why.NO_BANNER, "${plan.title(draw)} needs the ${draw.banner.label} banner, and it isn't on screen.")
        }
        if (there == 0) return whenSure(Why.NO_TICKETS, "No ${kind.label} tickets left for ${plan.title(draw)}.")
        val canBeTen = there >= TEN && plan.areTenAt(done)
        // The button can be hidden for a moment. If it really isn't there, the draws are made one by one.
        if (canBeTen && screen.tryTen == null && !sure) return Action.Wait
        val ten = screen.tryTen?.takeIf { canBeTen }
        val button = ten ?: screen.tryOnce ?: return whenSure(Why.NO_BUTTON, "\"Try once!\" can't be used for ${plan.title(draw)}.")
        return point(if (ten != null) Target.TRY_TEN else Target.TRY_ONCE, button)
    }

    /**
     * If there were 999 tickets or more before the last roll, their number only tells how many draws it made at least. But
     * more than one at once are ten. So this sets how many tickets there must have been, now that there are so many.
     */
    private fun recount(kind: Ticket, there: Int) {
        val roll = fullRoll?.takeIf { rolledFor == kind } ?: return
        val gone = COUNTER_END - there
        val size = if (fromRoll > 1 || gone >= roll.tenFrom) TEN else maxOf(fromRoll, gone)
        ticketsLeft[kind] = there + (roll.at + size - done).coerceAtLeast(0)
    }

    /** The guesses that go with so many tickets [there]. If more draws were made than prizes seen, the last ones are missing. */
    private fun withTickets(kind: Ticket, there: Int): List<Guess> {
        val left = ticketsLeft[kind] ?: return guesses
        if (there == COUNTER_END && left <= COUNTER_END) return guesses // it may not go any further
        val canBeMore = left == COUNTER_END || fullRoll != null && rolledFor == kind
        return simplest(
            guesses.mapNotNull { guess ->
                val more = left - there - used(kind, guess)
                val last = minOf(guess.at + more, plan.draws.size - 1) // or some were made after the plan
                when {
                    more == 0 || more < 0 && canBeMore -> guess
                    more < 0 -> guess.takeIf { used(kind, it) == 0 } // the game can give some away
                    plan.draws.subList(guess.at + 1, last + 1).any { it.banner.ticket != kind } -> null
                    else -> guess.copy(at = last, unseen = guess.unseen + (guess.at + 1..last))
                }
            },
        )
    }

    /** How many tickets of a [kind] were used since the [done] draws, if it's this [guess]. */
    private fun used(kind: Ticket, guess: Guess) = plan.draws.subList(done, guess.at + 1).count { it.banner.ticket == kind }

    /** No guess goes with so many tickets [there]. */
    private fun miscount(kind: Ticket, there: Int): Action {
        val guess = guesses.first()
        val left = ticketsLeft.getValue(kind) - used(kind, guess)
        return if (there < left) whenSure(Why.RESULT_MISSED, "Something was drawn that isn't in the plan, and I didn't see the result.", isMissed = true)
        else whenSure(Why.WRONG_COUNT, "After Draw ${guess.at + 1} there should be $left ${kind.label} tickets, but the game shows $there.")
    }

    /** Counts the draws that were seen and right, whichever guess it is. */
    private fun count() {
        if (guesses.all { it.unseen.isEmpty() && it.wrong == null }) advance(guesses.minOf { it.at } + 1)
    }

    /** That's how it was. */
    private fun settle(guess: Guess) {
        advance(guess.at + 1)
        guesses = listOf(Guess(guess.at))
    }

    /** The ones before the wrong prize are right, if all of them were seen. */
    private fun countUntilWrong(guess: Guess): Wrong = checkNotNull(guess.wrong).also { wrong -> if (guess.unseen.none { it < wrong.at }) advance(wrong.at) }

    private fun advance(next: Int) {
        while (done < next) {
            val kind = plan.draws[done++].banner.ticket
            ticketsLeft[kind]?.let { ticketsLeft[kind] = it - 1 }
        }
    }

    override fun answer(isExpected: Boolean) {
        val guess = asked ?: return
        asked = null
        seen = null // the next look can still show the question
        val open = prize
        val isName = open != null && !open.isKnown
        if (!isExpected) {
            if (isName) plan.draws[guess.at].let { stop(Why.USER_SAID_NO, "${plan.title(it)} should be ${it.item.name}, and you said it isn't.") }
            else stop(Why.WRONG_ITEM, guesses.firstNotNullOfOrNull { it.wrong }?.message ?: plan.wrongByUser(guess.askedFor))
            return
        }
        if (open == null) return settle(guess)
        open.isKnown = true
        open.isExpected = true
        // More can be missing than the ones it asked about. The next tickets will tell.
        guesses = if (isName) listOf(guess) else simplest(guesses.filter { it.wrong == null }.map { it.copy(unseen = it.unseen - guess.askedFor.toSet()) })
        count()
    }

    private fun point(target: Target, spot: Spot?): Action {
        due = spot?.let { Action.Tap(target, it) }
        return Action.Wait
    }

    private fun observe(screen: Screen) {
        val what: Any = when (screen) {
            is Screen.Unknown -> "unknown"
            // While a finger is on a button or a tab, it looks as if that one wasn't there.
            is Screen.Roll -> listOf(screen.banner, screen.tickets, screen.tryOnce != null, screen.tryTen != null, screen.tabs.keys)
            is Screen.Result -> "result" to screen.name
            is Screen.Storage -> listOf("storage", screen.useAll != null, screen.exchangeAll != null)
            is Screen.UseAll -> "use all" to (screen.trade != null)
            else -> screen.javaClass
        }
        if (what != seen) {
            seen = what
            seenAt = now
            looks = 0
        }
        looks++
    }

    /** Stops once every look has brought the same bad news for a while. */
    private fun whenSure(why: Why, message: String, isMissed: Boolean = false): Action {
        if (message != trouble) {
            trouble = message
            troubleAt = now
            troubleLooks = 0
        }
        troubleLooks++
        return if (troubleLooks >= 3 && now - troubleAt >= SURE) stop(why, message, isMissed) else Action.Wait
    }

    private fun stop(why: Why, message: String, isMissed: Boolean = false): Action {
        missed = missed || isMissed
        due = null
        return Action.Stop(why, message).also { end = it }
    }

    private companion object {
        /** Any two looks that agree will do, as the player can be quick. Bad news has to last longer. */
        const val STEADY = 100L
        const val SURE = 1_500L
        const val ASK = 600L
        /** From the start of the roll animation until a tap shows the result. */
        const val SKIP_AFTER = 5_000L
        /** Whoever knows that a tap ends the white screen is quicker than this. */
        const val WHITE = 400L
        /** No prize comes up sooner after the banner screen was there. */
        const val ROLL = 4_000L
        /** A prize that goes away is gone for one frame, and then back for one or two. */
        const val FLICKER = 100L
        /** Nobody can see what the next prize is and begin to exchange it within this time. */
        const val UNREAD = 400L
        /** With very quick taps there is hardly a moment without a prize, and none is there for less than 0.13 s. */
        const val GAP = 50L
        const val SHORTEST = 130L
        /** Whoever closes a prize when I have only just seen it, can also close one between two looks. */
        const val SHORT = 100L
        /** A prize that's there for so long is no slip of a quick finger. */
        const val QUICK = 300L
        /** So long without a look, and anybody can have closed one. */
        const val UNSEEN = 330L
        /** The storage's doors take less than this. */
        const val DOORS = 3_000L
        /** Without a look for so long, I could have missed a whole draw. */
        const val LONG_GAP = 1_000L
        const val BLIND = 5_000L
        const val COUNTER_END = 999
    }
}
