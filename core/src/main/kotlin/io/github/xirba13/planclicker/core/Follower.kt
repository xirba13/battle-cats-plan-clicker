package io.github.xirba13.planclicker.core

/**
 * Follows a plan: it is given looks at the screen and says what to tap, or what the user has to answer. [PlanRunner] does
 * that for the app's own taps, and for a player who draws one by one. [TenWatcher] follows a player who draws ten at once.
 */
interface Follower {
    /** Draws whose result was seen and is the expected one. */
    val done: Int

    /** The draw to talk about, counted from 1: the last one if [isChecked], otherwise the next. */
    val number: Int

    /** The last result was the expected one, and its prize is being put away. Or the plan is finished. */
    val isChecked: Boolean

    /** The storage was full, and it's being emptied. */
    val emptying: Boolean

    /** The banner screen hasn't come up yet, so nothing can begin. */
    val arriving: Boolean

    /** The tap asked for, while the screen it was meant for is still there. */
    val due: Action.Tap?

    /** How many tickets there should be: as many as when the banner screen last held still, less the draws since. */
    val tickets: Map<Ticket, Int>

    /** A roll began and its result isn't confirmed. If the run ends here, that ticket is spent. */
    val unconfirmed: Boolean

    /** How many draws after the [done] ones were made, or may have been, whose prizes the next run can still check. */
    val unchecked: Int

    /**
     * Only when the app does the tapping: "Try once!" was tapped, and what came of it hasn't been seen yet. If the run
     * ends here, that ticket may be spent.
     */
    val inDoubt: Boolean

    fun look(given: Look): Action

    /** The user's answer to [Action.AskName] and [Action.AskPrizes]: is it the expected item, or were all of them? */
    fun answer(isExpected: Boolean)
}
