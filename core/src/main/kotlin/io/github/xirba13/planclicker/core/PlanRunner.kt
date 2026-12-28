package io.github.xirba13.planclicker.core

import io.github.xirba13.planclicker.core.Plan.Companion.TEN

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
    /** The longest wait for a result, for putting it away, for emptying the storage, and for any other screen. */
    val result: Long = 25_000,
    val closing: Long = 40_000,
    val emptying: Long = 90_000,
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
 * Follows a plan, one draw at a time or ten: it is given looks at the screen and says what to tap. It knows nothing
 * about Android, so all of it is tested with a pretend game.
 *
 * Three rules protect the user's tickets. A tap is only asked for on a screen that was recognised and held still,
 * except to skip the roll animation. Every prize is checked, also one whose roll it didn't see. And anything that
 * doesn't match the plan ends the run, leaving the screen as it is.
 *
 * To go on with a plan after an earlier run, give it that run's [done] and [tickets]. If there are fewer tickets now,
 * something was drawn in between, and it stops before spending another one. It also needs that run's [unchecked]: the
 * prizes of a pull of ten wait in the game until someone closes them, and it goes on with those.
 */
class PlanRunner(
    val plan: Plan, done: Int = 0, private val timing: Timing = Timing(), tickets: Map<Ticket, Int> = emptyMap(),
    private val mode: Mode = Mode.ONE_BY_ONE, unchecked: Int = 0,
) : Follower {
    override var done: Int = done
        private set

    /** The draw being made, or null once the plan is finished. */
    val draw: Draw? get() = plan.draws.getOrNull(done)

    override val number: Int
        get() = if (step is Step.Closing) places.first().at + 1 else if (draw == null) done else done + 1
    override val isChecked: Boolean get() = step is Step.Closing || draw == null
    override val emptying: Boolean get() = step is Step.Emptying
    override val arriving: Boolean get() = (step as? Step.Arriving)?.let { it.drawn == null } ?: false

    override var due: Action.Tap? = null
        private set

    override val tickets: Map<Ticket, Int> get() = ticketsLeft

    /** The first draw after the last pull of ten. The game shows the prizes one by one, and [toCome] aren't checked yet. */
    private var pullEnd = done + unchecked
    private val toCome get() = (pullEnd - done).coerceAtLeast(0)

    /** That of an earlier run, see [shorten]. */
    private val leftEnd = pullEnd

    /** How many draws the last pull made at once, as far as that's known. */
    private var pull = if (unchecked > 1) TEN else 1

    /**
     * The draws that the last prize can belong to. Of equal ones in a row it can be unclear which it was, and between two
     * runs the user can have put some away. It gets clear with the prizes that follow, and with their number.
     */
    private var places = listOf(Place(done - 1))

    /** The draw at a place in the plan, counted from 0. Before the one at [skippedTo], the user put prizes away unseen. */
    private data class Place(val at: Int, val skippedTo: Int? = null)

    /** What's wrong with this pull, unless the user has put some of its prizes away. */
    private var doubt: String? = null

    /** The prize that was on screen at each tap to put it away, since this run's last roll of ten. */
    private var shown: MutableList<Screen.Result>? = null

    /** The last draw was made [Mode.ONE_BY_ONE], so its prize isn't followed by another one of the same pull. */
    private var isAlone = mode == Mode.ONE_BY_ONE && unchecked == 0

    /** Prizes go to the storage. But not one whose exchange has already begun. */
    private val keeps get() = (step as? Step.Closing)?.isKept ?: !mode.exchanges

    override val unconfirmed: Boolean
        get() = missed || toCome > 0 || when (val s = step) {
            is Step.Rolling -> s.isSeen
            is Step.Reading, is Step.Asking -> true
            else -> false
        }

    /**
     * Not with [Mode.ONE_BY_ONE], except for what's left of an earlier pull of ten: there the user is asked about the one
     * draw that this can be.
     */
    override val unchecked: Int
        get() = if (mode == Mode.ONE_BY_ONE) toCome else when (val s = step) {
            is Step.Rolling -> s.size
            is Step.Reading, is Step.Asking -> toCome.coerceAtLeast(1)
            else -> toCome
        }

    override val inDoubt: Boolean
        get() = (step as? Step.Rolling)?.let { !it.isSeen && (it.leftAt != null || now - tapAt < timing.lostTap) } ?: false

    private sealed interface Step {
        /** Waiting for the banner screen, after making [drawn] if it isn't the first time. */
        class Arriving(val drawn: Draw?) : Step
        data object Choosing : Step
        /**
         * Takes a ticket of the [kind] for each of [size] draws. [leftAt]: when the banner screen went away, that is, when
         * the roll began. Or the user left the game: [isSeen] tells that the animation was there. [isOver]: after it, the
         * banner screen was there again with a ticket less, however shortly. So the next prize comes from another roll.
         */
        class Rolling(
            val kind: Ticket, val size: Int = 1, var leftAt: Long? = null, var isSeen: Boolean = leftAt != null, var isOver: Boolean = false,
            var skips: Int = 0,
        ) : Step
        /**
         * The prize of the next draw, or of one of these [places]. [wrong]: what to say about the wrong prize that was
         * there, even if the user closes it quickly. [gone]: it was put away, so what comes up now is another one.
         */
        class Reading(val places: List<Place>, var wrong: String? = null, var gone: Boolean = false) : Step
        class Asking(val at: Int) : Step
        /** The user has to tell about the prizes before the one of the draw at [until], as they are gone. */
        class AskingAll(val until: Int) : Step
        /** [byUser]: only the user could tell that it was the expected prize. [isKept]: it goes to the storage, with "Ok". */
        class Closing(val drawn: Draw, val byUser: Boolean, val isKept: Boolean, var prizeAt: Long) : Step {
            /** The first look without a prize since [prizeAt]. After that the next one is there, even if it's the same. */
            var goneAt: Long? = null
            var isNext = false
            var canBeNext = false

            /** The last tap that can have brought the next one. No tap brings two. */
            var grownAt: Long? = null
        }
        class Emptying(val cleanup: Cleanup = Cleanup()) : Step
    }

    private var step: Step = Step.Arriving(null)
    private var stepAt: Long? = null // null: at the next look
    private var attempts = 0 // at the current draw
    private var emptied = false // the storage, since the last draw
    private var skips = 0 // of an animation that was there from the beginning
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

    override fun look(given: Look): Action {
        end?.let { return it }
        val look = when {
            isForeign(given.screen) -> given.copy(screen = Screen.Unknown(inGame = false))
            // There's nothing to do with it any more.
            given.screen is Screen.Result && given.screen.isPressed -> given.copy(screen = Screen.Unknown(inGame = true))
            else -> given
        }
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
        if (s is Step.Closing) notice(s, look.screen)
        if (tapped != null && now - tapAt < timing.settle) return Action.Wait
        val before = troubleLooks
        val isAsking = s is Step.Asking || s is Step.AskingAll
        val action = if (look.screen is Screen.StorageFull && !isAsking && s !is Step.Emptying) storageFull(s, look, look.screen) else when (s) {
            is Step.Arriving -> arriving(s, look)
            Step.Choosing -> choosing(look)
            is Step.Rolling -> rolling(s, look)
            is Step.Reading -> reading(s, look)
            is Step.Asking -> Action.AskName(plan.draws[s.at].item)
            is Step.AskingAll -> Action.AskPrizes((done until s.until).toList())
            is Step.Closing -> putAway(s, look)
            is Step.Emptying -> emptying(s, look)
        }
        if (troubleLooks == before) {
            trouble = null
            troubleLooks = 0
        }
        return action
    }

    /** The storage only matters while it's being emptied, and what went there when prizes are kept, or before this run. */
    private fun isForeign(screen: Screen) = when (screen) {
        is Screen.Storage, is Screen.UseAll, is Screen.TradeAll, is Screen.ExchangeAll, is Screen.ExchangeAllConfirm -> step !is Step.Emptying
        is Screen.Sent -> !keeps && !arriving
        is Screen.Unknown, is Screen.Roll, is Screen.StorageFull -> false
        is Screen.Result, is Screen.NpOrXp, is Screen.NpConfirm, is Screen.TradeConfirm, Screen.Traded -> false
    }

    override fun answer(isExpected: Boolean) {
        (step as? Step.AskingAll)?.let { return answerAll(isExpected, it.until) }
        val place = (step as? Step.Asking)?.at ?: return
        val draw = plan.draws[place]
        if (isExpected) {
            confirmed(listOf(Place(place)), byUser = true)
            stepAt = null // the user may have taken a while
        } else stop(Why.USER_SAID_NO, "${title(draw)} should be ${draw.item.name}, and you said it isn't.")
    }

    /**
     * The game refused to draw. That can happen before any draw, and in every step, as the user can be quicker than the
     * looks. No ticket is gone for it, but the message only comes up over the banner screen: whatever was there before
     * is over.
     */
    private fun storageFull(s: Step, look: Look, screen: Screen.StorageFull): Action {
        if (s is Step.Reading) {
            s.gone = true
            return reading(s, look)
        }
        if (!steady) return Action.Wait
        if (draw == null) return Action.Done.also { end = it }
        if (mode == Mode.TEN_BY_TEN) {
            enter(Step.Emptying())
            if (emptied) return stop(
                Why.STORAGE_FULL, "The Cat Storage is still full, though I emptied it. Leave at least 10 empty spaces in it and start again.",
            )
            emptied = true
            return press(Target.CLOSE_FULL, screen.ok)
        }
        // A roll that I saw has given something by now, and then the user tried once more. No roll is any quicker.
        val isMissed = s is Step.Rolling && s.isSeen && now - (s.leftAt ?: now) >= timing.firstSkip
        enter(Step.Choosing)
        // The message covers the tickets, and a missed draw can have used another kind than the one seen last.
        return stop(Why.STORAGE_FULL, listOfNotNull(mode.storageFull(), blindness(blindSincePrize)).joinToString(" "), isMissed)
    }

    /** What to say after seeing nothing for so many [ms] that a whole draw could have been made. */
    private fun blindness(ms: Long): String? =
        if (ms < timing.blind) null else "I couldn't see the game for ${ms / 1_000} seconds, so I can't tell whether something was drawn."

    private fun emptying(s: Step.Emptying, look: Look): Action {
        if (inStepFor >= timing.emptying) return stop(Why.TIMEOUT, "I couldn't empty the Cat Storage. I left it as it is.")
        if (!steady) return Action.Wait
        if (look.screen is Screen.Roll && s.cleanup.isLeaving) return arriving(Step.Arriving(null).also(::enter), look)
        val (target, spot) = s.cleanup.next(look.screen, look.blank, sure)
            ?: return waiting(timing.emptying, "The Cat Storage shows something that I don't know. I left it as it is.")
        return if (target == Target.CLOSE_TRADED) press(target, spot, tries = 15, lostAfter = timing.lostClose) else press(target, spot)
    }

    /**
     * The last run ended in the middle of a pull. What's left of it is still in the game, unless the user closed it: then
     * the tickets tell whether it was made at all.
     */
    private fun resuming(look: Look): Action {
        val next = plan.draws[done]
        val screen = look.screen
        if (screen is Screen.Unknown && screen.inGame && now - (titleOnlySince ?: now) >= timing.firstSkip && skips < MAX_SKIPS && now - tapAt >= timing.skipEvery) {
            skips++
            return tap(Target.SKIP, look.blank)
        }
        if (!steady) return Action.Wait
        if (screen is Screen.Result) {
            // It's the next one, or still the last one that was checked, unless none was. Or the user has closed some.
            val last = if (toCome < TEN) plan.draws.getOrNull(done - 1) else null
            val near = ((done - 1 until pullEnd).takeWhile { last != null && plan.draws[it].item == last.item } + done).distinct()
            return read(Step.Reading(near.map { Place(it) } + ((done until pullEnd) - near).map { Place(it, skippedTo = it) }), look)
        }
        screen.asksAbout?.let { kind ->
            // The exchange of the last one had begun. Or the user began another one's, and then nobody has read its name.
            val last = if (toCome < TEN) listOf(Place(done - 1)) else emptyList()
            val places = (last + (done until pullEnd).map { Place(it, skippedTo = it + 1) }).filter { plan.draws.getOrNull(it.at)?.item?.kind == kind }
            if (places.isNotEmpty()) return putAway(confirmed(places, byUser = false, isKept = false), look)
            val what = if (kind == ItemKind.CAT) "a cat" else "a base upgrade"
            return whenSure(Why.UNEXPECTED_SCREEN, "The game asks about $what, but the plan has none in ${if (toCome > 1) "these draws" else title(next)}.")
        }
        if (screen !is Screen.Roll) return Action.Wait
        val left = ticketsLeft[next.banner.ticket]
        if (screen.banner.ticket != next.banner.ticket) {
            val tab = screen.tabs[next.banner]
            return if (tab != null) press(Target.TAB, tab)
            else if (left == toCome) ask(pullEnd) // the last ticket takes its banner away
            else noBanner(next)
        }
        // After 999, which can also have been more, their number doesn't tell how many draws were made. So it asks about all.
        if (left != null && beganFull(left) && (screen.tickets ?: 0) >= left - toCome) return ask(pullEnd)
        return when (screen.tickets) {
            null -> waiting(timing.screen, "I can't read how many ${next.banner.ticket.label} tickets are left.")
            left -> if (!sure) Action.Wait else {
                pullEnd = done
                choose(look)
            }
            in (left ?: 0) - toCome until (left ?: 0) -> if (!sure) Action.Wait else {
                pullEnd = done + checkNotNull(left) - screen.tickets
                ask(pullEnd)
            }
            else -> whenSure(Why.RESULT_MISSED, "Something was drawn before ${title(next)}, and I didn't see the result.", isMissed = true)
        }
    }

    /** The game showed 999 tickets before the last pull, if there should be so many [left] now. It shows that for any more, too. */
    private fun beganFull(left: Int) = left == COUNTER_END || left + TEN - toCome == COUNTER_END

    /** Asks about the prizes before the one of the draw at [until]. By now all others of this pull are checked. */
    private fun ask(until: Int): Action {
        if (!sure) return Action.Wait
        enter(Step.AskingAll(until))
        return Action.AskPrizes((done until until).toList())
    }

    private fun answerAll(isExpected: Boolean, until: Int) {
        if (!isExpected) {
            stop(Why.WRONG_ITEM, doubt ?: plan.wrongByUser((done until until).toList()))
            return
        }
        advance(pullEnd)
        enter(Step.Arriving(null))
        stepAt = null // the user may have taken a while
        seen = null // and the next look can still show the question
    }

    private fun arriving(s: Step.Arriving, look: Look): Action {
        val screen = look.screen
        if (screen is Screen.Sent && s.drawn == null) return if (steady) press(Target.CLOSE_SENT, screen.ok) else Action.Wait
        if (toCome > 0) return resuming(look)
        unseenRoll(look, s.drawn)?.let { return it }
        if (s.drawn == null && steady && isLastPrize(screen)) {
            // An exchange that has begun is also finished.
            return putAway(confirmed(listOf(Place(done - 1)), byUser = false, isKept = keeps && screen is Screen.Result), look)
        }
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
        return if (screen is Screen.Result) judge(screen, last) == Verdict.Expected else screen.asksAbout == last.item.kind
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
            // The game shows 999 for any more, too. So up to ten draws later, there can be more than expected.
            there > left && left >= COUNTER_END - TEN -> Unit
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
            return press(Target.TAB, screen.tabs[draw.banner] ?: return noBanner(draw))
        }
        val tickets = "${draw.banner.ticket.label} tickets"
        if (screen.tickets == null) return waiting(timing.screen, "I can't read how many $tickets you have.")
        if (screen.tickets == 0) return whenSure(Why.NO_TICKETS, "No $tickets left for ${title(draw)}.")
        val canBeTen = mode.makesTens && screen.tickets >= TEN && plan.areTenAt(done)
        // The button can be hidden for a moment. If it really isn't there, the draws are made one by one.
        if (canBeTen && screen.tryTen == null && !sure) return Action.Wait
        val ten = screen.tryTen?.takeIf { canBeTen }
        val button = ten ?: screen.tryOnce ?: return whenSure(Why.NO_BUTTON, "\"Try once!\" can't be used for ${title(draw)}.")
        if (attempts >= timing.tries) return stop(Why.NO_REACTION, "${title(draw)} couldn't be rolled in $attempts attempts.")
        attempts++
        gapX = screen.gapX
        isAlone = mode == Mode.ONE_BY_ONE
        enter(Step.Rolling(draw.banner.ticket, size = if (ten != null) TEN else 1))
        return press(if (ten != null) Target.TRY_TEN else Target.TRY_ONCE, button)
    }

    private fun noBanner(draw: Draw) = whenSure(Why.NO_BANNER, "${title(draw)} needs the ${draw.banner.label} banner, and it isn't on screen.")

    /**
     * What to do about a roll after the [last] draw that I didn't see begin, as the user can be quicker than the looks.
     * Null if there is none. It's taken for the next draw, and its prize is checked like any other. [isOther]: the
     * prize on screen can't be the [last] one.
     */
    private fun unseenRoll(look: Look, last: Draw?, isOther: Boolean = false): Action? {
        val rolling = unseenSince
        val prize = look.screen !is Screen.Roll && look.screen !is Screen.Unknown && look.screen !is Screen.Sent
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

    private fun readPrize(look: Look, isOther: Boolean = false): Action = read(Step.Reading(listOf(Place(done)), gone = isOther), look)

    private fun read(next: Step.Reading, look: Look): Action {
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
        else -> {
            pull = s.size
            if (s.size > 1) pullEnd = done + s.size
            doubt = null
            shown = if (s.size > 1) mutableListOf() else null
            readPrize(look, isOther = s.isOver)
        }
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
            s.leftAt == null && screen.banner == draw.banner && spent == false ->
                if (s.size > 1) press(Target.TRY_TEN, screen.tryTen) else press(Target.TRY_ONCE, screen.tryOnce)
            !sure -> Action.Wait
            screen.banner == draw.banner && screen.tickets == null ->
                waiting(timing.result, "I can't read how many $tickets are left.", isMissed = s.leftAt != null)
            // The user touched another tab, or a message came and went.
            (spent == false && before != COUNTER_END) || (spent == null && s.leftAt == null) -> choose(look)
            else -> stop(Why.RESULT_MISSED, "${title(draw)} was rolled, but I didn't see its result.", isMissed = true)
        }
    }

    private fun reading(s: Step.Reading, look: Look): Action {
        val place = s.places.find { it.skippedTo == null }?.at ?: done
        val draw = plan.draws[place]
        val screen = look.screen
        if (glimpse != null || unseenSince != null) s.gone = true
        if (screen !is Screen.Result || s.gone) {
            s.wrong?.let { return whenSure(Why.WRONG_ITEM, it) }
            if (s.gone) return whenSure(Why.RESULT_MISSED, "The result of ${title(draw)} was closed before I could check it.")
            return waiting(timing.screen, "The result of ${title(draw)} went away before I could check it.")
        }
        val fitting = s.places.filter { judge(screen, plan.draws[it.at]) == Verdict.Expected }
        if (steady && fitting.isNotEmpty() && fitting.all { it.skippedTo != null }) {
            // Either some were put away, or it's the wrong prize. The last ones will tell.
            (judge(screen, draw) as? Verdict.Other)?.let { doubt = doubt ?: plan.wrong(draw, it.item, isOneOfTen = pull > 1) }
        }
        if (fitting.isNotEmpty()) return if (!steady) Action.Wait else putAway(confirmed(fitting, byUser = false), look)
        // Now it doesn't fit anywhere, so nothing was skipped.
        doubt?.let { return whenSure(Why.WRONG_ITEM, it) }
        return when (val verdict = judge(screen, draw)) {
            Verdict.Expected -> Action.Wait // it's one of the places, so that was dealt with
            is Verdict.Other -> {
                val message = plan.wrong(draw, verdict.item, isOneOfTen = pull > 1)
                if (steady) s.wrong = message
                whenSure(Why.WRONG_ITEM, message)
            }
            Verdict.NoReference -> if (!steady || now - seenAt < timing.ask) Action.Wait else {
                enter(Step.Asking(place))
                Action.AskName(draw.item)
            }
            Verdict.Unreadable -> whenSure(Why.UNKNOWN_NAME, "${title(draw)} should be ${draw.item.name}, but the game shows a name I don't know.")
        }
    }

    /** The prize on screen is the one of a draw at these [places]. It counts once it's clear that none was skipped. */
    private fun confirmed(places: List<Place>, byUser: Boolean, isKept: Boolean = !mode.exchanges): Step.Closing {
        this.places = places
        if (places.all { it.skippedTo == null }) advance(places.first().at + 1)
        attempts = 0
        emptied = false
        blindSincePrize = 0
        return Step.Closing(plan.draws[places.first().at], byUser, isKept, prizeAt = now).also(::enter)
    }

    /** All draws before [next] are as planned. */
    private fun advance(next: Int) {
        while (done < next) {
            val kind = plan.draws[done++].banner.ticket
            ticketsLeft[kind]?.let { ticketsLeft[kind] = it - 1 }
        }
    }

    private fun putAway(s: Step.Closing, look: Look): Action = if (isAlone) closing(s, look) else closingInPull(s, look)

    /** Follows, also right after a tap, whether the prize is still there that "Ok" or an exchange should put away. */
    private fun notice(s: Step.Closing, screen: Screen) {
        val goneAt = s.goneAt
        val isExchanged = tapped == Target.CONFIRM_NP || tapped == Target.CONFIRM_TRADE || tapped == Target.CLOSE_TRADED
        if (screen is Screen.Result) {
            if (isExchanged) s.isNext = true // a prize doesn't come back from there
            if (tapped == Target.OK && now - s.prizeAt >= MIN_CHANGE) s.canBeNext = true
            s.goneAt = null
            s.prizeAt = now
        } else if (tapped == Target.OK || isExchanged && screen == Screen.Unknown(inGame = true)) {
            if (goneAt == null) s.goneAt = now else if (now - goneAt >= SURE_GAP) s.isNext = true
        } else {
            s.goneAt = null // the title is dark behind the questions, so the prize is still there
        }
    }

    /** Puts a prize away, and goes on with the next one of the same pull. They can be equal. */
    private fun closingInPull(s: Step.Closing, look: Look): Action {
        if (inStepFor >= timing.closing) return stop(Why.TIMEOUT, "${title(s.drawn)}, ${s.drawn.item.name}, couldn't be put away.")
        if (look.screen is Screen.Unknown) return skipWhite(s, look)
        if (!steady) return Action.Wait
        return when (val screen = look.screen) {
            is Screen.Result -> {
                val next = places.map { it.copy(at = it.at + 1) }.filter { it.at < pullEnd }
                if (s.isNext || judge(screen, s.drawn) is Verdict.Other) {
                    if (next.isNotEmpty()) return read(Step.Reading(next), look)
                    doubt?.let { return whenSure(Why.WRONG_ITEM, it) } // there are too many for any to have been skipped
                    return whenSure(Why.UNEXPECTED_SCREEN, "Another prize came up after ${title(s.drawn)}.", isMissed = true)
                }
                // It can also be the same one, if the tap was lost. Then, and only then, it's time for another tap.
                if (s.canBeNext && s.grownAt != tapAt) {
                    places = (places + next.filter { plan.draws[it.at].item == s.drawn.item }).distinct()
                    s.grownAt = tapAt
                }
                val action = if (s.isKept) ok(screen) else checkNotNull(exchange(s.drawn.item.kind, look))
                action.also { if (it is Action.Tap) shown?.add(screen) }
            }
            is Screen.Sent -> press(Target.CLOSE_SENT, screen.ok)
            is Screen.Roll -> {
                wrongByTaps()?.let { return whenSure(Why.WRONG_ITEM, it) }
                shorten(screen)
                val last = places.filter { it.at + 1 >= pullEnd }.minByOrNull { it.skippedTo ?: 0 }
                if (last == null) {
                    val unseen = places.maxOf { it.at } + 1
                    val prizes = if (unseen + 1 == pullEnd) "The prize of ${title(plan.draws[unseen])} was" else "The prizes of draws ${unseen + 1} to $pullEnd were"
                    return whenSure(Why.RESULT_MISSED, "$prizes closed before I could check.")
                }
                if (last.skippedTo != null) return ask(last.skippedTo)
                advance(pullEnd)
                val next = Step.Arriving(s.drawn)
                enter(next)
                arriving(next, look)
            }
            else -> (if (s.isKept) null else exchange(s.drawn.item.kind, look)) ?: unexpected(s)
        }
    }

    /**
     * The next prize of a pull comes up behind a white screen that takes seconds to fade. A tap ends that. But first it has
     * to be certain that the last one is gone, as the next can be equal. After the last of all there is nothing to skip, and
     * the banner screen is back before long.
     */
    private fun skipWhite(s: Step.Closing, look: Look): Action {
        val since = titleOnlySince ?: return Action.Wait
        val isMore = places.all { it.at + 1 < pullEnd } || now - since >= BACK
        if (!s.isNext || !isMore || tapped == Target.SKIP && now - tapAt < WHITE_SKIP_EVERY) return Action.Wait
        return tap(Target.SKIP, look.blank)
    }

    /** An earlier run that was only watching couldn't know how many draws were made at once. If there were fewer, the tickets tell. */
    private fun shorten(screen: Screen.Roll) {
        if (pullEnd != leftEnd || toCome == 0 || plan.draws[done].banner.ticket != screen.banner.ticket) return
        val left = ticketsLeft[screen.banner.ticket] ?: return
        val made = left - (screen.tickets ?: return)
        if (made in 0 until toCome && !beganFull(left)) pullEnd = done + made
    }

    /**
     * With as many taps as prizes, each of them was for the next one. That tells what was wrong with this pull, also when
     * it wasn't clear at the time. Null if it's fine, or if some taps were lost.
     */
    private fun wrongByTaps(): String? {
        val shown = shown?.takeIf { it.size == TEN } ?: return null
        return shown.zip(plan.draws.subList(pullEnd - TEN, pullEnd)).firstNotNullOfOrNull { (screen, draw) ->
            (judge(screen, draw) as? Verdict.Other)?.let { plan.wrong(draw, it.item, isOneOfTen = true) }
        }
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
        return when (screen) {
            is Screen.Unknown -> Action.Wait
            is Screen.Roll -> {
                val next = Step.Arriving(s.drawn)
                enter(next)
                arriving(next, look)
            }
            else -> exchange(s.drawn.item.kind, look) ?: unexpected(s)
        }
    }

    /**
     * The next tap for a prize of this [kind] that doesn't go to the storage: cats are exchanged for NP and upgrades for
     * tickets, and "Ok" is only for the rest. Null if a prize of this kind doesn't lead to this screen.
     */
    private fun exchange(kind: ItemKind, look: Look): Action? {
        val screen = look.screen
        return when {
            kind == ItemKind.CAT && screen is Screen.Result -> press(Target.EXCHANGE, screen.exchange)
            kind == ItemKind.CAT && screen is Screen.NpOrXp -> press(Target.EXCHANGE_NP, screen.np)
            kind == ItemKind.CAT && screen is Screen.NpConfirm -> press(Target.CONFIRM_NP, screen.yes)
            kind == ItemKind.UPGRADE && screen is Screen.Result -> press(Target.TRADE, screen.trade)
            kind == ItemKind.UPGRADE && screen is Screen.TradeConfirm -> press(Target.CONFIRM_TRADE, screen.yes)
            kind == ItemKind.UPGRADE && screen is Screen.Traded -> press(Target.CLOSE_TRADED, look.blank, tries = 15, lostAfter = timing.lostClose)
            kind == ItemKind.ITEM && screen is Screen.Result -> ok(screen)
            else -> null
        }
    }

    /** The question on screen belongs to another prize than the last one. So there was another draw. */
    private fun unexpected(s: Step.Closing): Action =
        whenSure(Why.UNEXPECTED_SCREEN, "An unexpected question came up while putting away ${s.drawn.item.name}.", isMissed = true)

    /**
     * On the next screen a roll button sits right where "Ok" was: "Try 10 times!", or "Try once!" for the last
     * ticket. A second tap that the game takes in late could roll. "Ok" also covers the gap between both buttons,
     * and a late tap there does nothing. Without the gap there is no second tap, unless another prize surely comes next.
     */
    private fun ok(screen: Screen.Result): Action {
        val isLast = places.any { it.at + 1 >= pullEnd }
        val gap = gapX?.takeIf { it in screen.okX } ?: return press(Target.OK, screen.ok, tries = if (isLast) 1 else timing.tries)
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
        check(mode.allows(target)) { "$target isn't for $mode" }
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
            is Screen.Roll -> listOf(screen.banner, screen.tickets, screen.tryOnce != null, mode.makesTens && screen.tryTen != null)
            is Screen.Result -> "result" to screen.name
            is Screen.Storage -> listOf("storage", screen.useAll != null, screen.exchangeAll != null)
            is Screen.UseAll -> "use all" to (screen.trade != null)
            else -> screen.javaClass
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

    private fun title(draw: Draw) = plan.title(draw)

    private companion object {
        const val COUNTER_END = 999
        /**
         * After "Ok" the prize is still there for 0.13 s, and then there is none until the white screen is gone. By itself that
         * takes seconds, and the app only taps on it after two looks without a prize. A single one could be odd.
         */
        const val SURE_GAP = 130L
        /** If nobody looked for so long, a quick tap by the user can have brought the next one. */
        const val MIN_CHANGE = 320L
        const val WHITE_SKIP_EVERY = 450L
        /** After the last prize it takes 0.7 s until the banner screen is back. */
        const val BACK = 1_500L
        const val MAX_SKIPS = 12
        const val MAX_GAP = 1_500L
        const val LONG_GAP = 1_000L
    }
}
