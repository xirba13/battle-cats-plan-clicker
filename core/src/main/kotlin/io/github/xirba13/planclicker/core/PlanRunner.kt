package io.github.xirba13.planclicker.core

/** How long things take, in milliseconds. Measured on a recording of the game; see DECISIONS.md. */
data class Timing(
    /** Looks this far apart must agree before a tap: screens change with wipes and fades. */
    val steady: Long = 200,
    /** Bad news must last this long, so that one odd look can't end the run. */
    val sure: Long = 1_500,
    /** A name without a reference image must hold still this long before the question: prizes fade in. */
    val ask: Long = 600,
    /** Right after a tap, looks can still show the old screen. */
    val settle: Long = 400,
    /** Still on the same screen after this: the tap was lost. */
    val lostTap: Long = 3_000,
    /** The same for the message after a trade. It takes no taps for its first second, and more of them do no harm. */
    val lostClose: Long = 1_000,
    /** Taps on one button, and attempts at one draw. */
    val tries: Int = 5,
    /** From the start of the roll animation to the end of its white flash. A tap then shows the result. */
    val firstSkip: Long = 5_000,
    val skipEvery: Long = 1_200,
    /** The longest wait for a result, for putting it away, and for any other screen. */
    val result: Long = 25_000,
    val closing: Long = 40_000,
    val screen: Long = 15_000,
    /** With only the game's title for this long, a roll is going on, though I didn't see it begin. */
    val unseenRoll: Long = NEVER,
    /** Without a look for this long, I could have missed a whole draw. */
    val blind: Long = NEVER,
) {
    companion object {
        private const val NEVER = Long.MAX_VALUE / 2

        /**
         * For when the user does the tapping: nothing is late and no tap is repeated. And the user can be quicker than
         * the looks, so any two that agree will do. Every roll takes 5 s, and nothing else between two of them takes 3 s.
         */
        val WATCHING = Timing(
            steady = 100, settle = 0, lostTap = NEVER, lostClose = NEVER, tries = Int.MAX_VALUE, result = NEVER, closing = NEVER, screen = NEVER,
            unseenRoll = 3_000, blind = 5_000,
        )
    }
}

/**
 * Follows a plan one draw at a time: it is given looks at the screen and says what to tap. It knows nothing about
 * Android, so all of it is tested with a pretend game.
 *
 * Three rules protect the user's tickets. A tap is only asked for on a screen that was recognised and held still,
 * except to skip the roll animation. Every prize is checked, also one whose roll it didn't see. And anything that
 * doesn't match the plan ends the run, leaving the screen as it is.
 *
 * To go on with a plan after an earlier run, give it that run's [done] and [tickets]. If there are fewer tickets now,
 * something was drawn in between, and it stops before spending another one.
 */
class PlanRunner(val plan: Plan, done: Int = 0, private val timing: Timing = Timing(), tickets: Map<Ticket, Int> = emptyMap()) {
    /** Draws whose result was seen and is the expected one. */
    var done: Int = done
        private set

    /** The draw being made, or null once the plan is finished. */
    val draw: Draw? get() = plan.draws.getOrNull(done)

    /** The last result was the expected one, and its prize is being put away. */
    val closing: Boolean get() = step is Step.Closing

    /** The banner screen hasn't come up yet, so nothing can begin. */
    val arriving: Boolean get() = (step as? Step.Arriving)?.let { it.drawn == null } ?: false

    /** The tap asked for, while the screen it was meant for is still there. */
    var due: Action.Tap? = null
        private set

    /** How many tickets there should be: as many as when the banner screen last held still, less the draws since. */
    val tickets: Map<Ticket, Int> get() = ticketsLeft

    /** A roll began and its result isn't confirmed. If the run ends here, that ticket is spent. */
    val unconfirmed: Boolean
        get() = missed || when (val s = step) {
            is Step.Rolling -> s.isSeen
            is Step.Reading, Step.Asking -> true
            else -> false
        }

    /**
     * Only when the app does the tapping: "Try once!" was tapped, and what came of it hasn't been seen yet. If the run
     * ends here, that ticket may be spent.
     */
    val inDoubt: Boolean
        get() = (step as? Step.Rolling)?.let { !it.isSeen && (it.leftAt != null || now - tapAt < timing.lostTap) } ?: false

    private sealed interface Step {
        /** Waiting for the banner screen, after making [drawn] if it isn't the first time. */
        class Arriving(val drawn: Draw?) : Step
        data object Choosing : Step
        /**
         * Takes a ticket of the [kind]. [leftAt]: when the banner screen went away, that is, when the roll began. Or
         * the user left the game: [isSeen] tells that the animation was there. [isOver]: after it, the banner screen was
         * there again with a ticket less, however shortly. So the next prize comes from another roll.
         */
        class Rolling(
            val kind: Ticket, var leftAt: Long? = null, var isSeen: Boolean = leftAt != null, var isOver: Boolean = false, var skips: Int = 0,
        ) : Step
        /**
         * [wrong]: what to say about the wrong prize that was there, even if the user closes it quickly. [gone]: it was
         * put away, so what comes up now is another one.
         */
        class Reading(var wrong: String? = null, var gone: Boolean = false) : Step
        data object Asking : Step
        /** [byUser]: only the user could tell that it was the expected prize. */
        class Closing(val drawn: Draw, val byUser: Boolean) : Step
    }

    private var step: Step = Step.Arriving(null)
    private var stepAt: Long? = null // null: at the next look
    private var attempts = 0 // at the current draw
    private var end: Action? = null
    private var missed = false // something was drawn that I didn't see, or after the last draw of the plan

    /** The newest look at the banner screen since the last prize came up, however short it was. */
    private var glimpse: Screen.Roll? = null

    private val ticketsLeft = tickets.toMutableMap()

    /** [Screen.Roll.gapX] before the last roll. */
    private var gapX: Int? = null

    /** For how long I saw nothing, all in all, since the tickets were counted, and since the last prize was checked. */
    private var blindFor = 0L
    private var blindSincePrize = 0L

    /** Since when there is nothing but the game's title. Rolls look like that. */
    private var titleOnlySince: Long? = null
    private val unseenSince get() = titleOnlySince?.takeIf { now - it >= timing.unseenRoll }

    private val inStepFor get() = now - (stepAt ?: now)

    private var now = 0L
    private var lastLookAt: Long? = null

    // What the screen shows, and since when.
    private var seen: Any? = null
    private var seenAt = 0L
    private var looks = 0
    private val steady get() = looks >= 2 && now - seenAt >= timing.steady
    private val sure get() = looks >= 3 && now - seenAt >= timing.sure

    // The last tap of this step.
    private var tapped: Target? = null
    private var tapAt = 0L
    private var taps = 0

    // The bad news that every look has brought lately, and since when.
    private var trouble: String? = null
    private var troubleAt = 0L
    private var troubleLooks = 0

    fun look(look: Look): Action {
        end?.let { return it }
        now = look.timeMs
        val blind = now - (lastLookAt ?: now)
        lastLookAt = now
        // The time limits are for a game that doesn't react, and without looks nobody can tell.
        stepAt = stepAt?.let { if (blind >= LONG_GAP) it + blind else it } ?: now
        observe(look.screen)
        if (look.screen is Screen.Roll) glimpse = look.screen
        titleOnlySince = if (look.screen == Screen.Unknown(inGame = true)) titleOnlySince ?: now else null

        if (blind >= LONG_GAP && (glimpse != null || ticketsLeft.isNotEmpty())) {
            blindFor += blind
            blindSincePrize += blind
        }

        val s = step
        // A whole roll fits in a long enough gap between looks, so it can't be ruled out any more.
        if (s is Step.Rolling && s.leftAt == null && blind > MAX_GAP) s.leftAt = now - blind
        if (tapped != null && now - tapAt < timing.settle) return Action.Wait
        val before = troubleLooks
        val action = if (look.screen == Screen.StorageFull && s != Step.Asking) storageFull(s, look) else when (s) {
            is Step.Arriving -> arriving(s, look)
            Step.Choosing -> choosing(look)
            is Step.Rolling -> rolling(s, look)
            is Step.Reading -> reading(s, look)
            Step.Asking -> Action.AskName(plan.draws[done].item)
            is Step.Closing -> closing(s, look)
        }
        if (troubleLooks == before) {
            trouble = null
            troubleLooks = 0
        }
        return action
    }

    /** The user's answer to [Action.AskName]: is it the expected item? */
    fun answer(isExpected: Boolean) {
        if (step != Step.Asking) return
        val draw = plan.draws[done]
        if (isExpected) {
            confirmed(byUser = true)
            stepAt = null // the user may have taken a while
        } else stop(Why.USER_SAID_NO, "${title(draw)} should be ${draw.item.name}, and you said it isn't.")
    }

    /**
     * The game refused to draw. That can happen before any draw, and in every step, as the user can be quicker than the
     * looks. No ticket is gone for it, but the message only comes up over the banner screen: whatever was there before
     * is over.
     */
    private fun storageFull(s: Step, look: Look): Action {
        if (s is Step.Reading) {
            s.gone = true
            return reading(s, look)
        }
        if (!steady) return Action.Wait
        if (draw == null) return Action.Done.also { end = it }
        // A roll that I saw has given something by now, and then the user tried once more. No roll is any quicker.
        val isMissed = s is Step.Rolling && s.isSeen && now - (s.leftAt ?: now) >= timing.firstSkip
        enter(Step.Choosing)
        val advice = "The Cat Storage is full, so the game can't draw anything. Leave at least one empty space in it and start again."
        // The message covers the tickets, and a missed draw can have used another kind than the one seen last.
        return stop(Why.STORAGE_FULL, listOfNotNull(advice, blindness(blindSincePrize)).joinToString(" "), isMissed)
    }

    /** What to say after seeing nothing for so many [ms] that a whole draw could have been made. */
    private fun blindness(ms: Long): String? =
        if (ms < timing.blind) null else "I couldn't see the game for ${ms / 1_000} seconds, so I can't tell whether something was drawn."

    private fun arriving(s: Step.Arriving, look: Look): Action {
        val screen = look.screen
        unseenRoll(look, s.drawn)?.let { return it }
        if (s.drawn == null && steady && isLastPrize(screen)) return closing(Step.Closing(plan.draws[done - 1], byUser = false).also(::enter), look)
        if (screen !is Screen.Roll || !steady) {
            // Before the first draw the user may still be on the way to the game.
            return if (s.drawn == null) Action.Wait else waiting(timing.screen, "The banner screen didn't come back after ${title(s.drawn)}.")
        }
        miscount(screen, s.drawn)?.let { return it }
        return choose(look)
    }

    /** An earlier run can have ended before the prize of its last draw was put away. */
    private fun isLastPrize(screen: Screen): Boolean {
        val last = plan.draws.getOrNull(done - 1) ?: return false
        return when (screen) {
            is Screen.Result -> judge(screen, last) == Verdict.Expected
            is Screen.NpOrXp, is Screen.NpConfirm -> last.item.kind == ItemKind.CAT
            is Screen.TradeConfirm, Screen.Traded -> last.item.kind == ItemKind.UPGRADE
            is Screen.Roll, Screen.StorageFull, is Screen.Unknown -> false
        }
    }

    /**
     * Compares the tickets on a banner screen that holds still with how many there should be. Null if that's fine.
     * There can be more, as the game gives some away, but not right after the [last] draw.
     */
    private fun miscount(screen: Screen.Roll, last: Draw?): Action? {
        val kind = screen.banner.ticket
        val tickets = "${kind.label} tickets"
        val there = screen.tickets
        val left = ticketsLeft[kind]
        // It can be another banner: a quick player goes on to it, and the last ticket can take its own away.
        val isSame = last?.banner?.ticket == kind
        when {
            there == null -> return if (isSame && left != null) waiting(timing.screen, "I can't read how many $tickets are left.") else null
            left == null -> blindness(blindFor)?.let { return whenSure(Why.RESULT_MISSED, it) }
            // Whether the game counts past 999 isn't known. If it doesn't show more, a draw won't change it.
            there == COUNTER_END && left >= COUNTER_END - 1 -> Unit
            there < left && last == null -> return whenSure(
                Why.RESULT_MISSED, "Something was drawn before ${title(plan.draws[done])}, and I didn't see the result.", isMissed = true,
            )
            there < left || there > left && isSame -> return whenSure(
                Why.WRONG_COUNT, "After ${title(checkNotNull(last))} there should be $left $tickets, but the game shows $there.", isMissed = there < left,
            )
        }
        ticketsLeft[kind] = there
        blindFor = 0
        return null
    }

    private fun choose(look: Look): Action {
        enter(Step.Choosing)
        return choosing(look)
    }

    private fun choosing(look: Look): Action {
        val draw = draw ?: return Action.Done.also { end = it }
        val screen = look.screen
        unseenRoll(look, null)?.let { return it }
        if (screen !is Screen.Roll || !steady) return waiting(timing.screen, "The banner screen went away before ${title(draw)}.")
        miscount(screen, null)?.let { return it }
        if (screen.banner != draw.banner) {
            val tab = screen.tabs[draw.banner]
                ?: return whenSure(Why.NO_BANNER, "${title(draw)} needs the ${draw.banner.label} banner, and it isn't on screen.")
            return press(Target.TAB, tab)
        }
        val tickets = "${draw.banner.ticket.label} tickets"
        if (screen.tickets == null) return waiting(timing.screen, "I can't read how many $tickets you have.")
        if (screen.tickets == 0) return whenSure(Why.NO_TICKETS, "No $tickets left for ${title(draw)}.")
        val button = screen.tryOnce ?: return whenSure(Why.NO_BUTTON, "\"Try once!\" can't be used for ${title(draw)}.")
        if (attempts >= timing.tries) return stop(Why.NO_REACTION, "${title(draw)} couldn't be rolled in $attempts attempts.")
        attempts++
        gapX = screen.gapX
        enter(Step.Rolling(draw.banner.ticket))
        return press(Target.TRY_ONCE, button)
    }

    /**
     * What to do about a roll after the [last] draw that I didn't see begin, as the user can be quicker than the looks.
     * Null if there is none. It's taken for the next draw, and its prize is checked like any other. [isOther]: the
     * prize on screen can't be the [last] one.
     */
    private fun unseenRoll(look: Look, last: Draw?, isOther: Boolean = false): Action? {
        val rolling = unseenSince
        val prize = look.screen !is Screen.Roll && look.screen !is Screen.Unknown
        // Once the banner screen was there, a prize comes from another roll.
        if (glimpse == null && last == null || !isOther && rolling == null && !(prize && glimpse != null)) return null
        val draw = draw ?: return Action.Done.also { missed = true; end = it }
        val banner = glimpse?.banner ?: last?.banner ?: draw.banner
        if (blindFor < timing.blind) glimpse?.tickets?.let { ticketsLeft.putIfAbsent(banner.ticket, it) }
        gapX = glimpse?.gapX ?: gapX
        if (rolling == null) return readPrize(look)
        enter(Step.Rolling(banner.ticket, leftAt = rolling))
        return Action.Wait
    }

    private fun readPrize(look: Look, isOther: Boolean = false): Action {
        val next = Step.Reading(gone = isOther)
        enter(next)
        glimpse = null
        return reading(next, look)
    }

    private fun rolling(s: Step.Rolling, look: Look): Action = when (val screen = look.screen) {
        is Screen.Roll -> backWithoutResult(s, screen, look)
        is Screen.Unknown -> {
            if (s.leftAt == null && steady) s.leftAt = seenAt
            if (now - (titleOnlySince ?: now) >= timing.steady) s.isSeen = true
            val rollingFor = now - (s.leftAt ?: now)
            if (screen.inGame && rollingFor >= timing.firstSkip && s.skips < MAX_SKIPS && now - tapAt >= timing.skipEvery) {
                s.skips++
                tap(Target.SKIP, look.blank)
            } else {
                waiting(timing.result, "The result of ${title(plan.draws[done])} didn't show up.", isMissed = s.leftAt != null)
            }
        }
        else -> readPrize(look, isOther = s.isOver)
    }

    /** The banner screen is still there, or is back, and no result was seen. What counts is whether a ticket is gone. */
    private fun backWithoutResult(s: Step.Rolling, screen: Screen.Roll, look: Look): Action {
        val draw = plan.draws[done]
        val tickets = "${draw.banner.ticket.label} tickets"
        val before = ticketsLeft[screen.banner.ticket]
        val spent = when {
            screen.tickets == null || before == null -> null // can't tell
            screen.tickets < before -> true
            screen.banner.ticket == s.kind -> screen.tickets != before
            else -> null
        }
        if (s.leftAt != null && spent == true) s.isOver = true
        return when {
            !steady -> waiting(timing.result, "The banner screen isn't clear enough for ${title(draw)}.", isMissed = s.leftAt != null)
            s.leftAt == null && screen.banner == draw.banner && spent == false -> press(Target.TRY_ONCE, screen.tryOnce)
            !sure -> Action.Wait
            screen.banner == draw.banner && screen.tickets == null ->
                waiting(timing.result, "I can't read how many $tickets are left.", isMissed = s.leftAt != null)
            // The user touched another tab, or a message came and went.
            (spent == false && before != COUNTER_END) || (spent == null && s.leftAt == null) -> choose(look)
            else -> stop(Why.RESULT_MISSED, "${title(draw)} was rolled, but I didn't see its result.", isMissed = true)
        }
    }

    private fun reading(s: Step.Reading, look: Look): Action {
        val draw = plan.draws[done]
        val screen = look.screen
        if (glimpse != null || unseenSince != null) s.gone = true
        if (screen !is Screen.Result || s.gone) {
            s.wrong?.let { return whenSure(Why.WRONG_ITEM, it) }
            if (s.gone) return whenSure(Why.RESULT_MISSED, "The result of ${title(draw)} was closed before I could check it.")
            return waiting(timing.screen, "The result of ${title(draw)} went away before I could check it.")
        }
        return when (val verdict = judge(screen, draw)) {
            Verdict.Expected -> if (!steady) Action.Wait else closing(confirmed(byUser = false), look)
            is Verdict.Other -> {
                val elsewhere = if (draw.banner.item(verdict.item.id) == null) ", which isn't on the ${draw.banner.label} banner" else ""
                val message = "${title(draw)} should be ${draw.item.name}, but the game gave ${verdict.item.name}$elsewhere."
                if (steady) s.wrong = message
                whenSure(Why.WRONG_ITEM, message)
            }
            Verdict.NoReference -> if (!steady || now - seenAt < timing.ask) Action.Wait else {
                enter(Step.Asking)
                Action.AskName(draw.item)
            }
            Verdict.Unreadable -> whenSure(Why.UNKNOWN_NAME, "${title(draw)} should be ${draw.item.name}, but the game shows a name I don't know.")
        }
    }

    private fun confirmed(byUser: Boolean): Step.Closing {
        val draw = plan.draws[done]
        val next = Step.Closing(draw, byUser)
        ticketsLeft[draw.banner.ticket]?.let { ticketsLeft[draw.banner.ticket] = it - 1 }
        done++
        attempts = 0
        blindSincePrize = 0
        enter(next)
        return next
    }

    private fun closing(s: Step.Closing, look: Look): Action {
        if (inStepFor >= timing.closing) return stop(Why.TIMEOUT, "${title(s.drawn)}, ${s.drawn.item.name}, couldn't be put away.")
        if (!steady) return unseenRoll(look, s.drawn) ?: Action.Wait
        val screen = look.screen
        val same = screen !is Screen.Result || when (judge(screen, s.drawn)) {
            Verdict.Expected -> true
            is Verdict.Other -> false
            // When only the user could tell what it was, a name that I can't read is no news.
            Verdict.NoReference, Verdict.Unreadable -> if (s.byUser) true else if (sure) false else return Action.Wait
        }
        unseenRoll(look, s.drawn, isOther = !same)?.let { return it }
        val kind = s.drawn.item.kind
        return when {
            screen is Screen.Unknown -> Action.Wait
            screen is Screen.Roll -> {
                val next = Step.Arriving(s.drawn)
                enter(next)
                arriving(next, look)
            }
            kind == ItemKind.CAT && screen is Screen.Result -> press(Target.EXCHANGE, screen.exchange)
            kind == ItemKind.CAT && screen is Screen.NpOrXp -> press(Target.EXCHANGE_NP, screen.np)
            kind == ItemKind.CAT && screen is Screen.NpConfirm -> press(Target.CONFIRM_NP, screen.yes)
            kind == ItemKind.UPGRADE && screen is Screen.Result -> press(Target.TRADE, screen.trade)
            kind == ItemKind.UPGRADE && screen is Screen.TradeConfirm -> press(Target.CONFIRM_TRADE, screen.yes)
            kind == ItemKind.UPGRADE && screen is Screen.Traded -> press(Target.CLOSE_TRADED, look.blank, tries = 15, lostAfter = timing.lostClose)
            kind == ItemKind.ITEM && screen is Screen.Result -> ok(screen)
            // The question belongs to another prize, so there was another draw.
            else -> whenSure(Why.UNEXPECTED_SCREEN, "An unexpected question came up while putting away ${s.drawn.item.name}.", isMissed = true)
        }
    }

    /**
     * On the next screen a roll button sits right where "Ok" was: "Try 10 times!", or "Try once!" for the last
     * ticket. A second tap that the game takes in late could roll. "Ok" also covers the gap between both buttons,
     * and a late tap there does nothing. Without the gap there is no second tap.
     */
    private fun ok(screen: Screen.Result): Action {
        val gap = gapX?.takeIf { it in screen.okX } ?: return press(Target.OK, screen.ok, tries = 1)
        return press(Target.OK, screen.ok.copy(x = gap))
    }

    /** Taps, or taps again when the last one was lost. Gives up after a few. */
    private fun press(target: Target, spot: Spot?, tries: Int = timing.tries, lostAfter: Long = timing.lostTap): Action = when {
        spot == null -> whenSure(
            Why.NO_BUTTON, "${target.label} can't be tapped now." + if (target == Target.TRADE) " Is that base upgrade maxed?" else "",
        )
        target != tapped -> tap(target, spot)
        now - tapAt < lostAfter -> Action.Wait.also { due = Action.Tap(target, spot) }
        taps >= tries -> stop(Why.NO_REACTION, "The game didn't react. I tapped ${target.label} ${if (taps == 1) "once" else "$taps times"}.")
        else -> tap(target, spot)
    }

    private fun tap(target: Target, spot: Spot): Action {
        taps = if (target == tapped) taps + 1 else 1
        tapped = target
        tapAt = now
        return Action.Tap(target, spot).also { due = it }
    }

    private fun enter(next: Step) {
        step = next
        stepAt = now
        tapped = null
        due = null
    }

    private fun observe(screen: Screen) {
        val what: Any = when (screen) {
            is Screen.Unknown -> "unknown"
            is Screen.Roll -> Triple(screen.banner, screen.tickets, screen.tryOnce != null)
            is Screen.Result -> "result" to screen.names.firstOrNull { it.score >= MIN_SCORE }?.item
            is Screen.NpOrXp, is Screen.NpConfirm, is Screen.TradeConfirm, Screen.Traded, Screen.StorageFull -> screen.javaClass
        }
        if (what != seen) {
            seen = what
            seenAt = now
            looks = 0
            due = null
        }
        looks++
    }

    private fun waiting(limit: Long, message: String, isMissed: Boolean = false): Action =
        if (inStepFor >= limit) stop(Why.TIMEOUT, message, isMissed) else Action.Wait

    /** Stops once every look has brought the same bad news for a while. */
    private fun whenSure(why: Why, message: String, isMissed: Boolean = false): Action {
        if (message != trouble) {
            trouble = message
            troubleAt = now
            troubleLooks = 0
        }
        troubleLooks++
        return if (troubleLooks >= 3 && now - troubleAt >= timing.sure) stop(why, message, isMissed) else Action.Wait
    }

    /** [isMissed]: a ticket is gone, or may be, for a draw whose result I didn't see. */
    private fun stop(why: Why, message: String, isMissed: Boolean = false): Action {
        missed = isMissed
        due = null
        return Action.Stop(why, message).also { end = it }
    }

    private sealed interface Verdict {
        data object Expected : Verdict
        data class Other(val item: Item) : Verdict
        /** The name matches nothing known, and the expected item has no reference image to compare with. */
        data object NoReference : Verdict
        data object Unreadable : Verdict
    }

    private fun judge(screen: Screen.Result, draw: Draw): Verdict {
        val names = screen.names.filter { draw.banner.item(it.item) != null && (it.banner == null || it.banner == draw.banner) }
        // If it's none of this banner's, the user may have drawn from another one.
        val item = clearest(names) ?: clearest(screen.names.filter { it.item != draw.item.id })
        return when {
            item == draw.item.id -> Verdict.Expected
            item != null -> Verdict.Other(checkNotNull(Banner.item(item)))
            screen.names.isNotEmpty() && names.none { it.item == draw.item.id } -> Verdict.NoReference
            else -> Verdict.Unreadable
        }
    }

    /** The item whose name matches well, and clearly better than any other. */
    private fun clearest(names: List<NameMatch>): String? {
        val best = names.firstOrNull() ?: return null
        val second = names.firstOrNull { it.item != best.item }?.score ?: 0.0
        return best.item.takeIf { best.score >= MIN_SCORE && best.score - second >= MIN_LEAD }
    }

    private fun title(draw: Draw): String = "Draw ${plan.draws.indexOf(draw) + 1} (${draw.pos})"

    private companion object {
        /** On phones the right name scores 0.989 or more, and the closest wrong one 0.921. */
        const val MIN_SCORE = 0.95
        const val MIN_LEAD = 0.03
        const val COUNTER_END = 999
        const val MAX_SKIPS = 12
        const val MAX_GAP = 1_500L
        const val LONG_GAP = 1_000L
    }
}
