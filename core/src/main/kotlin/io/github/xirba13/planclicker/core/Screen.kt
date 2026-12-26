package io.github.xirba13.planclicker.core

/** A point on the phone's screen, in pixels. */
data class Spot(val x: Int, val y: Int)

/**
 * How well the name on screen matches a reference, from 0 to 1. [banner] is set when the game writes the item this
 * way on that banner only: Lucky Ticket G shows "XP 500000", the others "500000 XP".
 */
data class NameMatch(val item: String, val score: Double, val banner: Banner? = null)

/** What the game is showing. Every [Spot] is where to tap, not just where something was found. */
sealed interface Screen {
    /** An animation, a change of screen or anything else. [inGame]: the game's top bar is there and not darkened. */
    data class Unknown(val inGame: Boolean) : Screen

    /**
     * The banner screen. [tryOnce] is null while the button is greyed out, [tickets] when they can't be read.
     * [gapX] lies between the two roll buttons, where a tap does nothing. With one ticket left there is only the
     * right one, and the gap is beside it.
     */
    data class Roll(
        val banner: Banner,
        val tabs: Map<Banner, Spot>,
        val tryOnce: Spot?,
        val tickets: Int?,
        val gapX: Int?,
    ) : Screen

    /** A prize. [names] has every known name, best match first. [okX] is how far the "Ok" button reaches. */
    data class Result(
        val names: List<NameMatch>,
        val ok: Spot,
        val okX: IntRange,
        val exchange: Spot?,
        val trade: Spot?,
    ) : Screen

    /** "Exchange for NP or XP?" */
    data class NpOrXp(val np: Spot) : Screen

    /** "This will be exchanged for NP. Are you sure?" */
    data class NpConfirm(val yes: Spot) : Screen

    /** "Trade maxed-out Capsules?" */
    data class TradeConfirm(val yes: Spot) : Screen

    /** "Traded 1 capsule toward a Rare Ticket!", closed by a tap anywhere. */
    data object Traded : Screen

    /**
     * "Unable to draw a Cat Capsule as there is no more space in the Cat Storage." It comes up instead of the roll, and
     * no ticket is used.
     */
    data object StorageFull : Screen
}

/** One look at the phone's screen. [blank] is a point with no button on any of the known screens. */
data class Look(val timeMs: Long, val screen: Screen, val blank: Spot)
